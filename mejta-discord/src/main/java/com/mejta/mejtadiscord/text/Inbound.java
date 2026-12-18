package com.mejta.mejtadiscord.text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A Discord message to show in Minecraft, read from a gateway {@code MESSAGE_CREATE}. Only plain
 * messages from people in the configured channel are relayed: bots, webhooks (including our own chat
 * relay, which would echo every message) and system messages are ignored.
 *
 * @param userId      the author's Discord ID, for rate limiting
 * @param name        server nickname, else global display name, else username
 * @param content     Discord markup turned into readable text: mentions become {@code @name}, custom emoji
 *                    {@code :name:}; stickers are noted
 * @param reply       the replied-to message summary, or {@code null} if not a reply
 * @param attachments attached files with clickable URLs
 */
public record Inbound(String userId, String name, String content, Reply reply, List<Attachment> attachments) {
	/** Summary of the Discord message being replied to. */
	public record Reply(String authorName, String snippet) {
	}

	/** A file attached to a Discord message. */
	public record Attachment(String filename, String url, String contentType, long size) {
	}

	private static final Pattern USER_MENTION = Pattern.compile("<@!?(\\d{5,25})>");
	private static final Pattern ROLE_MENTION = Pattern.compile("<@&\\d{5,25}>");
	private static final Pattern CHANNEL_MENTION = Pattern.compile("<#\\d{5,25}>");
	private static final Pattern EMOJI = Pattern.compile("<a?:(\\w{1,32}):\\d{5,25}>");
	private static final Pattern TIMESTAMP = Pattern.compile("<t:(-?\\d{1,13})(?::[tTdDfFR])?>");
	private static final int REPLY_SNIPPET_MAX = 100;

	public Inbound {
		attachments = attachments == null ? List.of() : List.copyOf(attachments);
	}

	/** Convenience constructor for plain messages without reply or attachments. */
	public Inbound(String userId, String name, String content) {
		this(userId, name, content, null, List.of());
	}

	/** Message types: 0 default, 19 reply. Everything else (joins, pins, boosts) is a system message. */
	private static boolean isUserMessageType(int type) {
		return type == 0 || type == 19;
	}

	public static Optional<Inbound> from(JsonObject d, String channelId, String botUserId) {
		if (channelId.isEmpty() || !channelId.equals(string(d, "channel_id"))) {
			return Optional.empty();
		}
		if (d.has("webhook_id") && !d.get("webhook_id").isJsonNull()) {
			return Optional.empty();
		}
		if (d.has("type") && !isUserMessageType(d.get("type").getAsInt())) {
			return Optional.empty();
		}
		JsonObject author = object(d, "author");
		if (author == null) {
			return Optional.empty();
		}
		String userId = string(author, "id");
		if (userId.isEmpty() || userId.equals(botUserId) || bool(author, "bot") || bool(author, "system")) {
			return Optional.empty();
		}
		String name = displayName(object(d, "member"), author);
		String content = readable(string(d, "content"), mentionNames(d)).strip();
		List<Attachment> attachments = parseAttachments(d);
		if (d.has("sticker_items") && d.get("sticker_items").isJsonArray() && !d.getAsJsonArray("sticker_items").isEmpty()) {
			content = (content + " [sticker]").strip();
		}
		if (content.isBlank() && attachments.isEmpty()) {
			return Optional.empty();
		}
		Reply reply = parseReply(object(d, "referenced_message"));
		return Optional.of(new Inbound(userId, name, content, reply, attachments));
	}

	/**
	 * Returns {@code true} if {@code d} is a non-bot user {@code MESSAGE_CREATE} in the configured chat channel
	 * that arrived with empty {@code content}, no {@code attachments}, no {@code embeds}, and no stickers —
	 * the classic symptom of Discord's Privileged {@code Message Content Intent} being disabled.
	 */
	public static boolean looksLikeMissingMessageContentIntent(JsonObject d, String channelId, String botUserId) {
		if (d == null || channelId == null || channelId.isEmpty() || !channelId.equals(string(d, "channel_id"))) {
			return false;
		}
		if (d.has("webhook_id") && !d.get("webhook_id").isJsonNull()) {
			return false;
		}
		if (d.has("type") && !isUserMessageType(d.get("type").getAsInt())) {
			return false;
		}
		JsonObject author = object(d, "author");
		if (author == null) {
			return false;
		}
		String userId = string(author, "id");
		if (userId.isEmpty() || userId.equals(botUserId) || bool(author, "bot") || bool(author, "system")) {
			return false;
		}
		if (!string(d, "content").isBlank()) {
			return false;
		}
		return !hasNonEmptyArray(d, "attachments")
				&& !hasNonEmptyArray(d, "embeds")
				&& !hasNonEmptyArray(d, "sticker_items");
	}

