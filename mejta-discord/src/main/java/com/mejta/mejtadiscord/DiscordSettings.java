package com.mejta.mejtadiscord;

import java.util.List;
import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtacore.api.notify.Severity;
import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtadiscord.sync.RoleSyncService;
import com.mejta.mejtadiscord.text.ChatFormat;
import com.mejta.mejtadiscord.text.Routing;
import com.mejta.mejtadiscord.text.WebhookUrls;

/**
 * MejtaDiscord's settings, in {@code config/mejta/mejtadiscord.json}. Keys are stable. Webhook URLs and
 * the bot token are secrets: MejtaCore stores them in {@code config/mejta/secrets/mejtadiscord.json}
 * (owner-only), never shows them, and only lets holders of {@code mejtacore.config.secrets} set them.
 */
public final class DiscordSettings {
	/** Notification webhooks by the name used in {@code notify.routing}. Declared first: validators below use it. */
	public static final List<String> WEBHOOK_NAMES = List.of("default", "alerts", "staff", "chat");

	public static final Setting<Boolean> ENABLED = Setting.bool("enabled", true)
			.describedAs("Master switch. With no webhook URL or bot token set, MejtaDiscord sends and receives nothing.");

	// ---------------------------------------------------------------- notifications (anti-cheat alerts)
	public static final Setting<String> WEBHOOK_DEFAULT = webhook("webhook.default.url",
			"Webhook for notifications routed to 'default' (see notify.routing)");
	public static final Setting<String> WEBHOOK_ALERTS = webhook("webhook.alerts.url",
			"Webhook for notifications routed to 'alerts'");
	public static final Setting<String> WEBHOOK_STAFF = webhook("webhook.staff.url",
			"Webhook for notifications routed to 'staff'");
	public static final Setting<String> NOTIFY_ROUTING = Setting.string("notify.routing",
			"mejtaac.*=alerts,mejtaperf.*=alerts,mejtacrates.win=chat,mejtaquests.community=chat,mejtasmp.restart=chat")
			.validatedBy(DiscordSettings::isValidRouting)
			.describedAs("Which notification channels go to which webhook: 'channel=webhook' rules separated by ',' or ';', first match wins. "
					+ "Webhooks: default, alerts, staff, chat, or none. Example: 'mejtaac.enforcement=staff; mejtaac.*=alerts'. "
					+ "Channels with no matching rule are not sent.");
	public static final Setting<Severity> NOTIFY_MIN_SEVERITY = Setting.enumeration("notify.min_severity", Severity.INFO)
			.describedAs("Notifications below this severity are not sent to Discord");
	public static final Setting<String> NOTIFY_USERNAME = Setting.string("notify.username", "Mejta")
			.validatedBy(text -> !text.isBlank() && text.length() <= 80)
			.describedAs("Name shown on notification messages");
	public static final Setting<String> NOTIFY_AVATAR = Setting.string("notify.avatar_url", "")
			.validatedBy(WebhookUrls::isAvatarTemplate)
			.describedAs("Picture shown on notification messages (HTTPS URL); empty uses the webhook's own");

	// ---------------------------------------------------------------- Minecraft chat & events to Discord
	public static final Setting<Boolean> CHAT_TO_DISCORD = Setting.bool("chat.to_discord.enabled", true)
			.describedAs("Send Minecraft chat to Discord through chat.webhook.url");
	public static final Setting<String> CHAT_WEBHOOK = webhook("chat.webhook.url",
			"Webhook that posts Minecraft chat into the chat channel");
	public static final Setting<String> CHAT_USERNAME = Setting.string("chat.to_discord.username", "{player}")
			.validatedBy(text -> !text.isBlank() && text.length() <= 80)
			.describedAs("Name shown on relayed chat messages; {player} is the player's name");
	public static final Setting<String> CHAT_AVATAR = Setting.string("chat.to_discord.avatar_url", "https://mc-heads.net/avatar/{uuid}/128")
			.validatedBy(WebhookUrls::isAvatarTemplate)
			.describedAs("Picture shown on relayed chat messages, with {uuid} and {player} placeholders. Empty: the webhook's own picture.");
	public static final Setting<Boolean> CHAT_JOIN_LEAVE = Setting.bool("chat.to_discord.join_leave", true)
			.describedAs("Post color-coded join and leave embeds with player head thumbnails. Vanished staff are never announced.");
	public static final Setting<Boolean> CHAT_DEATHS = Setting.bool("chat.to_discord.deaths", true)
			.describedAs("Post player death embeds to the chat webhook. Vanished staff are never announced.");
	public static final Setting<Boolean> CHAT_ADVANCEMENTS = Setting.bool("chat.to_discord.advancements", true)
			.describedAs("Post player advancement embeds to the chat webhook. Vanished staff are never announced.");

