package com.mejta.mejtadiscord;

import java.io.IOException;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.slf4j.Logger;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.server.MinecraftServer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtadiscord.net.Bridge;
import com.mejta.mejtadiscord.text.Embeds;

/**
 * Tracks server running state in {@link DataStore} under {@code lifecycle/state} and posts Discord
 * embeds for Crash Recovery Detected, Server Online, and Server Offline / Restarting events.
 */
public final class LifecycleBridge {
	public static final String STATE_KEY = "lifecycle/state";

	public record Config(boolean enabled, String webhook, boolean crashDetection, String username, String avatarUrl) {
		public Config {
			webhook = webhook == null || webhook.isBlank() ? Bridge.CHAT : webhook.strip().toLowerCase(java.util.Locale.ROOT);
			username = username == null ? "Mejta" : username;
			avatarUrl = avatarUrl == null ? "" : avatarUrl;
		}
	}

	public record State(boolean running, long startedAtMillis, int lastPlayerCount) {
		public JsonObject toJson() {
			JsonObject obj = new JsonObject();
			obj.addProperty("running", running);
			obj.addProperty("startedAtMillis", startedAtMillis);
			obj.addProperty("lastPlayerCount", Math.max(0, lastPlayerCount));
			return obj;
		}

		public static Optional<State> fromJson(JsonObject obj) {
			if (obj == null) {
				return Optional.empty();
			}
			boolean running = boolVal(obj, "running");
			long startedAtMillis = longVal(obj, "startedAtMillis");
			int lastPlayerCount = (int) Math.max(0L, longVal(obj, "lastPlayerCount"));
			return Optional.of(new State(running, startedAtMillis, lastPlayerCount));
		}

		private static boolean boolVal(JsonObject obj, String key) {
			JsonElement el = obj.get(key);
			return el != null && el.isJsonPrimitive() && el.getAsBoolean();
		}

		private static long longVal(JsonObject obj, String key) {
			JsonElement el = obj.get(key);
			if (el != null && el.isJsonPrimitive()) {
				try {
					return el.getAsLong();
				} catch (NumberFormatException ignored) {
					return 0L;
				}
			}
			return 0L;
		}
	}

	@FunctionalInterface
	public interface Sender {
		boolean send(String webhook, JsonObject payload, boolean important);
	}

	private final DataStore dataStore;
	private final Supplier<Config> configSupplier;
	private final Sender sender;
	private final LongSupplier clockMillis;
	private final Logger log;

	private volatile boolean activeSession;
	private volatile long sessionStartedAtMillis;
	private volatile int sessionLastPlayerCount;

	public LifecycleBridge(DataStore dataStore, Supplier<Config> configSupplier, Sender sender,
			LongSupplier clockMillis, Logger log) {
		this.dataStore = Objects.requireNonNull(dataStore, "dataStore");
		this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier");
		this.sender = Objects.requireNonNull(sender, "sender");
		this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis");
		this.log = Objects.requireNonNull(log, "log");
	}

	/** Handles Fabric {@code SERVER_STARTED}. */
	public void onServerStarted(MinecraftServer server) {
		String mcVersion = server == null ? "Unknown" : server.getServerVersion();
		int playerCount = safePlayerCount(server);
		onStarted(mcVersion, playerCount);
	}

	/** Handles Fabric {@code SERVER_STOPPING} before the bridge drains and closes. */
	public void onServerStopping(MinecraftServer server) {
		onStopping(safePlayerCount(server));
	}

	/** Updates persisted {@code lastPlayerCount} asynchronously while the server is running. */
	public void updatePlayerCount(MinecraftServer server) {
		updatePlayerCount(safePlayerCount(server));
	}

	/** Updates persisted {@code lastPlayerCount} asynchronously while the server is running. */
	public synchronized void updatePlayerCount(int playerCount) {
		int clamped = Math.max(0, playerCount);
		sessionLastPlayerCount = clamped;
		if (activeSession) {
			dataStore.write(STATE_KEY, new State(true, sessionStartedAtMillis, clamped).toJson());
		}
	}

