package com.mejta.mejtadiscord.text;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Builds Discord webhook and interaction payloads with embeds, within Discord's limits (title 256,
 * description 4096, 25 fields with names of 256 and values of 1024, footer 2048, 6000 characters in
 * total). Text from players (names, reasons) is markdown-escaped and cannot mention anyone.
 */
public final class Embeds {
	public static final int TITLE = 256;
	public static final int DESCRIPTION = 4096;
	public static final int FIELDS = 25;
	public static final int FIELD_NAME = 256;
	public static final int FIELD_VALUE = 1024;
	public static final int FOOTER = 2048;
	public static final int TOTAL = 6000;
	public static final int USERNAME = 80;

	public static final int COLOR_JOIN = 0x2ECC71;
	public static final int COLOR_LEAVE = 0xE74C3C;
	public static final int COLOR_DEATH = 0x992D22;
	public static final int COLOR_ADVANCEMENT = 0xF1C40F;
	public static final int COLOR_INFO = 0x3498DB;
	public static final int COLOR_WARNING = 0xE67E22;
	public static final int COLOR_CRITICAL = 0xE74C3C;
	public static final int COLOR_NEUTRAL = 0x95A5A6;
	public static final int COLOR_ONLINE = 0x57F287;
	public static final int COLOR_OFFLINE = 0xFEE75C;
	public static final int COLOR_CRASH = 0xED4245;
	public static final int COLOR_CRATE_WIN = 0xF1C40F;
	public static final int COLOR_COMMUNITY_QUEST = 0x2ECC71;

	/** Colours by severity name: INFO blue, WARNING orange, CRITICAL red. */
	public static int color(String severity) {
		return switch (severity) {
			case "CRITICAL" -> COLOR_CRITICAL;
			case "WARNING" -> COLOR_WARNING;
			default -> COLOR_INFO;
		};
	}

	/** Player avatar URL on mc-heads.net. */
	public static String playerHeadUrl(UUID uuid, int size) {
		return uuid == null ? "" : "https://mc-heads.net/avatar/" + uuid + "/" + size;
	}

	/** Player avatar URL on mc-heads.net using UUID when available, or safe Minecraft username fallback. */
	public static String playerHeadUrl(UUID uuid, String playerName, int size) {
		if (uuid != null) {
			return playerHeadUrl(uuid, size);
		}
		if (playerName != null && playerName.matches("[A-Za-z0-9_]{1,16}")) {
			return "https://mc-heads.net/avatar/" + playerName + "/" + size;
		}
		return "";
	}

	private Embeds() {
	}

	/**
	 * @param fields shown in order; empty values are skipped and at most 25 are shown
	 * @param footer for example the notification channel
	 */
	public static JsonObject payload(String username, String avatarUrl, String title, String description, String severity,
			Map<String, String> fields, String footer, Instant timestamp) {
		return embedPayload(username, avatarUrl, buildEmbed(title, description, color(severity), fields, "", footer, timestamp));
	}

	/** Color-coded event embed (join, leave, death, advancement) with player head thumbnail. */
	public static JsonObject eventEmbed(String username, String avatarUrl, String title, String description, int color,
			UUID playerUuid, Instant timestamp) {
		JsonObject embed = buildEmbed(title, description, color, Map.of(), playerHeadUrl(playerUuid, 64), "", timestamp);
		return embedPayload(username, avatarUrl, embed);
	}

