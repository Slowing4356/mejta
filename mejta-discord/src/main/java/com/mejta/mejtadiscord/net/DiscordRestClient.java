package com.mejta.mejtadiscord.net;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import com.mejta.mejtadiscord.text.Redactor;
import com.mejta.mejtadiscord.text.Sanitizer;

/**
 * Lightweight Discord REST API v10 client on Java's built-in {@link HttpClient}. Used for member
 * lookups (role/booster sync), slash command registration, and interaction responses. Every error
 * passes through {@link Redactor} so the bot token and interaction tokens are never logged.
 */
public final class DiscordRestClient {
	public static final String DEFAULT_BASE_URL = "https://discord.com/api/v10";
	private static final String USER_AGENT = "DiscordBot (https://github.com/Slowing4356/mejta, 2.0.0) MejtaDiscord";
	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	/**
	 * A Discord guild member's identity, role IDs, and Server Booster state ({@code premium_since != null}).
	 */
	public record GuildMember(String userId, String username, Set<String> roleIds, boolean boosting) {
		public GuildMember {
			roleIds = roleIds == null ? Set.of() : Set.copyOf(roleIds);
		}

		/** Parses a Discord Guild Member JSON object (from REST GET or {@code GUILD_MEMBER_UPDATE}). */
		public static Optional<GuildMember> fromJson(JsonObject obj, String fallbackUserId) {
			if (obj == null) {
				return Optional.empty();
			}
			JsonObject user = obj.has("user") && obj.get("user").isJsonObject() ? obj.getAsJsonObject("user") : null;
			String id = string(user, "id");
			if (id.isEmpty()) {
				id = fallbackUserId == null ? "" : fallbackUserId;
			}
			if (id.isEmpty()) {
				return Optional.empty();
			}
			String name = string(obj, "nick");
			if (name.isEmpty()) {
				name = string(user, "global_name");
			}
			if (name.isEmpty()) {
				name = string(user, "username");
			}
			Set<String> roles = new LinkedHashSet<>();
			if (obj.has("roles") && obj.get("roles").isJsonArray()) {
				for (JsonElement el : obj.getAsJsonArray("roles")) {
					if (el.isJsonPrimitive()) {
						String roleId = el.getAsString();
						if (!roleId.isEmpty()) {
							roles.add(roleId);
						}
					}
				}
			}
			boolean boosting = obj.has("premium_since") && !obj.get("premium_since").isJsonNull()
					&& obj.get("premium_since").isJsonPrimitive() && !obj.get("premium_since").getAsString().isBlank();
			return Optional.of(new GuildMember(id, name, roles, boosting));
		}
	}

	private final HttpClient http;
	private final Redactor redactor;
	private final Logger log;
	private final Supplier<String> tokenSupplier;
	private final String baseUrl;

	public DiscordRestClient(HttpClient http, Redactor redactor, Logger log, Supplier<String> tokenSupplier) {
		this(http, redactor, log, tokenSupplier, DEFAULT_BASE_URL);
	}

	public DiscordRestClient(HttpClient http, Redactor redactor, Logger log, Supplier<String> tokenSupplier, String baseUrl) {
		this.http = http;
		this.redactor = redactor;
		this.log = log;
		this.tokenSupplier = tokenSupplier;
		this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
	}

	/** Outcome of looking up a guild member, distinguishing HTTP 404 (left guild) from transient errors. */
	public record MemberFetch(FetchStatus status, GuildMember member) {
		public enum FetchStatus {
			FOUND,
			NOT_FOUND,
			ERROR
		}
	}

	/**
	 * Fetches a guild member ({@code GET /guilds/{guildId}/members/{userId}}).
	 *
	 * @return empty if not configured, the user is not in the guild (404), or the request fails
	 */
	public Optional<GuildMember> fetchMember(String guildId, String userId) {
		MemberFetch result = fetchMemberStatus(guildId, userId);
		return result.status() == MemberFetch.FetchStatus.FOUND ? Optional.ofNullable(result.member()) : Optional.empty();
	}

	/** Like {@link #fetchMember}, but distinguishes 404 (not in guild) from network/API errors. */
	public MemberFetch fetchMemberStatus(String guildId, String userId) {
		String token = token();
		if (token.isEmpty() || isBlank(guildId) || isBlank(userId)) {
			return new MemberFetch(MemberFetch.FetchStatus.ERROR, null);
		}
		URI uri = URI.create(baseUrl + "/guilds/" + guildId + "/members/" + userId);
		HttpRequest request = HttpRequest.newBuilder(uri)
				.timeout(TIMEOUT)
				.header("Authorization", "Bot " + token)
				.header("User-Agent", USER_AGENT)
				.header("Accept", "application/json")
				.GET()
				.build();
		HttpResponse<String> response = sendWithRateLimit(request, "fetchMember");
		if (response == null) {
			return new MemberFetch(MemberFetch.FetchStatus.ERROR, null);
		}
		int code = response.statusCode();
		if (code == 404) {
			return new MemberFetch(MemberFetch.FetchStatus.NOT_FOUND, null);
		}
		if (code < 200 || code >= 300) {
			log.warn("[MejtaDiscord] Discord REST fetchMember returned {}: {}", code,
					redactor.scrub(WebhookClient.Sanitized.shorten(response.body())));
			return new MemberFetch(MemberFetch.FetchStatus.ERROR, null);
		}
		try {
			JsonElement parsed = JsonParser.parseString(response.body());
			if (!parsed.isJsonObject()) {
				return new MemberFetch(MemberFetch.FetchStatus.ERROR, null);
			}
			Optional<GuildMember> member = GuildMember.fromJson(parsed.getAsJsonObject(), userId);
			return member.map(m -> new MemberFetch(MemberFetch.FetchStatus.FOUND, m))
					.orElseGet(() -> new MemberFetch(MemberFetch.FetchStatus.ERROR, null));
		} catch (RuntimeException e) {
			log.warn("[MejtaDiscord] Failed to parse guild member response: {}", redactor.describe(e));
			return new MemberFetch(MemberFetch.FetchStatus.ERROR, null);
		}
	}

