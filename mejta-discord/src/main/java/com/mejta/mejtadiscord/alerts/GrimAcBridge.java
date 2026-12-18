package com.mejta.mejtadiscord.alerts;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.slf4j.Logger;

import com.google.gson.JsonObject;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.metrics.Metrics;
import com.mejta.mejtadiscord.MejtaDiscord;
import com.mejta.mejtadiscord.text.Embeds;

/**
 * Bridges GrimAC anti-cheat violations to Discord embeds with player head thumbnail, VL, ping, TPS,
 * and verbose details. Hooks GrimAC safely via runtime reflection (zero hard compile dependency) so
 * MejtaDiscord never crashes when GrimAC is not installed.
 */
public final class GrimAcBridge {
	public record Config(boolean enabled, String webhook, int minVl, int cooldownSeconds, String username, String avatarUrl) {
		public Config {
			webhook = webhook == null || webhook.isBlank() ? "alerts" : webhook;
			username = username == null ? "GrimAC" : username;
			avatarUrl = avatarUrl == null ? "" : avatarUrl;
		}
	}

	@FunctionalInterface
	public interface Sender {
		boolean send(String webhook, JsonObject payload, boolean important);
	}

	private static final int MAX_COOLDOWN_ENTRIES = 4096;

	private final Supplier<Config> configSupplier;
	private final Sender sender;
	private final Supplier<MinecraftServer> serverSupplier;
	private final LongSupplier clockMillis;
	private final Logger log;
	private final Metrics.Counter alertCounter;
	private final Map<String, Long> lastAlertByKey = new ConcurrentHashMap<>();
	private volatile boolean hooked;

	public GrimAcBridge(Supplier<Config> configSupplier, Sender sender, Supplier<MinecraftServer> serverSupplier,
			LongSupplier clockMillis, Logger log, Metrics.Counter alertCounter) {
		this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier");
		this.sender = Objects.requireNonNull(sender, "sender");
		this.serverSupplier = serverSupplier;
		this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis");
		this.log = Objects.requireNonNull(log, "log");
		this.alertCounter = alertCounter;
	}

	public static GrimAcBridge create(Supplier<Config> configSupplier, Sender sender, Supplier<MinecraftServer> serverSupplier, Logger log) {
		return new GrimAcBridge(configSupplier, sender, serverSupplier, System::currentTimeMillis, log,
				MejtaCoreAPI.metrics().counter(MejtaDiscord.ID, "grimac_alerts"));
	}

	public boolean isHooked() {
		return hooked;
	}

	/**
	 * Attempts to detect GrimAC via runtime reflection and subscribe to {@code FlagEvent}.
	 * Completely safe if GrimAC is not installed.
	 */
	public boolean tryHook() {
		if (hooked) {
			return true;
		}
		try {
			Class<?> providerClass = Class.forName("ac.grim.grimac.api.GrimAPIProvider");
			Method getMethod = providerClass.getMethod("get");
			Object api = getMethod.invoke(null);
			if (api == null) {
				log.debug("[MejtaDiscord] GrimAC API provider returned null; GrimAC bridge idle");
				return false;
			}
			Class<?> flagEventClass = findFlagEventClass();
			if (flagEventClass == null) {
				log.debug("[MejtaDiscord] GrimAC FlagEvent class not found; GrimAC bridge idle");
				return false;
			}
			Method getEventBus = api.getClass().getMethod("getEventBus");
			Object eventBus = getEventBus.invoke(api);
			if (eventBus == null) {
				return false;
			}
			Consumer<Object> listener = this::handleReflectedFlagEvent;
			if (subscribeEventBus(eventBus, flagEventClass, listener)) {
				hooked = true;
				log.info("[MejtaDiscord] Hooked into GrimAC FlagEvent for Discord alerts");
				return true;
			}
			log.warn("[MejtaDiscord] GrimAC detected, but EventBus#subscribe signature was unrecognized");
		} catch (ClassNotFoundException | NoClassDefFoundError e) {
			log.debug("[MejtaDiscord] GrimAC not detected; GrimAC alert bridge idle");
		} catch (Throwable t) {
			log.warn("[MejtaDiscord] Could not hook GrimAC API ({}): GrimAC alert bridge idle", t.getClass().getSimpleName());
		}
		return false;
	}

