package com.mejta.mejtadiscord.net;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import com.mejta.mejtadiscord.text.Redactor;

/**
 * A minimal Discord Gateway (v10, JSON) client on Java's built-in WebSocket: enough to receive
 * messages for the Discord-to-Minecraft chat relay. It identifies with the bot token and intents,
 * keeps the heartbeat, detects dead ("zombie") connections, resumes after disconnects and reconnects
 * with exponential backoff. Fatal close codes (invalid token, intents not allowed) stop it with a
 * clear reason instead of retrying forever. A handshake that stalls (no HELLO, or no READY/RESUMED)
 * is dropped and retried; a session that cannot be resumed after a few tries is replaced by a new one.
 *
 * <p>All protocol state is changed on one internal thread. A task that fails there reconnects rather
 * than ending the reconnect loop. The token is never logged.
 */
public final class GatewayClient implements AutoCloseable {
	public enum State {
		STOPPED,
		CONNECTING,
		IDENTIFYING,
		RESUMING,
		READY,
		BACKOFF,
		/** Stopped for good: see {@link #lastError()}. */
		FAILED
	}

	public interface Handler {
		/** A {@code MESSAGE_CREATE} dispatch's data. Called on the gateway thread; hand work over quickly. */
		void onMessage(JsonObject message);

		default void onState(State state, String detail) {
		}

		/** Called when the gateway finishes identifying and receives {@code READY}. */
		default void onReady(String botUserId, String applicationId) {
		}

		/** An {@code INTERACTION_CREATE} dispatch's data (slash commands). */
		default void onInteraction(JsonObject interaction) {
		}

		/** A {@code GUILD_MEMBER_UPDATE} dispatch's data (role / boost changes). */
		default void onGuildMemberUpdate(JsonObject member) {
		}
	}

	/** GUILDS | GUILD_MESSAGES | MESSAGE_CONTENT (privileged: enable it in the Developer Portal). */
	public static final int CHAT_INTENTS = (1) | (1 << 9) | (1 << 15);
	/** {@link #CHAT_INTENTS} plus GUILD_MEMBERS (privileged: required for live GUILD_MEMBER_UPDATE role sync). */
	public static final int SYNC_INTENTS = CHAT_INTENTS | (1 << 1);
	public static final int INTENT_GUILD_MEMBERS = 1 << 1;
	public static final int INTENT_MESSAGE_CONTENT = 1 << 15;
	public static final String DEVELOPER_PORTAL_INTENTS_PATH = "https://discord.com/developers/applications -> Your App -> Bot -> Privileged Gateway Intents";

	private static final Set<Integer> FATAL = Set.of(4004, 4010, 4011, 4012, 4013, 4014);
	/** How long Discord may take to send HELLO after connecting, and READY or RESUMED after IDENTIFY or RESUME. */
	static final long HANDSHAKE_TIMEOUT_MS = 20_000;
	/** The backoff is reset only once a connection has stayed ready this long, so a flapping connection keeps backing off. */
	private static final long STABLE_MS = 60_000;
	/** Failed resumes in a row, or time without READY, after which the session is given up and the bot identifies afresh. */
	private static final int MAX_RESUME_ATTEMPTS = 3;
	private static final long RESUME_GIVE_UP_NANOS = TimeUnit.MINUTES.toNanos(2);

	private final URI gatewayUrl;
	private final String token;
	private final int intents;
	private final HttpClient http;
	private final Redactor redactor;
	private final Logger log;
	private final Handler handler;
	private final long baseBackoffMs;
	private final long handshakeTimeoutMs;
	private final ScheduledThreadPoolExecutor exec;

	// Only touched on exec.
	private WebSocket socket;
	private CompletableFuture<?> sending = CompletableFuture.completedFuture(null);
	private ScheduledFuture<?> heartbeat;
	/** Waits for HELLO, then for READY or RESUMED. */
	private ScheduledFuture<?> handshakeTimeout;
	/** Resets the backoff once the connection has been ready for {@link #STABLE_MS}. */
	private ScheduledFuture<?> stableTimer;
	private ScheduledFuture<?> pendingReconnect;
	private boolean acked = true;
	private Integer sequence;
	private String sessionId;
	private URI resumeUrl;
	/** Connections that tried to resume since the last READY or RESUMED. */
	private int resumeAttempts;
	/** Whether, and since when ({@link System#nanoTime}), the connection has not been ready. */
	private boolean down;
	private long downSince;
	private long backoffMs;
	private int connectionId;
	/** Set by {@link #close} on the caller's thread too, so queued tasks stop at once. */
	private volatile boolean closing;