	// ---------------------------------------------------------------- Discord chat & bot to Minecraft
	public static final Setting<Boolean> CHAT_TO_MINECRAFT = Setting.bool("chat.to_minecraft.enabled", true).experimental()
			.describedAs("Show messages from the Discord chat channel in Minecraft. Needs bot.token and chat.to_minecraft.channel_id, "
					+ "and the bot's Message Content intent enabled in the Discord Developer Portal.");
	public static final Setting<String> BOT_TOKEN = Setting.string("bot.token", "")
			.validatedBy(WebhookUrls::isTokenShapeOrEmpty)
			.secret()
			.describedAs("Discord bot token (Developer Portal > Bot > Reset Token), without 'Bot '.");
	public static final Setting<Boolean> SLASH_COMMANDS_ENABLED = Setting.bool("bot.slash_commands.enabled", true)
			.describedAs("Register and handle /players, /tps, and /link Discord slash commands when bot.token is configured.");
	public static final Setting<String> BOT_APPLICATION_ID = Setting.string("bot.application_id", "")
			.validatedBy(WebhookUrls::isSnowflakeOrEmpty)
			.describedAs("Optional Discord Application ID for slash commands; automatically learned from Gateway READY when empty.");
	public static final Setting<String> CHAT_CHANNEL = Setting.string("chat.to_minecraft.channel_id", "")
			.validatedBy(WebhookUrls::isSnowflakeOrEmpty)
			.describedAs("ID of the Discord channel relayed into Minecraft (Developer Mode > right-click the channel > Copy Channel ID)");
	public static final Setting<String> CHAT_FORMAT = Setting.string("chat.to_minecraft.format", "[Discord] {user}: {message}")
			.validatedBy(ChatFormat::isMessageTemplate)
			.describedAs("How Discord messages look in Minecraft; {user} and {message} are filled in. Must contain {message}.");
	public static final Setting<Integer> CHAT_MAX_LENGTH = Setting.integer("chat.to_minecraft.max_length", 256, 16, 1000)
			.describedAs("Longer Discord messages are cut to this many characters");
	public static final Setting<Integer> CHAT_RATE = Setting.integer("chat.to_minecraft.per_user_per_minute", 10, 1, 120)
			.describedAs("Messages one Discord user can relay per minute; the rest are not shown");
	public static final Setting<Integer> CHAT_GLOBAL_RATE = Setting.integer("chat.to_minecraft.per_minute", 30, 1, 600)
			.describedAs("Messages relayed per minute from all Discord users together; the rest are not shown");
	public static final Setting<String> CHAT_WORD_FILTER = Setting.string("chat.to_minecraft.word_filter", "")
			.validatedBy(text -> text.length() <= 2000)
			.describedAs("Comma-separated words replaced by asterisks in Discord messages shown in Minecraft");

	// ---------------------------------------------------------------- Discord Role <-> MejtaCore Rank sync
	public static final String SYNC_ROLE_MAP_SECTION = "sync.role_map";

	public static final Setting<Boolean> SYNC_ENABLED = Setting.bool("sync.enabled", false)
			.describedAs("Automatically sync Discord roles & Server Booster status to MejtaCore ranks for /link'd players.");
	public static final Setting<String> SYNC_GUILD_ID = Setting.string("sync.guild_id", "")
			.validatedBy(WebhookUrls::isSnowflakeOrEmpty)
			.describedAs("Discord Server (Guild) ID used for role sync and guild slash commands.");
	public static final Setting<String> SYNC_BOOSTER_ROLE_ID = Setting.string("sync.booster_role_id", "")
			.validatedBy(WebhookUrls::isSnowflakeOrEmpty)
			.describedAs("Optional Server Booster role ID (Discord native premium_since boosting is also detected automatically).");
	public static final Setting<String> SYNC_BOOSTER_RANK = Setting.string("sync.booster_rank", "nitro")
			.validatedBy(DiscordSettings::isValidRankIdOrEmpty)
			.describedAs("MejtaCore rank ID granted to Discord Server Boosters (empty to disable booster sync).");
	public static final Setting<String> SYNC_ROLE_MAPPINGS = Setting.string("sync.role_mappings", "")
			.validatedBy(RoleSyncService::isValidMappings)
			.describedAs("Comma-separated Discord roleId=rankId mappings, e.g. '111111111111=basic,222222222222=plus'.");
	public static final Setting<Integer> SYNC_INTERVAL_MINUTES = Setting.integer("sync.interval_minutes", 5, 1, 60)
			.describedAs("How often (in minutes) to re-check linked players' Discord roles and boost status.");

	// ---------------------------------------------------------------- Server lifecycle & crash notices
	public static final Setting<Boolean> LIFECYCLE_ENABLED = Setting.bool("lifecycle.enabled", true)
			.describedAs("Post Server Online, Offline / Restarting, and Crash Recovery embeds to Discord.");
	public static final Setting<String> LIFECYCLE_WEBHOOK = Setting.string("lifecycle.webhook", "chat")
			.validatedBy(DiscordSettings::isValidWebhookTarget)
			.describedAs("Target webhook for server lifecycle notices: default, alerts, staff, or chat.");
	public static final Setting<Boolean> LIFECYCLE_CRASH_DETECTION = Setting.bool("lifecycle.crash_detection", true)
			.describedAs("Detect unclean shutdowns (running=true at startup) and post a Crash Recovery embed before Server Online.");

