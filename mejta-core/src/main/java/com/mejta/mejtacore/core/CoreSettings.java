package com.mejta.mejtacore.core;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtacore.api.rank.Rank;

/** MejtaCore's own settings, stored in {@code config/mejta/mejtacore.json}. */
public final class CoreSettings {
	public static final String RANKS_SECTION = "ranks";

	public enum MenuSound {
		OFF,
		QUIET,
		NORMAL
	}

	public static final Setting<Boolean> DEBUG_LOGGING = Setting.bool("debug_logging", false)
			.describedAs("Log extra diagnostic information at INFO level");
	public static final Setting<Boolean> SHOW_ADDON_IDS = Setting.bool("show_addon_ids", false)
			.describedAs("Show addon IDs and sources in menu tooltips");
	public static final Setting<MenuSound> MENU_SOUND = Setting.enumeration("menu_sound", MenuSound.NORMAL)
			.describedAs("Click sound when using MejtaCore menus");
	public static final Setting<Boolean> SERVER_MENU_SCREENS = Setting.bool("menus_as_screens", false)
			.describedAs("Show addon menus from the server (homes, warps, auction house, staff panels...) as MejtaCore screens "
					+ "instead of the chests everyone else sees. Only used by a client with MejtaCore");

	public static final Setting<Boolean> IN_GAME_NOTIFICATIONS = Setting.bool("in_game_notifications", true)
			.describedAs("Show addon notifications (e.g. alerts) in chat to players with the required permission");

	public static final Setting<Boolean> NOTIFICATIONS_FILE_LOG = Setting.bool("notifications.file_log", true)
			.describedAs("Write every addon notification (alerts, kicks, config changes) to mejta-data/mejtacore/notifications.jsonl; works without any Discord addon");

	public static final Setting<String> DISABLED_COMMANDS = Setting.string("commands.disabled", "")
			.validatedBy(text -> text.length() <= 512 && text.matches("[a-z0-9_,/ -]*"))
			.describedAs("Top-level addon commands not to register, comma-separated (e.g. \"vanish, freeze\"). "
					+ "They stay available as /mejtaadmin <addon> <command>. Takes effect after /reload or a restart.");

	public static final Setting<Integer> AFK_AUTO_MINUTES = Setting.integer("afk.auto_minutes", 5, 0, 120)
			.describedAs("A player idle this many minutes becomes AFK, for every addon that uses AFK status. 0 = never automatically");
	public static final Setting<Integer> COMBAT_TAG_SECONDS = Setting.integer("combat.tag_seconds", 10, 0, 300)
			.describedAs("After hurting or being hurt by a player, both are in combat this many seconds (addons refuse teleports, AFK protection and the like). 0 = off");

	// Ranks (v2.0)
	public static final Setting<String> RANKS_DEFAULT = Setting.string("ranks.default_rank", "free")
			.validatedBy(text -> Rank.ID_PATTERN.matcher(text.trim().toLowerCase(java.util.Locale.ROOT)).matches())
			.describedAs("Rank ID assigned to players without a stored rank (must exist in the ranks list)");
	public static final Setting<Integer> RANKS_PLAYTIME_HOURS = Setting.integer("ranks.playtime_hours", 50, 0, 10_000)
			.describedAs("Hours of playtime after which a player on the default rank earns ranks.playtime_rank automatically. 0 = off");
	public static final Setting<String> RANKS_PLAYTIME_RANK = Setting.string("ranks.playtime_rank", "basic")
			.validatedBy(text -> text.isEmpty() || Rank.ID_PATTERN.matcher(text.trim().toLowerCase(java.util.Locale.ROOT)).matches())
			.describedAs("Rank ID granted when a player reaches ranks.playtime_hours");
	public static final Setting<Boolean> RANKS_SHOW_PREFIX = Setting.bool("ranks.show_prefix", true)
			.describedAs("Show rank prefixes and tablist weight sorting via scoreboard teams (players in another mod's team keep it)");
	public static final Setting<Boolean> RANKS_SYNC_RANKPERMS = Setting.bool("ranks.sync_rankperms", true)
			.describedAs("Keep mejtacore.rankperms.json automatically synced from ranks[].permissions in mejtacore.json (single source of truth)");