	private volatile State state = State.STOPPED;
	private volatile String lastError = "";
	private volatile String botUserId = "";
	private volatile String applicationId = "";

	public GatewayClient(URI gatewayUrl, String token, int intents, HttpClient http, Redactor redactor, Logger log, Handler handler,
			long baseBackoffMs) {
		this(gatewayUrl, token, intents, http, redactor, log, handler, baseBackoffMs, HANDSHAKE_TIMEOUT_MS);
	}

	/** @param handshakeTimeoutMs see {@link #HANDSHAKE_TIMEOUT_MS} (tests use less) */
	GatewayClient(URI gatewayUrl, String token, int intents, HttpClient http, Redactor redactor, Logger log, Handler handler,
			long baseBackoffMs, long handshakeTimeoutMs) {
		this.gatewayUrl = gatewayUrl;
		this.token = token;
		this.intents = intents;
		this.http = http;
		this.redactor = redactor;
		this.log = log;
		this.handler = handler;
		this.baseBackoffMs = Math.max(1, baseBackoffMs);
		this.backoffMs = this.baseBackoffMs;
		this.handshakeTimeoutMs = Math.max(1, handshakeTimeoutMs);
		this.exec = new ScheduledThreadPoolExecutor(1, r -> Threads.daemon("MejtaDiscord-Gateway", r, redactor, log));
		// On close, a pending reconnect or heartbeat is discarded instead of being waited for.
		this.exec.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
		this.exec.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
		this.exec.setRemoveOnCancelPolicy(true);
	}

	public State state() {
		return state;
	}

	/** Redacted. */
	public String lastError() {
		return lastError;
	}

	/** The bot's own user ID, once ready: messages from it are ignored. */
	public String botUserId() {
		return botUserId;
	}

	/** The bot's application ID, learned from {@code READY} ({@code application.id}). */
	public String applicationId() {
		return applicationId;
	}

	public void start() {
		String required = describeRequiredIntents(intents);
		if (!required.isEmpty()) {
			log.info("[MejtaDiscord] Connecting to Discord Gateway (required Privileged Gateway Intents: {}; enable at {})",
					required, DEVELOPER_PORTAL_INTENTS_PATH);
		}
		run(() -> connect(gatewayUrl));
	}

	/** Human-readable list of Discord Privileged Gateway Intents required by {@code intents}. */
	public static String describeRequiredIntents(int intents) {
		boolean msgContent = (intents & INTENT_MESSAGE_CONTENT) != 0;
		boolean serverMembers = (intents & INTENT_GUILD_MEMBERS) != 0;
		if (msgContent && serverMembers) {
			return "Message Content Intent (Discord->MC chat) and Server Members Intent (live GUILD_MEMBER_UPDATE role sync)";
		}
		if (msgContent) {
			return "Message Content Intent (Discord->MC chat)";
		}
		if (serverMembers) {
			return "Server Members Intent (live GUILD_MEMBER_UPDATE role sync)";
		}
		return "";
	}

	// ---------------------------------------------------------------- tasks on exec

	/** Runs a task on exec. Ignored once closed. */
	private void run(Runnable task) {
		try {
			exec.execute(guarded(task));
		} catch (RejectedExecutionException e) {
			// closed
		}
	}

	/** @return {@code null} once closed */
	private ScheduledFuture<?> schedule(Runnable task, long delayMs) {
		try {
			return exec.schedule(guarded(task), delayMs, TimeUnit.MILLISECONDS);
		} catch (RejectedExecutionException e) {
			return null;
		}
	}

	/** An exception would otherwise vanish into the executor and could end the reconnect loop for good. */
	private Runnable guarded(Runnable task) {
		return () -> {
			try {
				task.run();
			} catch (RuntimeException e) {
				failed(e);
			}
		};
	}

	private void failed(RuntimeException e) {
		String error = redactor.describe(e);
		log.warn("[MejtaDiscord] Gateway error, reconnecting: {}", error);
		try {
			lastError = error;
			dropConnection(4000, "internal error");
			scheduleReconnect();
		} catch (RuntimeException again) {
			log.error("[MejtaDiscord] Gateway could not recover: {}", redactor.describe(again));
		}
	}

	private static void cancel(ScheduledFuture<?> future) {
		if (future != null) {
			future.cancel(false);
		}
	}

	private void stopTimers() {
		stopHeartbeat();
		cancel(handshakeTimeout);
		handshakeTimeout = null;
		cancel(stableTimer);
		stableTimer = null;
	}