	/**
	 * Reads previous state, emits a Crash Recovery Detected embed if {@code running} was still
	 * {@code true} and crash detection is enabled, writes {@code running: true}, and emits Server Online.
	 */
	public synchronized void onStarted(String mcVersion, int playerCount) {
		long nowMillis = clockMillis.getAsLong();
		Instant now = Instant.ofEpochMilli(nowMillis);
		int clampedPlayers = Math.max(0, playerCount);
		Config cfg = configSupplier.get();

		Optional<State> previous = Optional.empty();
		try {
			previous = dataStore.read(STATE_KEY).flatMap(State::fromJson);
		} catch (Exception e) {
			log.warn("[MejtaDiscord] Failed to read lifecycle state: {}", e.toString());
		}

		if (previous.isPresent() && previous.get().running() && cfg != null && cfg.enabled() && cfg.crashDetection()) {
			State prev = previous.get();
			String lastRunUptime = prev.startedAtMillis() > 0L && nowMillis >= prev.startedAtMillis()
					? formatUptime(nowMillis - prev.startedAtMillis())
					: "";
			JsonObject crashPayload = Embeds.crashRecovery(cfg.username(), cfg.avatarUrl(),
					prev.lastPlayerCount(), lastRunUptime, now);
			sender.send(cfg.webhook(), crashPayload, true);
		}

		sessionStartedAtMillis = nowMillis;
		sessionLastPlayerCount = clampedPlayers;
		activeSession = true;
		State nextState = new State(true, nowMillis, clampedPlayers);
		try {
			dataStore.writeNow(STATE_KEY, nextState.toJson());
		} catch (IOException e) {
			log.warn("[MejtaDiscord] Could not synchronously persist lifecycle start state ({}); queuing async write", e.toString());
			dataStore.write(STATE_KEY, nextState.toJson());
		}

		if (cfg != null && cfg.enabled()) {
			JsonObject onlinePayload = Embeds.serverOnline(cfg.username(), cfg.avatarUrl(), mcVersion, now);
			sender.send(cfg.webhook(), onlinePayload, true);
		}
	}

	/**
	 * Synchronously persists {@code running: false} via {@link DataStore#writeNow} and queues the
	 * Server Offline / Restarting embed with formatted uptime and online player count.
	 */
	public synchronized void onStopping(int onlinePlayers) {
		long nowMillis = clockMillis.getAsLong();
		Instant now = Instant.ofEpochMilli(nowMillis);
		int clampedPlayers = Math.max(0, onlinePlayers);

		long startedAt = sessionStartedAtMillis;
		if (startedAt <= 0L) {
			try {
				startedAt = dataStore.read(STATE_KEY).flatMap(State::fromJson).map(State::startedAtMillis).orElse(nowMillis);
			} catch (Exception ignored) {
				startedAt = nowMillis;
			}
		}
		long uptimeMillis = startedAt > 0L && nowMillis >= startedAt ? nowMillis - startedAt : 0L;
		String formattedUptime = formatUptime(uptimeMillis);

		activeSession = false;
		sessionLastPlayerCount = clampedPlayers;
		State stoppedState = new State(false, startedAt, clampedPlayers);
		try {
			dataStore.writeNow(STATE_KEY, stoppedState.toJson());
		} catch (IOException e) {
			log.warn("[MejtaDiscord] Failed to write lifecycle stop state synchronously: {}", e.toString());
			dataStore.write(STATE_KEY, stoppedState.toJson());
		}

		Config cfg = configSupplier.get();
		if (cfg != null && cfg.enabled()) {
			JsonObject offlinePayload = Embeds.serverOffline(cfg.username(), cfg.avatarUrl(),
					formattedUptime, clampedPlayers, now);
			sender.send(cfg.webhook(), offlinePayload, true);
		}
	}

	/** Formats an elapsed duration in milliseconds, e.g. {@code "2h 14m"}, {@code "14m 30s"}, {@code "45s"}. */
	public static String formatUptime(long uptimeMillis) {
		if (uptimeMillis <= 0L) {
			return "0s";
		}
		long totalSeconds = uptimeMillis / 1000L;
		long days = totalSeconds / 86_400L;
		long hours = (totalSeconds % 86_400L) / 3600L;
		long minutes = (totalSeconds % 3600L) / 60L;
		long seconds = totalSeconds % 60L;

		if (days > 0L) {
			return days + "d " + hours + "h " + minutes + "m";
		}
		if (hours > 0L) {
			return hours + "h " + minutes + "m";
		}
		if (minutes > 0L) {
			return seconds > 0L ? minutes + "m " + seconds + "s" : minutes + "m";
		}
		return seconds + "s";
	}

	private static int safePlayerCount(MinecraftServer server) {
		if (server == null) {
			return 0;
		}
		try {
			return MejtaCoreAPI.presence().publiclyOnline(server).size();
		} catch (Throwable ignored) {
			return server.getPlayerList() == null ? 0 : server.getPlayerList().getPlayerCount();
		}
	}
}