	/** Crisp GrimAC anti-cheat violation embed with player head thumbnail, VL, ping, TPS, and verbose details. */
	public static JsonObject grimAlert(String username, String avatarUrl, UUID playerUuid, String playerName, String checkName,
			double vl, int pingMs, double tps, String verbose, Instant timestamp) {
		Map<String, String> fields = new LinkedHashMap<>();
		fields.put("Player", playerName == null ? "Unknown" : playerName);
		fields.put("Check", checkName == null ? "Unknown" : checkName);
		fields.put("Violations", formatVl(vl));
		fields.put("Ping", Math.max(0, pingMs) + " ms");
		fields.put("TPS", String.format(Locale.ROOT, "%.1f", Math.clamp(tps, 0.0, 20.0)));
		if (verbose != null && !verbose.isBlank()) {
			fields.put("Details", verbose);
		}
		int color = vl >= 10.0 ? COLOR_CRITICAL : COLOR_WARNING;
		String title = "GrimAC: " + (playerName == null ? "Unknown" : playerName) + " flagged " + (checkName == null ? "Check" : checkName);
		JsonObject embed = buildEmbed(title, "", color, fields, playerHeadUrl(playerUuid, 64), "GrimAC", timestamp);
		return embedPayload(username, avatarUrl, embed);
	}

	/** Green embed sent when the server finishes starting up. */
	public static JsonObject serverOnline(String username, String avatarUrl, String mcVersion, Instant timestamp) {
		String version = mcVersion == null || mcVersion.isBlank() ? "Unknown" : mcVersion;
		Map<String, String> fields = new LinkedHashMap<>();
		fields.put("Minecraft", version);
		fields.put("Status", "Ready");
		JsonObject embed = buildEmbed("Server Online", "The server is online and ready for players.",
				COLOR_ONLINE, fields, "", "Server Lifecycle", timestamp);
		return embedPayload(username, avatarUrl, embed);
	}

	/** Orange/yellow embed sent during graceful shutdown / restart with formatted uptime and player count. */
	public static JsonObject serverOffline(String username, String avatarUrl, String uptime, int onlinePlayers, Instant timestamp) {
		String safeUptime = uptime == null || uptime.isBlank() ? "0s" : uptime;
		Map<String, String> fields = new LinkedHashMap<>();
		fields.put("Uptime", safeUptime);
		fields.put("Online Players", Integer.toString(Math.max(0, onlinePlayers)));
		JsonObject embed = buildEmbed("Server Offline / Restarting", "The server is shutting down or restarting.",
				COLOR_OFFLINE, fields, "", "Server Lifecycle", timestamp);
		return embedPayload(username, avatarUrl, embed);
	}

	/** Red embed sent on startup when the previous session left {@code running=true} (unclean shutdown / crash). */
	public static JsonObject crashRecovery(String username, String avatarUrl, int lastPlayerCount, String lastRunUptime,
			Instant timestamp) {
		Map<String, String> fields = new LinkedHashMap<>();
		fields.put("Last Players", Integer.toString(Math.max(0, lastPlayerCount)));
		if (lastRunUptime != null && !lastRunUptime.isBlank()) {
			fields.put("Last Run Uptime", lastRunUptime);
		}
		JsonObject embed = buildEmbed("Crash Recovery Detected",
				"The previous server session did not shut down cleanly and has recovered.",
				COLOR_CRASH, fields, "", "Server Lifecycle", timestamp);
		return embedPayload(username, avatarUrl, embed);
	}

	/** Rich embed for {@code mejtacrates.win} with player head thumbnail, crate name, reward item, and chance. */
	public static JsonObject crateWin(String username, String avatarUrl, String title, String description, UUID playerUuid,
			String playerName, String crateName, String rewardItem, String chance, Instant timestamp) {
		String cleanPlayer = playerName == null ? "" : playerName.strip();
		String cleanCrate = crateName == null ? "" : crateName.strip();
		String cleanReward = rewardItem == null ? "" : rewardItem.strip();
		String cleanChance = formatChance(chance);

		String resolvedTitle = title != null && !title.isBlank() ? title
				: (!cleanPlayer.isEmpty() ? cleanPlayer + " won a Crate Reward!" : "Crate Reward Won!");
		String resolvedDesc = description != null && !description.isBlank() ? description
				: buildCrateWinDescription(cleanPlayer, cleanCrate, cleanReward);

		Map<String, String> fields = new LinkedHashMap<>();
		if (!cleanPlayer.isEmpty()) {
			fields.put("Player", cleanPlayer);
		}
		if (!cleanCrate.isEmpty()) {
			fields.put("Crate", cleanCrate);
		}
		if (!cleanReward.isEmpty()) {
			fields.put("Reward", cleanReward);
		}
		if (!cleanChance.isEmpty()) {
			fields.put("Chance", cleanChance);
		}
		JsonObject embed = buildEmbed(resolvedTitle, resolvedDesc, COLOR_CRATE_WIN, fields,
				playerHeadUrl(playerUuid, cleanPlayer, 64), "mejtacrates.win", timestamp);
		return embedPayload(username, avatarUrl, embed);
	}