	private void setState(State next, String detail) {
		state = next;
		try {
			handler.onState(next, detail);
		} catch (RuntimeException e) {
			log.warn("[MejtaDiscord] Gateway state listener failed: {}", redactor.describe(e));
		}
	}

	// ---------------------------------------------------------------- connection

	private void connect(URI base) {
		if (closing) {
			return;
		}
		pendingReconnect = null;
		int id = ++connectionId;
		if (sessionId != null) {
			resumeAttempts++;
		}
		setState(sessionId != null ? State.RESUMING : State.CONNECTING, "");
		cancel(handshakeTimeout);
		handshakeTimeout = schedule(() -> handshakeExpired(id, "Discord sent no HELLO"), handshakeTimeoutMs);
		URI uri = withQuery(base);
		http.newWebSocketBuilder()
				.connectTimeout(Duration.ofSeconds(15))
				.buildAsync(uri, new Listener(id))
				.whenComplete((ws, error) -> {
					if (error == null && closing) {
						ws.abort();
						return;
					}
					run(() -> {
						if (error != null) {
							if (id == connectionId) {
								lastError = redactor.describe(error);
								scheduleReconnect();
							}
						} else if (id != connectionId || closing) {
							ws.abort();
						}
					});
				});
	}

	/** The connection opened but the handshake stalled: drop it and try again. */
	private void handshakeExpired(int id, String what) {
		if (id != connectionId || closing) {
			return;
		}
		lastError = what + " within " + handshakeTimeoutMs / 1000.0 + " s";
		log.warn("[MejtaDiscord] Gateway handshake timed out: {}", lastError);
		dropConnection(4000, "handshake timeout");
		scheduleReconnect();
	}

	private static URI withQuery(URI base) {
		String text = base.toString();
		return text.contains("?") ? base : URI.create(text + (text.endsWith("/") ? "" : "/") + "?v=10&encoding=json");
	}

	private void scheduleReconnect() {
		stopTimers();
		cancel(pendingReconnect);
		pendingReconnect = null;
		if (closing || state == State.FAILED) {
			return;
		}
		if (!down) {
			down = true;
			downSince = System.nanoTime();
		}
		if (sessionId != null && (resumeAttempts >= MAX_RESUME_ATTEMPTS || System.nanoTime() - downSince >= RESUME_GIVE_UP_NANOS)) {
			log.info("[MejtaDiscord] Could not resume the gateway session; starting a new one");
			clearSession();
		}
		long delay = backoffMs + ThreadLocalRandom.current().nextLong(Math.max(1, backoffMs / 2));
		backoffMs = Math.min(60_000, backoffMs * 2);
		setState(State.BACKOFF, lastError);
		URI target = sessionId != null && resumeUrl != null ? resumeUrl : gatewayUrl;
		pendingReconnect = schedule(() -> connect(target), delay);
	}

	/** The next connection identifies afresh, at the main gateway URL. */
	private void clearSession() {
		sessionId = null;
		sequence = null;
		resumeUrl = null;
		resumeAttempts = 0;
	}

	private void dropConnection(int code, String reason) {
		connectionId++; // late callbacks of the old socket are ignored
		stopTimers();
		WebSocket old = socket;
		socket = null;
		sending = CompletableFuture.completedFuture(null);
		if (old != null) {
			try {
				old.sendClose(code, reason).orTimeout(2, TimeUnit.SECONDS).whenComplete((w, e) -> old.abort());
			} catch (RuntimeException e) {
				old.abort();
			}
		}
	}

	private final class Listener implements WebSocket.Listener {
		private final int id;
		private final StringBuilder text = new StringBuilder();

		Listener(int id) {
			this.id = id;
		}

		@Override
		public void onOpen(WebSocket webSocket) {
			if (closing) {
				webSocket.abort();
				return;
			}
			// Set before any message is handled: both run on exec, in this order.
			run(() -> {
				if (id == connectionId && !closing) {
					socket = webSocket;
					sending = CompletableFuture.completedFuture(null); // a fresh send chain per connection
				} else {
					webSocket.abort();
				}
			});
			webSocket.request(1);
		}

		@Override
		public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
			text.append(data);
			if (last) {
				String payload = text.toString();
				text.setLength(0);
				run(() -> {
					if (id == connectionId) {
						handle(payload);
					}
				});
			}
			webSocket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
			run(() -> {
				if (id == connectionId) {
					closed(statusCode, reason);
				}
			});
			webSocket.abort();
			return null;
		}