	// Per-Rank View Distance (v2.0)
	public static final Setting<Boolean> VIEW_DISTANCE_ENABLED = Setting.bool("viewdistance.per_rank.enabled", true)
			.describedAs("Cap each player's chunk view distance using mejtacore.viewdistance.<n> permissions (never exceeds ServerCore's dynamic max)");

	// Chat Formatting & Join/Leave (v2.0)
	public static final Setting<Boolean> CHAT_FORMATTING_ENABLED = Setting.bool("chat.formatting.enabled", true)
			.describedAs("Format player chat with rank prefixes, hover tooltips (rank + playtime), and permission-gated colors/hex/gradients");
	public static final Setting<String> CHAT_FORMAT = Setting.string("chat.format", "{prefix}{tag}{name}&7: &f{message}")
			.validatedBy(text -> !text.isEmpty() && text.length() <= 200 && text.indexOf('\n') < 0)
			.describedAs("Chat line template: placeholders {prefix}, {tag}, {name}, {message}; supports &, &#RRGGBB and <gradient:...>");
	public static final Setting<Boolean> CHAT_HOVER_TOOLTIP = Setting.bool("chat.hover_tooltip", true)
			.describedAs("Show a hover tooltip with rank and playtime on player names in chat");
	public static final Setting<Boolean> CHAT_JOIN_LEAVE_ENABLED = Setting.bool("chat.join_leave.enabled", true)
			.describedAs("Replace vanilla join/leave messages with formatted messages (and custom player messages via mejtacore.joinmsg)");
	public static final Setting<String> CHAT_JOIN_FORMAT = Setting.string("chat.join_format", "&a+ {prefix}{name} &7joined the server")
			.validatedBy(text -> text.length() <= 200 && text.indexOf('\n') < 0)
			.describedAs("Default join message format; placeholders {prefix}, {name}, {message}");
	public static final Setting<String> CHAT_LEAVE_FORMAT = Setting.string("chat.leave_format", "&c- {prefix}{name} &7left the server")
			.validatedBy(text -> text.length() <= 200 && text.indexOf('\n') < 0)
			.describedAs("Default leave message format; placeholders {prefix}, {name}, {message}");
	public static final Setting<Integer> CHAT_JOINMSG_MAX_LENGTH = Setting.integer("chat.joinmsg_max_length", 80, 10, 200)
			.describedAs("Maximum character length for player-customized join/leave messages (/joinmsg)");

	// Priority Queue (v2.0)
	public static final Setting<Boolean> QUEUE_PRIORITY_ENABLED = Setting.bool("queue.priority.enabled", true)
			.describedAs("Reserve soft slots above max-players for players with mejtacore.queue.priority (Nitro / staff)");
	public static final Setting<Integer> QUEUE_PRIORITY_SLOTS = Setting.integer("queue.priority.reserved_slots", 3, 0, 50)
			.describedAs("Number of soft slots above max-players reserved for priority queue players");
	public static final Setting<String> QUEUE_PRIORITY_FULL_MSG = Setting.string("queue.priority.full_message",
			"The server is full. Priority queue slots are reserved for supporters and staff.")
			.validatedBy(text -> text.length() <= 256 && text.indexOf('\n') < 0)
			.describedAs("Disconnect message shown to non-priority players when the server is full (blank = vanilla message)");

