package com.mejta.mejtadiscord;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.notify.Notification;
import com.mejta.mejtacore.api.notify.NotificationProvider;
import com.mejta.mejtacore.api.notify.Severity;
import com.mejta.mejtadiscord.net.Bridge;
import com.mejta.mejtadiscord.text.Embeds;

/**
 * Sends MejtaCore notifications (MejtaAC's alerts and kicks, crate wins, community quests, and
 * whatever else {@code notify.routing} selects) to Discord webhooks as embeds. Delivery only queues:
 * MejtaCore's notification thread never waits for Discord. MejtaDiscord's own channels are never
 * sent, so a failing webhook cannot report itself in a loop.
 */
final class DiscordNotifications implements NotificationProvider {
	static final String CHANNEL_CRATE_WIN = "mejtacrates.win";
	static final String CHANNEL_COMMUNITY_QUEST = "mejtaquests.community";

	private static final Set<String> QUEST_GOAL_KEYS = Set.of(
			"goal", "quest", "goal_title", "goaltitle", "community_goal", "title");
	private static final Set<String> QUEST_REWARD_KEYS = Set.of(
			"key_all", "keyall", "key_all_reward", "keyallreward", "reward", "crate_key");

	private final Set<String> warnedTargets = ConcurrentHashMap.newKeySet();

	@Override
	public String id() {
		return MejtaDiscord.ID;
	}

	@Override
	public boolean accepts(Notification notification) {
		return accepts(notification, MejtaDiscord.snapshot());
	}

	static boolean accepts(Notification notification, MejtaDiscord.Snapshot s) {
		if (notification == null || s == null || !s.enabled()) {
			return false;
		}
		String channel = notification.channel();
		if (channel.startsWith(MejtaDiscord.ID + ".")) {
			return false;
		}
		if (notification.severity().ordinal() < s.minSeverity().ordinal()) {
			return false;
		}
		if (CHANNEL_CRATE_WIN.equals(channel) && !s.eventsCrateWins()) {
			return false;
		}
		if (CHANNEL_COMMUNITY_QUEST.equals(channel) && !s.eventsCommunityQuests()) {
			return false;
		}
		return s.routing().route(channel).isPresent();
	}

	@Override
	public void deliver(Notification notification) {
		MejtaDiscord.Snapshot s = MejtaDiscord.snapshot();
		Bridge bridge = MejtaDiscord.bridge();
		if (s == null || bridge == null || !accepts(notification, s)) {
			return;
		}
		Optional<String> target = s.routing().route(notification.channel());
		if (target.isEmpty()) {
			return;
		}
		JsonObject payload = renderPayload(notification, s);
		boolean specialEvent = CHANNEL_CRATE_WIN.equals(notification.channel())
				|| CHANNEL_COMMUNITY_QUEST.equals(notification.channel());
		boolean important = specialEvent || notification.severity() != Severity.INFO;
		if (!bridge.send(target.get(), payload, important) && !bridge.hasWebhook(target.get()) && warnedTargets.add(target.get())) {
			String key = Bridge.CHAT.equals(target.get()) ? "chat.webhook.url" : "webhook." + target.get() + ".url";
			MejtaDiscord.log().warn("notify.routing sends '{}' to webhook '{}', but {} is not set; such notifications are not sent",
					notification.channel(), target.get(), key);
		}
	}

	static JsonObject renderPayload(Notification notification, MejtaDiscord.Snapshot s) {
		Map<String, String> fields = notification.fields();
		if (CHANNEL_CRATE_WIN.equals(notification.channel())) {
			String playerName = field(fields, "player", "winner", "username");
			UUID uuid = parseUuid(field(fields, "uuid", "player_uuid", "playerUuid"));
			String crateName = field(fields, "crate", "crate_name", "crateName");
			String rewardItem = field(fields, "reward", "item", "prize", "reward_item", "rewardItem");
			String chance = field(fields, "chance", "probability", "percent", "odds");
			return Embeds.crateWin(s.notifyUsername(), s.notifyAvatar(), notification.title(), notification.message(),
					uuid, playerName, crateName, rewardItem, chance, notification.timestamp());
		}
		if (CHANNEL_COMMUNITY_QUEST.equals(notification.channel())) {
			String goalTitle = firstNonBlank(
					field(fields, "goal", "quest", "goal_title", "goalTitle", "community_goal", "title"),
					notification.title());
			String keyAllReward = field(fields, "key_all", "keyall", "key_all_reward", "keyAllReward", "reward", "crate_key");
			Map<String, String> extraFields = new LinkedHashMap<>();
			fields.forEach((k, v) -> {
				String lower = k.toLowerCase(Locale.ROOT);
				if (!QUEST_GOAL_KEYS.contains(lower) && !QUEST_REWARD_KEYS.contains(lower)) {
					extraFields.put(k, v);
				}
			});
			return Embeds.communityQuest(s.notifyUsername(), s.notifyAvatar(), notification.title(), notification.message(),
					goalTitle, keyAllReward, extraFields, notification.timestamp());
		}
		return Embeds.payload(s.notifyUsername(), s.notifyAvatar(), notification.title(), notification.message(),
				notification.severity().name(), fields, notification.channel(), notification.timestamp());
	}

	/** Settings changed: warn again about unset webhooks. */
	void settingsChanged() {
		warnedTargets.clear();
	}

	private static String field(Map<String, String> fields, String... keys) {
		if (fields == null || fields.isEmpty()) {
			return "";
		}
		for (String wanted : keys) {
			for (Map.Entry<String, String> entry : fields.entrySet()) {
				if (entry.getKey().equalsIgnoreCase(wanted) && entry.getValue() != null && !entry.getValue().isBlank()) {
					return entry.getValue();
				}
			}
		}
		return "";
	}

	private static String firstNonBlank(String a, String b) {
		return a != null && !a.isBlank() ? a : (b == null ? "" : b);
	}

	private static UUID parseUuid(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return UUID.fromString(raw.strip());
		} catch (IllegalArgumentException ignored) {
			return null;
		}
	}
}