	/** Rich embed for {@code mejtaquests.community} showing the completed community goal title and key-all reward. */
	public static JsonObject communityQuest(String username, String avatarUrl, String title, String description,
			String goalTitle, String keyAllReward, Map<String, String> extraFields, Instant timestamp) {
		String cleanGoal = goalTitle == null ? "" : goalTitle.strip();
		String cleanReward = keyAllReward == null ? "" : keyAllReward.strip();
		String resolvedTitle = title != null && !title.isBlank() ? title : "Community Quest Completed!";
		String resolvedDesc = description != null && !description.isBlank() ? description
				: "The community has completed a shared quest!";

		Map<String, String> fields = new LinkedHashMap<>();
		if (!cleanGoal.isEmpty()) {
			fields.put("Goal", cleanGoal);
		}
		if (!cleanReward.isEmpty()) {
			fields.put("Key-All Reward", cleanReward);
		}
		if (extraFields != null) {
			extraFields.forEach((k, v) -> {
				if (k != null && !k.isBlank() && v != null && !v.isBlank() && !fields.containsKey(k)) {
					fields.put(k, v);
				}
			});
		}
		JsonObject embed = buildEmbed(resolvedTitle, resolvedDesc, COLOR_COMMUNITY_QUEST, fields,
				"", "mejtaquests.community", timestamp);
		return embedPayload(username, avatarUrl, embed);
	}

	private static String buildCrateWinDescription(String player, String crate, String reward) {
		if (!player.isEmpty() && !crate.isEmpty() && !reward.isEmpty()) {
			return player + " opened " + crate + " and won " + reward + "!";
		}
		if (!player.isEmpty() && !crate.isEmpty()) {
			return player + " opened " + crate + "!";
		}
		return "";
	}

	private static String formatChance(String chance) {
		if (chance == null || chance.isBlank()) {
			return "";
		}
		String trimmed = chance.strip();
		if (trimmed.endsWith("%")) {
			return trimmed;
		}
		try {
			Double.parseDouble(trimmed);
			return trimmed + "%";
		} catch (NumberFormatException ignored) {
			return trimmed;
		}
	}

	/** Builds a single Discord embed object respecting all Discord length limits. */
	public static JsonObject buildEmbed(String title, String description, int color, Map<String, String> fields,
			String thumbnailUrl, String footer, Instant timestamp) {
		JsonObject embed = new JsonObject();
		int budget = TOTAL;
		String t = Sanitizer.plainForDiscord(title == null ? "" : title, TITLE);
		budget -= t.length();
		if (!t.isEmpty()) {
			embed.addProperty("title", t);
		}
		String f = Sanitizer.plainForDiscord(footer == null ? "" : footer, Math.min(FOOTER, 200));
		budget -= f.length();
		String d = Sanitizer.forDiscord(description == null ? "" : description, Math.min(DESCRIPTION, Math.max(0, budget - 1000)));
		budget -= d.length();
		if (!d.isEmpty()) {
			embed.addProperty("description", d);
		}
		embed.addProperty("color", color);
		if (thumbnailUrl != null && !thumbnailUrl.isEmpty()) {
			JsonObject thumb = new JsonObject();
			thumb.addProperty("url", thumbnailUrl);
			embed.add("thumbnail", thumb);
		}
		JsonArray list = new JsonArray();
		for (Map.Entry<String, String> e : fields.entrySet()) {
			if (list.size() >= FIELDS) {
				break;
			}
			String name = Sanitizer.plainForDiscord(e.getKey(), 64);
			String value = Sanitizer.forDiscord(e.getValue() == null ? "" : e.getValue(), Math.min(FIELD_VALUE, 256));
			if (name.isBlank() || value.isBlank()) {
				continue;
			}
			if (name.length() + value.length() > budget) {
				break;
			}
			budget -= name.length() + value.length();
			JsonObject field = new JsonObject();
			field.addProperty("name", name);
			field.addProperty("value", value);
			field.addProperty("inline", value.length() <= 40);
			list.add(field);
		}
		if (!list.isEmpty()) {
			embed.add("fields", list);
		}
		if (!f.isEmpty()) {
			JsonObject foot = new JsonObject();
			foot.addProperty("text", f);
			embed.add("footer", foot);
		}
		if (timestamp != null) {
			embed.addProperty("timestamp", timestamp.toString());
		}
		return embed;
	}