	private static boolean hasNonEmptyArray(JsonObject obj, String key) {
		return obj.has(key) && obj.get(key).isJsonArray() && !obj.getAsJsonArray(key).isEmpty();
	}

	private static String displayName(JsonObject member, JsonObject author) {
		String name = string(member, "nick");
		if (name.isEmpty()) {
			name = string(author, "global_name");
		}
		if (name.isEmpty()) {
			name = string(author, "username");
		}
		return name;
	}

	private static Reply parseReply(JsonObject ref) {
		if (ref == null) {
			return null;
		}
		JsonObject refAuthor = object(ref, "author");
		String authorName = displayName(object(ref, "member"), refAuthor);
		if (authorName.isEmpty()) {
			authorName = "someone";
		}
		String snippet = readable(string(ref, "content"), mentionNames(ref)).strip();
		if (snippet.isEmpty()) {
			if (ref.has("attachments") && ref.get("attachments").isJsonArray() && !ref.getAsJsonArray("attachments").isEmpty()) {
				snippet = "[attachment]";
			} else if (ref.has("embeds") && ref.get("embeds").isJsonArray() && !ref.getAsJsonArray("embeds").isEmpty()) {
				snippet = "[embed]";
			}
		}
		snippet = Sanitizer.limit(snippet, REPLY_SNIPPET_MAX);
		return new Reply(authorName, snippet);
	}

	private static List<Attachment> parseAttachments(JsonObject d) {
		List<Attachment> list = new ArrayList<>();
		if (d.has("attachments") && d.get("attachments").isJsonArray()) {
			for (JsonElement el : d.getAsJsonArray("attachments")) {
				if (!el.isJsonObject()) {
					continue;
				}
				JsonObject a = el.getAsJsonObject();
				String filename = string(a, "filename");
				if (filename.isEmpty()) {
					filename = "attachment";
				}
				String url = string(a, "url");
				String contentType = string(a, "content_type");
				long size = longVal(a, "size");
				list.add(new Attachment(filename, url, contentType, size));
			}
		}
		return list;
	}

	private static Map<String, String> mentionNames(JsonObject d) {
		Map<String, String> names = new HashMap<>();
		if (d.has("mentions") && d.get("mentions").isJsonArray()) {
			for (JsonElement e : d.getAsJsonArray("mentions")) {
				if (e.isJsonObject()) {
					JsonObject user = e.getAsJsonObject();
					String name = displayName(object(user, "member"), user);
					names.put(string(user, "id"), name);
				}
			}
		}
		return names;
	}

	static String readable(String content, Map<String, String> names) {
		String out = USER_MENTION.matcher(content).replaceAll(m -> Matcher.quoteReplacement("@" + names.getOrDefault(m.group(1), "user")));
		out = ROLE_MENTION.matcher(out).replaceAll("@role");
		out = CHANNEL_MENTION.matcher(out).replaceAll("#channel");
		out = EMOJI.matcher(out).replaceAll(":$1:");
		out = TIMESTAMP.matcher(out).replaceAll(m -> {
			try {
				return Matcher.quoteReplacement(java.time.Instant.ofEpochSecond(Long.parseLong(m.group(1))).toString());
			} catch (RuntimeException e) {
				return "(time)";
			}
		});
		return out;
	}

	private static JsonObject object(JsonObject o, String key) {
		return o != null && o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : null;
	}

	private static String string(JsonObject o, String key) {
		return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
	}

	private static long longVal(JsonObject o, String key) {
		if (o != null && o.has(key) && o.get(key).isJsonPrimitive()) {
			try {
				return o.get(key).getAsLong();
			} catch (NumberFormatException ignored) {
				return 0L;
			}
		}
		return 0L;
	}

	private static boolean bool(JsonObject o, String key) {
		return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsBoolean();
	}
}