	/**
	 * Registers guild slash commands ({@code PUT /applications/{appId}/guilds/{guildId}/commands}), or
	 * global commands if {@code guildId} is blank.
	 */
	public boolean registerGuildCommands(String appId, String guildId, JsonArray commands) {
		String token = token();
		if (token.isEmpty() || isBlank(appId) || commands == null) {
			return false;
		}
		String path = isBlank(guildId)
				? "/applications/" + appId + "/commands"
				: "/applications/" + appId + "/guilds/" + guildId + "/commands";
		URI uri = URI.create(baseUrl + path);
		HttpRequest request = HttpRequest.newBuilder(uri)
				.timeout(TIMEOUT)
				.header("Authorization", "Bot " + token)
				.header("Content-Type", "application/json")
				.header("User-Agent", USER_AGENT)
				.PUT(HttpRequest.BodyPublishers.ofString(commands.toString(), StandardCharsets.UTF_8))
				.build();
		HttpResponse<String> response = sendWithRateLimit(request, "registerGuildCommands");
		if (response == null) {
			return false;
		}
		int code = response.statusCode();
		if (code >= 200 && code < 300) {
			return true;
		}
		log.warn("[MejtaDiscord] Failed to register slash commands (HTTP {}): {}", code,
				redactor.scrub(WebhookClient.Sanitized.shorten(response.body())));
		return false;
	}

	/**
	 * Replies to a Discord interaction ({@code POST /interactions/{id}/{token}/callback}).
	 */
	public boolean respondInteraction(String interactionId, String interactionToken, JsonObject responsePayload) {
		if (isBlank(interactionId) || isBlank(interactionToken) || responsePayload == null) {
			return false;
		}
		URI uri = URI.create(baseUrl + "/interactions/" + interactionId + "/" + interactionToken + "/callback");
		HttpRequest request = HttpRequest.newBuilder(uri)
				.timeout(TIMEOUT)
				.header("Content-Type", "application/json")
				.header("User-Agent", USER_AGENT)
				.POST(HttpRequest.BodyPublishers.ofString(responsePayload.toString(), StandardCharsets.UTF_8))
				.build();
		HttpResponse<String> response = sendWithRateLimit(request, "respondInteraction");
		if (response == null) {
			return false;
		}
		int code = response.statusCode();
		if (code >= 200 && code < 300) {
			return true;
		}
		log.warn("[MejtaDiscord] Failed to respond to interaction (HTTP {}): {}", code,
				scrubToken(redactor.scrub(WebhookClient.Sanitized.shorten(response.body())), interactionToken));
		return false;
	}

	/**
	 * Sends a plain message to a channel via the bot ({@code POST /channels/{channelId}/messages}),
	 * with all mentions disabled.
	 */
	public boolean sendChannelMessage(String channelId, String content) {
		String token = token();
		if (token.isEmpty() || isBlank(channelId) || isBlank(content)) {
			return false;
		}
		JsonObject body = new JsonObject();
		body.addProperty("content", Sanitizer.plainForDiscord(content, 2000));
		JsonObject mentions = new JsonObject();
		mentions.add("parse", new JsonArray());
		body.add("allowed_mentions", mentions);
		URI uri = URI.create(baseUrl + "/channels/" + channelId + "/messages");
		HttpRequest request = HttpRequest.newBuilder(uri)
				.timeout(TIMEOUT)
				.header("Authorization", "Bot " + token)
				.header("Content-Type", "application/json")
				.header("User-Agent", USER_AGENT)
				.POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
				.build();
		HttpResponse<String> response = sendWithRateLimit(request, "sendChannelMessage");
		if (response == null) {
			return false;
		}
		int code = response.statusCode();
		if (code >= 200 && code < 300) {
			return true;
		}
		log.warn("[MejtaDiscord] Failed to send channel message (HTTP {}): {}", code,
				redactor.scrub(WebhookClient.Sanitized.shorten(response.body())));
		return false;
	}

	private HttpResponse<String> sendWithRateLimit(HttpRequest request, String operation) {
		for (int attempt = 0; attempt < 2; attempt++) {
			try {
				HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (response.statusCode() == 429 && attempt == 0) {
					double retrySec = Math.min(5.0, WebhookClient.retryAfterSeconds(response));
					long waitMs = (long) Math.ceil(retrySec * 1000.0);
					if (waitMs > 0) {
						Thread.sleep(waitMs);
					}
					continue;
				}
				return response;
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return null;
			} catch (IOException | RuntimeException e) {
				log.warn("[MejtaDiscord] Discord REST {} failed: {}", operation, redactor.describe(e));
				return null;
			}
		}
		return null;
	}

	private String token() {
		String t = tokenSupplier == null ? "" : tokenSupplier.get();
		return t == null ? "" : t.strip();
	}

	private static boolean isBlank(String s) {
		return s == null || s.isBlank();
	}

	private static String scrubToken(String text, String token) {
		return token == null || token.isEmpty() ? text : text.replace(token, "<token>");
	}

	private static String string(JsonObject o, String key) {
		return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
	}
}
