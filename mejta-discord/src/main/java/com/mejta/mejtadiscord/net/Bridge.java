package com.mejta.mejtadiscord.net;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;

import com.google.gson.JsonObject;

import com.mejta.mejtadiscord.text.Inbound;
import com.mejta.mejtadiscord.text.Redactor;

/**
 * Owns MejtaDiscord's connections: one {@link WebhookClient} per configured webhook (notifications and
 * the chat relay) and, when the chat relay to Minecraft is on, one {@link GatewayClient}. Applying new
 * settings rebuilds only what changed, so editing the chat format does not drop queued alerts.
 *
 * <p>Contains no Minecraft code; the addon feeds it settings and receives {@link Events}.
 */
public final class Bridge implements AutoCloseable {
	/** The name of the chat relay's webhook in status output. */
	public static final String CHAT = "chat";

	/**
	 * @param webhooks      notification webhooks by name; empty URLs mean not configured
	 * @param chatWebhook   the chat relay's webhook, used only with {@code chatToDiscord}, but always
	 *                      redacted from logs
	 * @param token         bot token, empty if the Discord-to-Minecraft relay is not set up
	 */
	public record Config(boolean enabled, Map<String, String> webhooks, String chatWebhook, boolean chatToDiscord, boolean chatToMinecraft,
			String token, String channelId, int maxAttempts, int queueSize, boolean slashCommandsEnabled, boolean syncEnabled) {
		public Config {
			webhooks = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(webhooks)); // keeps the order for status output
		}

		/** Convenience constructor with slash commands and role sync off. */
		public Config(boolean enabled, Map<String, String> webhooks, String chatWebhook, boolean chatToDiscord, boolean chatToMinecraft,
				String token, String channelId, int maxAttempts, int queueSize) {
			this(enabled, webhooks, chatWebhook, chatToDiscord, chatToMinecraft, token, channelId, maxAttempts, queueSize, false, false);
		}

		boolean gatewayWanted() {
			if (!enabled || token.isEmpty()) {
				return false;
			}
			return (chatToMinecraft && !channelId.isEmpty()) || slashCommandsEnabled || syncEnabled;
		}

		int intents() {
			return syncEnabled ? GatewayClient.SYNC_INTENTS : GatewayClient.CHAT_INTENTS;
		}