	/**
	 * Processes a GrimAC violation and queues a Discord embed if enabled, above {@code min_vl}, and
	 * outside the per-player/per-check cooldown.
	 *
	 * @return {@code true} if queued to the configured webhook
	 */
	public boolean onViolation(UUID playerUuid, String playerName, String checkName, double vl, int pingMs, double tps, String verbose) {
		Config cfg = configSupplier.get();
		if (cfg == null || !cfg.enabled()) {
			return false;
		}
		if (vl < cfg.minVl()) {
			return false;
		}
		long now = clockMillis.getAsLong();
		long cooldownMs = Math.max(0, cfg.cooldownSeconds()) * 1000L;
		String key = (playerUuid != null ? playerUuid.toString() : String.valueOf(playerName)) + ":" + checkName;
		if (cooldownMs > 0) {
			Long prev = lastAlertByKey.get(key);
			if (prev != null && now - prev < cooldownMs) {
				return false;
			}
			lastAlertByKey.put(key, now);
			pruneCooldownsIfNeeded(now, cooldownMs);
		}
		JsonObject payload = Embeds.grimAlert(cfg.username(), cfg.avatarUrl(), playerUuid, playerName, checkName,
				vl, pingMs, tps, verbose, Instant.ofEpochMilli(now));
		boolean sent = sender.send(cfg.webhook(), payload, vl >= 10.0);
		if (sent && alertCounter != null) {
			alertCounter.increment();
		}
		return sent;
	}

	private void handleReflectedFlagEvent(Object event) {
		try {
			Object user = invokeNoArg(event, "getUser");
			Object check = invokeNoArg(event, "getCheck");
			UUID uuid = user == null ? null : (UUID) invokeNoArg(user, "getUniqueId");
			String playerName = user == null ? "Unknown" : String.valueOf(invokeNoArg(user, "getName"));
			String checkName = check == null ? "Unknown" : String.valueOf(invokeNoArg(check, "getCheckName"));
			double vl = toDouble(invokeNoArg(event, "getViolations"));
			if (vl <= 0 && check != null) {
				vl = toDouble(invokeNoArg(check, "getViolations"));
			}
			Object verboseObj = invokeNoArg(event, "getVerbose");
			String verbose = verboseObj == null ? "" : String.valueOf(verboseObj);

			int pingMs = 0;
			double tps = 20.0;
			MinecraftServer server = serverSupplier == null ? null : serverSupplier.get();
			if (server != null) {
				tps = MejtaDiscord.computeTps(server.getAverageTickTimeNanos());
				if (uuid != null) {
					ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
					if (sp != null) {
						pingMs = sp.connection.latency();
					}
				}
			}
			if (pingMs == 0 && user != null) {
				Object txPing = invokeNoArg(user, "getTransactionPing");
				if (txPing instanceof Number n) {
					pingMs = n.intValue();
				}
			}
			onViolation(uuid, playerName, checkName, vl, pingMs, tps, verbose);
		} catch (Throwable t) {
			log.debug("[MejtaDiscord] Failed reading GrimAC FlagEvent: {}", t.getClass().getSimpleName());
		}
	}

	private static Class<?> findFlagEventClass() {
		String[] candidates = {
				"ac.grim.grimac.api.event.events.FlagEvent",
				"ac.grim.grimac.api.events.FlagEvent"
		};
		for (String name : candidates) {
			try {
				return Class.forName(name);
			} catch (ClassNotFoundException ignored) {
				// try next
			}
		}
		return null;
	}

	private boolean subscribeEventBus(Object eventBus, Class<?> flagEventClass, Consumer<Object> listener) throws Exception {
		// Try subscribe(Object plugin, Class<T> eventClass, Consumer<T> listener)
		for (Method m : eventBus.getClass().getMethods()) {
			if (!m.getName().equals("subscribe")) {
				continue;
			}
			Class<?>[] params = m.getParameterTypes();
			if (params.length == 3 && params[1] == Class.class && Consumer.class.isAssignableFrom(params[2])) {
				m.invoke(eventBus, this, flagEventClass, listener);
				return true;
			}
			if (params.length == 2 && params[0] == Class.class && Consumer.class.isAssignableFrom(params[1])) {
				m.invoke(eventBus, flagEventClass, listener);
				return true;
			}
		}
		return false;
	}

	private static Object invokeNoArg(Object target, String methodName) {
		try {
			Method m = target.getClass().getMethod(methodName);
			return m.invoke(target);
		} catch (Throwable ignored) {
			return null;
		}
	}

	private static double toDouble(Object value) {
		return value instanceof Number n ? n.doubleValue() : 0.0;
	}

	private void pruneCooldownsIfNeeded(long now, long cooldownMs) {
		if (lastAlertByKey.size() <= MAX_COOLDOWN_ENTRIES) {
			return;
		}
		for (Iterator<Map.Entry<String, Long>> it = lastAlertByKey.entrySet().iterator(); it.hasNext();) {
			if (now - it.next().getValue() >= cooldownMs) {
				it.remove();
			}
		}
	}
}