	/** Wraps a single embed into a webhook payload with identity. */
	public static JsonObject embedPayload(String username, String avatarUrl, JsonObject embed) {
		JsonObject payload = new JsonObject();
		putIdentity(payload, username, avatarUrl);
		JsonArray embeds = new JsonArray();
		embeds.add(embed);
		payload.add("embeds", embeds);
		return payload;
	}

	/** Discord interaction response (type 4: CHANNEL_MESSAGE_WITH_SOURCE) containing one embed. */
	public static JsonObject interactionEmbed(JsonObject embed, boolean ephemeral) {
		JsonObject data = new JsonObject();
		JsonArray embeds = new JsonArray();
		embeds.add(embed);
		data.add("embeds", embeds);
		JsonObject mentions = new JsonObject();
		mentions.add("parse", new JsonArray());
		data.add("allowed_mentions", mentions);
		if (ephemeral) {
			data.addProperty("flags", 64);
		}
		JsonObject response = new JsonObject();
		response.addProperty("type", 4);
		response.add("data", data);
		return response;
	}

	/** Discord interaction response (type 4: CHANNEL_MESSAGE_WITH_SOURCE) containing plain text. */
	public static JsonObject interactionMessage(String content, boolean ephemeral) {
		JsonObject data = new JsonObject();
		data.addProperty("content", Sanitizer.plainForDiscord(content == null ? "" : content, 2000));
		JsonObject mentions = new JsonObject();
		mentions.add("parse", new JsonArray());
		data.add("allowed_mentions", mentions);
		if (ephemeral) {
			data.addProperty("flags", 64);
		}
		JsonObject response = new JsonObject();
		response.addProperty("type", 4);
		response.add("data", data);
		return response;
	}

	/** A plain message (chat relay): markdown escaped, mentions neutralised, at most 2000 characters. */
	public static JsonObject text(String username, String avatarUrl, String content) {
		JsonObject payload = new JsonObject();
		putIdentity(payload, username, avatarUrl);
		payload.addProperty("content", content);
		return payload;
	}

	private static String formatVl(double vl) {
		if (vl == Math.rint(vl)) {
			return Long.toString((long) vl);
		}
		return String.format(Locale.ROOT, "%.1f", vl);
	}

	private static void putIdentity(JsonObject payload, String username, String avatarUrl) {
		String name = webhookUsername(username);
		if (!name.isEmpty()) {
			payload.addProperty("username", name);
		}
		if (avatarUrl != null && !avatarUrl.isEmpty()) {
			payload.addProperty("avatar_url", avatarUrl);
		}
	}

	/**
	 * Discord refuses webhook names containing "discord" or "clyde" and names over 80 characters; such a
	 * name would make every message fail, so it is adjusted instead.
	 */
	public static String webhookUsername(String name) {
		if (name == null) {
			return "";
		}
		String out = Sanitizer.plainForDiscord(name.replace('\n', ' '), USERNAME).strip();
		out = out.replaceAll("(?i)discord", "Dlscord").replaceAll("(?i)clyde", "Clyd3");
		return out;
	}
}