		/** Never prints the URLs or the token, only whether they are set. */
		@Override
		public String toString() {
			Map<String, String> set = new LinkedHashMap<>();
			webhooks.forEach((name, url) -> set.put(name, url.isEmpty() ? "not set" : "set"));
			return "Config[enabled=" + enabled + ", webhooks=" + set + ", chatWebhook=" + (chatWebhook.isEmpty() ? "not set" : "set")
					+ ", chatToDiscord=" + chatToDiscord + ", chatToMinecraft=" + chatToMinecraft + ", token=" + (token.isEmpty() ? "not set" : "set")
					+ ", channelId=" + channelId + ", maxAttempts=" + maxAttempts + ", queueSize=" + queueSize
					+ ", slashCommandsEnabled=" + slashCommandsEnabled + ", syncEnabled=" + syncEnabled + "]";
		}
	}

	/** Called on MejtaDiscord's own threads, never the server thread: hand work over. */
	public interface Events {
		void inbound(Inbound message);

		default void webhookDisabled(String webhook, int httpStatus) {
		}

		default void dropped(String webhook, long total) {
		}

		default void gatewayState(GatewayClient.State state, String detail) {
		}

		default void gatewayReady(String botUserId, String applicationId) {
		}

		default void interaction(JsonObject interaction) {
		}

		default void guildMemberUpdate(JsonObject member) {
		}
	}

	private final HttpClient http;
	private final Redactor redactor;
	private final Logger log;
	private final Events events;
	private final URI gatewayUrl;
	private final long backoffMs;

	private final Map<String, WebhookClient> webhooks = new LinkedHashMap<>();
	private final Map<String, String> urls = new LinkedHashMap<>();
	private Config config;
	private volatile GatewayClient gateway;
	private volatile String channelId = "";
	private boolean closed;

	public Bridge(HttpClient http, Redactor redactor, Logger log, Events events, URI gatewayUrl, long backoffMs) {
		this.http = http;
		this.redactor = redactor;
		this.log = log;
		this.events = events;
		this.gatewayUrl = gatewayUrl;
		this.backoffMs = backoffMs;
	}

	public void apply(Config next) {
		GatewayClient old;
		synchronized (this) {
			if (closed) {
				return;
			}
			old = applyLocked(next);
		}
		if (old != null) {
			old.close(); // outside the lock: status and send() do not wait for it
		}
	}

	/** @return the gateway client to close, if it was replaced */
	private GatewayClient applyLocked(Config next) {
		List<String> secrets = new ArrayList<>(next.webhooks().values());
		secrets.add(next.chatWebhook()); // even when chat.to_discord is off: it is still a secret
		secrets.add(next.token());
		redactor.setSecrets(secrets);

		Map<String, String> wanted = new LinkedHashMap<>();
		if (next.enabled()) {
			next.webhooks().forEach((name, url) -> {
				if (!url.isEmpty()) {
					wanted.put(name, url);
				}
			});
			if (next.chatToDiscord() && !next.chatWebhook().isEmpty()) {
				wanted.put(CHAT, next.chatWebhook());
			}
		}
		boolean deliveryChanged = config != null && (config.maxAttempts() != next.maxAttempts() || config.queueSize() != next.queueSize());
		for (String name : List.copyOf(webhooks.keySet())) {
			String url = wanted.get(name);
			if (!Objects.equals(urls.get(name), url)) {
				retire(webhooks.remove(name));
				urls.remove(name);
			} else if (deliveryChanged) {
				// Same webhook, new limits: queued messages move to the new client instead of being lost.
				WebhookClient replaced = webhooks.remove(name);
				WebhookClient fresh = create(name, url, next);
				if (fresh != null) {
					for (WebhookClient.Message m : replaced.drainQueue()) {
						fresh.offer(m); // a smaller queue drops (and counts) routine messages first
					}
				} else {
					urls.remove(name);
				}
				retire(replaced);
			}
		}
		wanted.forEach((name, url) -> {
			if (!webhooks.containsKey(name)) {
				create(name, url, next);
			}
		});

		boolean gatewayChanged = config == null || config.gatewayWanted() != next.gatewayWanted()
				|| !config.token().equals(next.token()) || config.intents() != next.intents();
		channelId = next.channelId();
		config = next;
		GatewayClient old = null;
		if (gatewayChanged) {
			old = gateway;
			gateway = null;
			if (next.gatewayWanted()) {
				startGateway(next.token(), next.intents());
			}
		}
		return old;
	}

	/** Creates and registers a client; {@code null} if the URL cannot be used. */
	private WebhookClient create(String name, String url, Config settings) {
		try {
			WebhookClient client = new WebhookClient(name, URI.create(url), http, redactor, log, listener(), settings.queueSize(),
					settings.maxAttempts(), 1000);
			webhooks.put(name, client);
			urls.put(name, url);
			return client;
		} catch (IllegalArgumentException e) {
			log.warn("[MejtaDiscord] Webhook '{}' has an invalid URL; it is not used", name);
			return null;
		}
	}

	private void startGateway(String token, int intents) {
		// A replaced client is closed outside the lock, so until then its callbacks are ignored here.
		GatewayClient[] self = new GatewayClient[1];
		AtomicBoolean warnedEmptyContent = new AtomicBoolean(false);
		GatewayClient client = new GatewayClient(gatewayUrl, token, intents, http, redactor, log, new GatewayClient.Handler() {
			@Override
			public void onMessage(JsonObject message) {
				GatewayClient g = gateway;
				if (g != null && g == self[0]) {
					String targetChannel = channelId;
					Optional<Inbound> parsed = Inbound.from(message, targetChannel, g.botUserId());
					if (parsed.isPresent()) {
						events.inbound(parsed.get());
					} else if (Inbound.looksLikeMissingMessageContentIntent(message, targetChannel, g.botUserId())
							&& warnedEmptyContent.compareAndSet(false, true)) {
						log.warn("Received an empty Discord message in the chat channel — 'Message Content Intent' appears to be disabled in the Discord Developer Portal (Bot -> Privileged Gateway Intents).");
					}
				}
			}

			@Override
			public void onState(GatewayClient.State state, String detail) {
				if (gateway == self[0]) {
					events.gatewayState(state, detail);
				}
			}

			@Override
			public void onReady(String botUserId, String applicationId) {
				if (gateway == self[0]) {
					events.gatewayReady(botUserId, applicationId);
				}
			}

			@Override
			public void onInteraction(JsonObject interaction) {
				if (gateway == self[0]) {
					events.interaction(interaction);
				}
			}

			@Override
			public void onGuildMemberUpdate(JsonObject member) {
				if (gateway == self[0]) {
					events.guildMemberUpdate(member);
				}
			}
		}, backoffMs);
		self[0] = client; // before start(): callbacks only begin after it
		gateway = client;
		client.start();
	}

	/** Restarts the gateway connection, for example after fixing the Message Content intent. */
	public boolean reconnectGateway() {
		GatewayClient old;
		synchronized (this) {
			if (closed || config == null || !config.gatewayWanted()) {
				return false;
			}
			old = gateway;
			startGateway(config.token(), config.intents());
		}
		if (old != null) {
			old.close(); // its callbacks no longer reach anyone: gateway already points at the new client
		}
		return true;
	}

	/**
	 * Gives webhooks that Discord refused (401, 403 or 404) a new client, for example after the webhook
	 * was restored or a permission fixed. A wrong URL is simply refused again.
	 *
	 * @return the names of the webhooks re-enabled
	 */
	public synchronized List<String> reenableWebhooks() {
		List<String> names = new ArrayList<>();
		if (closed || config == null) {
			return names;
		}
		for (String name : List.copyOf(webhooks.keySet())) {
			if (webhooks.get(name).status() == WebhookClient.Status.DISABLED) {
				retire(webhooks.remove(name));
				if (create(name, urls.get(name), config) != null) {
					names.add(name);
				}
			}
		}
		return names;
	}

	private WebhookClient.Listener listener() {
		return new WebhookClient.Listener() {
			@Override
			public void disabled(String webhook, int httpStatus) {
				events.webhookDisabled(webhook, httpStatus);
			}

			@Override
			public void dropped(String webhook, long total) {
				events.dropped(webhook, total);
			}
		};
	}

	/** Old clients finish what they have queued in the background, so applying settings never blocks. */
	private void retire(WebhookClient client) {
		if (client == null) {
			return;
		}
		Threads.daemon("MejtaDiscord-Retire-" + client.name(), () -> client.close(Duration.ofSeconds(3)), redactor, log).start();
	}

	/** Queues a payload for the named webhook. {@code false} if it is not configured, disabled or full. */
	public boolean send(String webhook, JsonObject payload, boolean important) {
		WebhookClient client;
		synchronized (this) {
			client = webhooks.get(webhook);
		}
		return client != null && client.offer(new WebhookClient.Message(payload, important));
	}

	public synchronized boolean hasWebhook(String name) {
		return webhooks.containsKey(name);
	}

	public synchronized Optional<GatewayClient.State> gatewayState() {
		return Optional.ofNullable(gateway).map(GatewayClient::state);
	}

	public synchronized Optional<String> applicationId() {
		return Optional.ofNullable(gateway).map(GatewayClient::applicationId).filter(id -> !id.isEmpty());
	}

	/** Human-readable status for {@code /mejtaadmin mejtadiscord status}. Contains no secrets. */
	public synchronized List<String> statusLines() {
		List<String> lines = new ArrayList<>();
		if (config == null) {
			lines.add("Not started (the server is not running).");
			return lines;
		}
		if (!config.enabled()) {
			lines.add("Disabled (setting 'enabled' is off).");
			return lines;
		}
		List<String> names = new ArrayList<>(config.webhooks().keySet());
		names.add(CHAT);
		for (String name : names) {
			WebhookClient c = webhooks.get(name);
			if (c == null) {
				lines.add("Webhook '" + name + "': not set");
				continue;
			}
			String line = "Webhook '" + name + "': " + c.status().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ", " + c.sentCount()
					+ " sent, " + c.droppedCount() + " dropped, " + c.pending() + " queued";
			lines.add(line);
			if (!c.lastError().isEmpty()) {
				lines.add("  last error: " + redactor.scrub(c.lastError()));
			}
		}
		if (!config.chatToMinecraft()) {
			lines.add("Discord to Minecraft: off");
		} else if (config.token().isEmpty() || config.channelId().isEmpty()) {
			lines.add("Discord to Minecraft: needs " + (config.token().isEmpty() ? "bot.token" : "")
					+ (config.token().isEmpty() && config.channelId().isEmpty() ? " and " : "")
					+ (config.channelId().isEmpty() ? "chat.to_minecraft.channel_id" : ""));
		} else if (gateway != null) {
			String error = gateway.lastError();
			lines.add("Discord to Minecraft: " + gateway.state().name().toLowerCase(Locale.ROOT)
					+ (error.isEmpty() ? "" : " (" + redactor.scrub(error) + ")"));
		}
		return lines;
	}

	@Override
	public void close() {
		close(Duration.ofSeconds(3));
	}

	/** Stops the gateway and gives queued webhook messages up to {@code drain} to go out. */
	public void close(Duration drain) {
		List<WebhookClient> clients;
		GatewayClient g;
		synchronized (this) {
			if (closed) {
				return;
			}
			closed = true;
			clients = new ArrayList<>(webhooks.values());
			webhooks.clear();
			g = gateway;
			gateway = null;
		}
		if (g != null) {
			g.close();
		}
		long end = System.nanoTime() + drain.toNanos();
		for (WebhookClient c : clients) {
			c.close(Duration.ofNanos(Math.max(0, end - System.nanoTime())));
		}
	}
}