		@Override
		public void onError(WebSocket webSocket, Throwable error) {
			run(() -> {
				if (id == connectionId) {
					lastError = redactor.describe(error);
					closed(-1, lastError);
				}
			});
		}
	}

	private void closed(int code, String reason) {
		socket = null;
		sending = CompletableFuture.completedFuture(null); // the old chain may still wait on the dead socket
		connectionId++;
		stopTimers();
		if (closing) {
			setState(State.STOPPED, "");
			return;
		}
		if (FATAL.contains(code)) {
			lastError = describeFatal(code, intents);
			log.error("[MejtaDiscord] Discord closed the gateway: {}. The bot will not reconnect until the settings are fixed.", lastError);
			setState(State.FAILED, lastError);
			return;
		}
		if (code == 4007 || code == 4009) {
			clearSession(); // cannot resume these
		}
		lastError = "gateway closed (" + code + (reason == null || reason.isEmpty() ? "" : ": " + redactor.scrub(reason)) + ")";
		scheduleReconnect();
	}

	static String describeFatal(int code) {
		return describeFatal(code, SYNC_INTENTS);
	}

	public static String describeFatal(int code, int intents) {
		return switch (code) {
			case 4004 -> "the bot token is invalid (4004)";
			case 4013 -> "invalid intents (4013)";
			case 4014 -> {
				boolean msgContent = (intents & INTENT_MESSAGE_CONTENT) != 0;
				boolean serverMembers = (intents & INTENT_GUILD_MEMBERS) != 0;
				String missing;
				if (msgContent && serverMembers) {
					missing = "'Message Content Intent' and 'Server Members Intent'";
				} else if (msgContent) {
					missing = "'Message Content Intent'";
				} else if (serverMembers) {
					missing = "'Server Members Intent'";
				} else {
					missing = "the required Privileged Gateway Intent(s)";
				}
				yield "Disallowed intent(s) (4014): enable " + missing + " in the Discord Developer Portal ("
						+ DEVELOPER_PORTAL_INTENTS_PATH + ")";
			}
			default -> "Discord refused the connection (" + code + ")";
		};
	}

	// ---------------------------------------------------------------- protocol

	private void handle(String raw) {
		try {
			handle(JsonParser.parseString(raw).getAsJsonObject());
		} catch (RuntimeException e) {
			// Never print the payload: it may hold message text. Exceptions on exec would be lost otherwise.
			log.warn("[MejtaDiscord] Ignoring a malformed gateway message: {}", redactor.describe(e));
		}
	}

	private void handle(JsonObject payload) {
		int op = payload.has("op") ? payload.get("op").getAsInt() : -1;
		JsonElement d = payload.get("d");
		switch (op) {
			case 10 -> hello(d.getAsJsonObject().get("heartbeat_interval").getAsLong());
			case 11 -> acked = true;
			case 1 -> sendHeartbeat();
			case 0 -> dispatch(payload);
			case 7 -> {
				dropConnection(4000, "reconnect requested");
				scheduleReconnect();
			}
			case 9 -> {
				boolean resumable = d != null && d.isJsonPrimitive() && d.getAsBoolean();
				if (!resumable) {
					clearSession();
				}
				dropConnection(4000, "invalid session");
				scheduleReconnect();
			}
			default -> {
			}
		}
	}

	private void hello(long interval) {
		stopHeartbeat();
		acked = true;
		long first = (long) (interval * ThreadLocalRandom.current().nextDouble());
		try {
			heartbeat = exec.scheduleAtFixedRate(guarded(this::heartbeatTick), first, interval, TimeUnit.MILLISECONDS);
		} catch (RejectedExecutionException e) {
			return; // closed
		}
		int id = connectionId;
		cancel(handshakeTimeout);
		handshakeTimeout = schedule(() -> handshakeExpired(id, "Discord did not confirm the " + (sessionId != null ? "RESUME" : "IDENTIFY")),
				handshakeTimeoutMs);
		if (sessionId != null) {
			JsonObject d = new JsonObject();
			d.addProperty("token", token);
			d.addProperty("session_id", sessionId);
			if (sequence != null) {
				d.addProperty("seq", sequence);
			} else {
				d.add("seq", JsonNull.INSTANCE);
			}
			send(op(6, d));
			setState(State.RESUMING, "");
		} else {
			JsonObject properties = new JsonObject();
			properties.addProperty("os", System.getProperty("os.name", "unknown"));
			properties.addProperty("browser", "MejtaDiscord");
			properties.addProperty("device", "MejtaDiscord");
			JsonObject d = new JsonObject();
			d.addProperty("token", token);
			d.addProperty("intents", intents);
			d.add("properties", properties);
			send(op(2, d));
			setState(State.IDENTIFYING, "");
		}
	}

	private void heartbeatTick() {
		if (!acked) {
			// No acknowledgement since the last heartbeat: the connection is dead even if not closed.
			lastError = "no heartbeat acknowledgement (zombie connection)";
			dropConnection(4000, "zombie connection");
			scheduleReconnect();
			return;
		}
		acked = false;
		sendHeartbeat();
	}

	private void sendHeartbeat() {
		JsonObject payload = new JsonObject();
		payload.addProperty("op", 1);
		if (sequence != null) {
			payload.addProperty("d", sequence);
		} else {
			payload.add("d", JsonNull.INSTANCE);
		}
		send(payload);
	}

	private void dispatch(JsonObject payload) {
		if (payload.has("s") && !payload.get("s").isJsonNull()) {
			sequence = payload.get("s").getAsInt();
		}
		String type = payload.has("t") && !payload.get("t").isJsonNull() ? payload.get("t").getAsString() : "";
		JsonObject d = payload.has("d") && payload.get("d").isJsonObject() ? payload.getAsJsonObject("d") : new JsonObject();
		switch (type) {
			case "READY" -> {
				sessionId = d.get("session_id").getAsString();
				resumeUrl = d.has("resume_gateway_url") ? URI.create(d.get("resume_gateway_url").getAsString()) : null;
				botUserId = d.has("user") && d.get("user").isJsonObject() && d.getAsJsonObject("user").has("id")
						? d.getAsJsonObject("user").get("id").getAsString() : "";
				applicationId = d.has("application") && d.get("application").isJsonObject() && d.getAsJsonObject("application").has("id")
						? d.getAsJsonObject("application").get("id").getAsString() : "";
				becameReady();
				setState(State.READY, "");
				try {
					handler.onReady(botUserId, applicationId);
				} catch (RuntimeException e) {
					log.warn("[MejtaDiscord] Ready handler failed: {}", redactor.describe(e));
				}
			}
			case "RESUMED" -> {
				becameReady();
				setState(State.READY, "resumed");
			}
			case "MESSAGE_CREATE" -> {
				try {
					handler.onMessage(d);
				} catch (RuntimeException e) {
					log.warn("[MejtaDiscord] Message handler failed: {}", redactor.describe(e));
				}
			}
			case "INTERACTION_CREATE" -> {
				try {
					handler.onInteraction(d);
				} catch (RuntimeException e) {
					log.warn("[MejtaDiscord] Interaction handler failed: {}", redactor.describe(e));
				}
			}
			case "GUILD_MEMBER_UPDATE" -> {
				try {
					handler.onGuildMemberUpdate(d);
				} catch (RuntimeException e) {
					log.warn("[MejtaDiscord] Guild member update handler failed: {}", redactor.describe(e));
				}
			}
			default -> {
			}
		}
	}

	private void becameReady() {
		cancel(handshakeTimeout);
		handshakeTimeout = null;
		resumeAttempts = 0;
		down = false;
		lastError = "";
		int id = connectionId;
		cancel(stableTimer);
		stableTimer = schedule(() -> {
			if (id == connectionId && state == State.READY) {
				backoffMs = baseBackoffMs;
			}
		}, STABLE_MS);
	}

	private static JsonObject op(int op, JsonObject d) {
		JsonObject payload = new JsonObject();
		payload.addProperty("op", op);
		payload.add("d", d);
		return payload;
	}

	/** Java's WebSocket allows one outstanding send; sends are chained. Called on exec only. */
	private void send(JsonObject payload) {
		WebSocket ws = socket;
		if (ws == null) {
			return;
		}
		String text = payload.toString();
		sending = sending.handle((r, e) -> null).thenCompose(v -> ws.sendText(text, true));
	}

	private void stopHeartbeat() {
		if (heartbeat != null) {
			heartbeat.cancel(false);
			heartbeat = null;
		}
	}

	/** Returns promptly: a pending reconnect is cancelled, not waited for. */
	@Override
	public void close() {
		if (exec.isShutdown()) {
			return;
		}
		closing = true;
		run(() -> {
			cancel(pendingReconnect);
			pendingReconnect = null;
			dropConnection(1000, "shutting down");
			setState(State.STOPPED, "");
		});
		exec.shutdown(); // drops delayed and periodic tasks (see the constructor); the task above runs first
		try {
			exec.awaitTermination(3, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