	// ---------------------------------------------------------------- Event mirrors (Crates & Community Quests)
	public static final Setting<Boolean> EVENTS_CRATE_WINS = Setting.bool("events.crate_wins", true)
			.describedAs("Render dedicated rich Discord embeds for mejtacrates.win notifications.");
	public static final Setting<Boolean> EVENTS_COMMUNITY_QUESTS = Setting.bool("events.community_quests", true)
			.describedAs("Render dedicated rich Discord embeds for mejtaquests.community notifications.");

	// ---------------------------------------------------------------- GrimAC alert bridge
	public static final Setting<Boolean> GRIMAC_ENABLED = Setting.bool("grimac.enabled", true)
			.describedAs("Forward GrimAC anti-cheat flag alerts to Discord when GrimAC is installed.");
	public static final Setting<String> GRIMAC_WEBHOOK = Setting.string("grimac.webhook", "alerts")
			.validatedBy(DiscordSettings::isValidWebhookTarget)
			.describedAs("Target webhook for GrimAC alerts: default, alerts, staff, or chat.");
	public static final Setting<Integer> GRIMAC_MIN_VL = Setting.integer("grimac.min_vl", 1, 1, 1000)
			.describedAs("Minimum GrimAC violation level before sending a Discord alert.");
	public static final Setting<Integer> GRIMAC_COOLDOWN_SECONDS = Setting.integer("grimac.cooldown_seconds", 3, 0, 60)
			.describedAs("Per-player, per-check cooldown in seconds between GrimAC Discord alerts (0 disables).");

	// ---------------------------------------------------------------- delivery
	public static final Setting<Integer> MAX_ATTEMPTS = Setting.integer("delivery.max_attempts", 5, 1, 10)
			.describedAs("Attempts per message when Discord or the network fails, before it is dropped (rate limits are always waited out)");
	public static final Setting<Integer> QUEUE_SIZE = Setting.integer("delivery.queue_size", 200, 10, 5000)
			.describedAs("Messages waiting per webhook; when full, routine messages are dropped before important ones");

	public static final ConfigSpec SPEC = ConfigSpec.builder(1)
			.add(ENABLED, WEBHOOK_DEFAULT, WEBHOOK_ALERTS, WEBHOOK_STAFF, NOTIFY_ROUTING, NOTIFY_MIN_SEVERITY, NOTIFY_USERNAME, NOTIFY_AVATAR,
					CHAT_TO_DISCORD, CHAT_WEBHOOK, CHAT_USERNAME, CHAT_AVATAR, CHAT_JOIN_LEAVE, CHAT_DEATHS, CHAT_ADVANCEMENTS,
					CHAT_TO_MINECRAFT, BOT_TOKEN, SLASH_COMMANDS_ENABLED, BOT_APPLICATION_ID, CHAT_CHANNEL, CHAT_FORMAT, CHAT_MAX_LENGTH,
					CHAT_RATE, CHAT_GLOBAL_RATE, CHAT_WORD_FILTER,
					SYNC_ENABLED, SYNC_GUILD_ID, SYNC_BOOSTER_ROLE_ID, SYNC_BOOSTER_RANK, SYNC_ROLE_MAPPINGS, SYNC_INTERVAL_MINUTES,
					LIFECYCLE_ENABLED, LIFECYCLE_WEBHOOK, LIFECYCLE_CRASH_DETECTION,
					EVENTS_CRATE_WINS, EVENTS_COMMUNITY_QUESTS,
					GRIMAC_ENABLED, GRIMAC_WEBHOOK, GRIMAC_MIN_VL, GRIMAC_COOLDOWN_SECONDS,
					MAX_ATTEMPTS, QUEUE_SIZE)
			.rawSection(SYNC_ROLE_MAP_SECTION, DiscordSettings::defaultRoleMapJson)
			.build();

	/** Default structured {@code sync.role_map} JSON object ({@code {}} so unconfigured servers have no fake role IDs). */
	public static JsonElement defaultRoleMapJson() {
		return new JsonObject();
	}

	static boolean isValidRouting(String text) {
		Routing routing = Routing.parse(text);
		return text.length() <= 500 && routing.problems().isEmpty() && WEBHOOK_NAMES.containsAll(routing.targets());
	}

	static boolean isValidRankIdOrEmpty(String text) {
		if (text == null || text.isEmpty()) {
			return true;
		}
		return Rank.ID_PATTERN.matcher(text.strip().toLowerCase(Locale.ROOT)).matches();
	}

	static boolean isValidWebhookTarget(String text) {
		return text != null && WEBHOOK_NAMES.contains(text.strip().toLowerCase(Locale.ROOT));
	}

	private static Setting<String> webhook(String key, String description) {
		return Setting.string(key, "")
				.validatedBy(WebhookUrls::isValidOrEmpty)
				.secret()
				.describedAs(description + ". A Discord webhook URL (Channel settings > Integrations > Webhooks > Copy URL).");
	}

	private DiscordSettings() {
	}
}