	public static List<Rank> defaultRanks() {
		return List.of(
				new Rank("free", "Free", "", "#AAAAAA", 0, null, List.of(
						"mejtacore.viewdistance.8",
						"mejtaqol.enderchest.rows.3",
						"mejtaqol.homes.max.3",
						"mejtaqol.rtp.cooldown.300",
						"mejtaqol.teleport.warmup.3",
						"mejtamarket.listings.max.10",
						"mejtasmp.xaero.fairplay")),
				new Rank("basic", "Basic", "&#55FF55[Basic]", "#55FF55", 10, "free", List.of(
						"mejtacore.chat.color",
						"mejtacore.viewdistance.10",
						"mejtaqol.enderchest.rows.4",
						"mejtaqol.homes.max.5",
						"mejtaqol.rtp.cooldown.240",
						"mejtaqol.hat",
						"mejtaqol.sit",
						"mejtamarket.listings.max.13",
						"mejtasmp.xaero.minimap",
						"mejtacrates.claim.basic",
						"mejtacorpse.deathcoords")),
				new Rank("plus", "Plus", "&#55FFFF[Plus]", "#55FFFF", 20, "basic", List.of(
						"mejtacore.chat.hex",
						"mejtacore.joinmsg",
						"mejtacore.viewdistance.12",
						"mejtaqol.enderchest.rows.5",
						"mejtaqol.homes.max.6",
						"mejtaqol.rtp.cooldown.180",
						"mejtaqol.teleport.warmup.1",
						"mejtaqol.teleport.warmup.short",
						"mejtaqol.shulker.hand",
						"mejtaqol.nick",
						"mejtaqol.condense",
						"mejtamarket.listings.max.16",
						"mejtasmp.xaero.worldmap",
						"mejtasmp.xaero.radar.mobs",
						"mejtacrates.claim.plus",
						"mejtacorpse.compass")),
				new Rank("nitro", "Nitro", "<gradient:#FF73FA:#FFD700>[Nitro]</gradient>", "#FF73FA", 30, "plus", List.of(
						"mejtacore.chat.gradient",
						"mejtacore.queue.priority",
						"mejtacore.viewdistance.16",
						"mejtaqol.enderchest.rows.6",
						"mejtaqol.homes.max.8",
						"mejtaqol.rtp.cooldown.120",
						"mejtaqol.teleport.warmup.0",
						"mejtamarket.listings.max.20",
						"mejtasmp.xaero.radar.all",
						"mejtasmp.xaero.cavemode",
						"mejtacrates.claim.nitro")));
	}

	public static JsonElement defaultRanksJson() {
		JsonArray array = new JsonArray();
		for (Rank rank : defaultRanks()) {
			array.add(rank.toJson());
		}
		return array;
	}

	public static final ConfigSpec SPEC = ConfigSpec.builder(2)
			.add(DEBUG_LOGGING, SHOW_ADDON_IDS, MENU_SOUND, SERVER_MENU_SCREENS, IN_GAME_NOTIFICATIONS, NOTIFICATIONS_FILE_LOG,
					DISABLED_COMMANDS, AFK_AUTO_MINUTES, COMBAT_TAG_SECONDS,
					RANKS_DEFAULT, RANKS_PLAYTIME_HOURS, RANKS_PLAYTIME_RANK, RANKS_SHOW_PREFIX, RANKS_SYNC_RANKPERMS,
					VIEW_DISTANCE_ENABLED,
					CHAT_FORMATTING_ENABLED, CHAT_FORMAT, CHAT_HOVER_TOOLTIP,
					CHAT_JOIN_LEAVE_ENABLED, CHAT_JOIN_FORMAT, CHAT_LEAVE_FORMAT, CHAT_JOINMSG_MAX_LENGTH,
					QUEUE_PRIORITY_ENABLED, QUEUE_PRIORITY_SLOTS, QUEUE_PRIORITY_FULL_MSG)
			.rawSection(RANKS_SECTION, CoreSettings::defaultRanksJson)
			.migration(1, data -> {
				data.remove("ranks.bronze.prefix");
				data.remove("ranks.silver.prefix");
				data.remove("ranks.gold.prefix");
			})
			.build();

	private CoreSettings() {
	}
}
