package com.mejta.mejtaqol;

import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtaqol.cosmetic.PlaytimeMilestones;
import com.mejta.mejtaqol.rtp.RtpMath;
import com.mejta.mejtaqol.util.Names;
import com.mejta.mejtaqol.util.Templates;

/**
 * MejtaQoL's settings, in {@code config/mejta/mejtaqol.json}. Keys are stable. Every feature has its
 * own {@code <feature>.enabled} switch; a disabled feature's commands disappear from the command list.
 */
public final class QolSettings {
	// ---------------------------------------------------------------- operators
	public static final Setting<Boolean> OP_BYPASS = Setting.bool("op_bypass.enabled", false)
			.describedAs("Let mejtaqol.teleport.bypass skip the teleport wait, cooldowns, combat lock and dimension rule, and mejtaqol.afk.kick_exempt"
					+ " prevent the idle kick (both operators by default). Off: operators follow the rules like everyone else");

	// ---------------------------------------------------------------- teleports (shared)
	public static final Setting<Integer> WARMUP_SECONDS = Setting.integer("teleport.warmup_seconds", 3, 0, 60)
			.describedAs("Seconds a player must wait (standing still) before a teleport happens. 0 = instant");
	/** @since 2.0.0 */
	public static final Setting<Integer> WARMUP_SHORT_SECONDS = Setting.integer("teleport.warmup_short_seconds", 1, 0, 60)
			.describedAs("Reduced teleport wait for players with mejtaqol.teleport.warmup.short (unless overridden by mejtaqol.teleport.warmup.<n>)");
	/** @since 2.1.0 */
	public static final Setting<Integer> WARMUP_SHORT_MILLIS = Setting.integer("teleport.warmup_short_millis", 1000, 0, 60_000)
			.describedAs("Reduced teleport wait in milliseconds for players with mejtaqol.teleport.warmup.short (unless overridden by mejtaqol.teleport.warmup.<n>)");
	public static final Setting<Boolean> CANCEL_ON_MOVE = Setting.bool("teleport.cancel_on_move", true)
			.describedAs("Moving during the wait cancels the teleport (looking around is allowed)");
	public static final Setting<Boolean> CANCEL_ON_DAMAGE = Setting.bool("teleport.cancel_on_damage", true)
			.describedAs("Taking damage during the wait cancels the teleport");
	public static final Setting<Boolean> CROSS_DIMENSION = Setting.bool("teleport.cross_dimension", true)
			.describedAs("Allow teleports into another dimension (homes, warps, /tpa, /back, /spawn)");

	// ---------------------------------------------------------------- /tpa
	public static final Setting<Boolean> TPA_ENABLED = Setting.bool("tpa.enabled", true)
			.describedAs("/tpa, /tpaccept, /tpdeny, /tpacancel and /tptoggle");
	public static final Setting<Boolean> TPAHERE_ENABLED = Setting.bool("tpa.here_enabled", true)
			.describedAs("/tpahere: ask another player to come to you");
	public static final Setting<Integer> TPA_TIMEOUT = Setting.integer("tpa.timeout_seconds", 60, 10, 600)
			.describedAs("Seconds before an unanswered teleport request expires");
	public static final Setting<Integer> TPA_COOLDOWN = Setting.integer("tpa.cooldown_seconds", 3, 0, 3600)
			.describedAs("Seconds between two teleport requests from the same player");

	// ---------------------------------------------------------------- homes
	public static final Setting<Boolean> HOMES_ENABLED = Setting.bool("homes.enabled", true)
			.describedAs("/sethome, /home, /delhome and /homes");
	public static final Setting<Integer> HOMES_MAX = Setting.integer("homes.max", 3, 0, 100)
			.describedAs("Default maximum homes (ranks can override with mejtaqol.homes.max.<n>)");
	public static final Setting<Integer> HOMES_MAX_EXTRA = Setting.integer("homes.max_extra", 10, 0, 100)
			.describedAs("Homes a player with mejtaqol.homes.extra may have");
	public static final Setting<Integer> HOMES_COOLDOWN = Setting.integer("homes.cooldown_seconds", 3, 0, 3600)
			.describedAs("Seconds between two /home teleports");
	public static final Setting<String> HOMES_BLOCKED_DIMENSIONS = Setting.string("homes.blocked_dimensions", "")
			.validatedBy(Names::isDimensionList)
			.describedAs("Dimensions where /sethome is refused, comma-separated (e.g. the_end)");
	public static final Setting<Boolean> HOMES_MENU = Setting.bool("homes.menu", true)
			.describedAs("/homes opens a chest menu (off: a clickable list in chat)");

	// ---------------------------------------------------------------- /back
	public static final Setting<Boolean> BACK_ENABLED = Setting.bool("back.enabled", true)
			.describedAs("/back: return to where you were before your last teleport");
	public static final Setting<Boolean> BACK_ON_DEATH = Setting.bool("back.on_death", true)
			.describedAs("/back also returns to where you died");
	public static final Setting<Integer> BACK_COOLDOWN = Setting.integer("back.cooldown_seconds", 5, 0, 3600)
			.describedAs("Seconds between two /back teleports");

	// ---------------------------------------------------------------- /spawn
	public static final Setting<Boolean> SPAWN_ENABLED = Setting.bool("spawn.enabled", true)
			.describedAs("/spawn: teleport to the spawn point set with /setspawn (or the world spawn)");
	public static final Setting<Integer> SPAWN_COOLDOWN = Setting.integer("spawn.cooldown_seconds", 5, 0, 3600)
			.describedAs("Seconds between two /spawn teleports");
	public static final Setting<Boolean> SPAWN_ON_FIRST_JOIN = Setting.bool("spawn.on_first_join", false)
			.describedAs("Put players at the /setspawn point when they join for the first time");

	// ---------------------------------------------------------------- warps
	public static final Setting<Boolean> WARPS_ENABLED = Setting.bool("warps.enabled", true)
			.describedAs("/warp and /warps (staff create them with /setwarp)");
	public static final Setting<Integer> WARPS_COOLDOWN = Setting.integer("warps.cooldown_seconds", 5, 0, 3600)
			.describedAs("Seconds between two /warp teleports");
	public static final Setting<Boolean> WARPS_MENU = Setting.bool("warps.menu", true)
			.describedAs("/warps opens a chest menu (off: a clickable list in chat)");

	// ---------------------------------------------------------------- /rtp
	public static final Setting<Boolean> RTP_ENABLED = Setting.bool("rtp.enabled", true).experimental()
			.describedAs("/rtp: teleport to a random safe place. Each attempt may load or generate a chunk on the server thread");
	public static final Setting<Integer> RTP_MIN_RADIUS = Setting.integer("rtp.min_radius", 500, 0, 1_000_000)
			.describedAs("Smallest distance from the centre, in blocks");
	public static final Setting<Integer> RTP_MAX_RADIUS = Setting.integer("rtp.max_radius", 5000, 16, 1_000_000)
			.describedAs("Largest distance from the centre, in blocks (the world border also limits it)");
	public static final Setting<String> RTP_CENTER = Setting.string("rtp.center", "spawn")
			.validatedBy(text -> RtpMath.parseCenter(text).isPresent())
			.describedAs("Centre of the search: spawn (the world spawn) or x,z (e.g. 0,0)");
	public static final Setting<String> RTP_DIMENSIONS = Setting.string("rtp.dimensions", "minecraft:overworld")
			.validatedBy(Names::isDimensionList)
			.describedAs("Dimensions where /rtp works, comma-separated. The player is moved within their current dimension");
	public static final Setting<Integer> RTP_ATTEMPTS = Setting.integer("rtp.max_attempts", 8, 1, 32)
			.describedAs("Places tried before giving up (one per server tick)");
	public static final Setting<Integer> RTP_COOLDOWN = Setting.integer("rtp.cooldown_seconds", 300, 0, 86_400)
			.describedAs("Default seconds between two /rtp uses (ranks can override with mejtaqol.rtp.cooldown.<n>)");

	// ---------------------------------------------------------------- portable containers
	public static final Setting<Boolean> ENDERCHEST_ENABLED = Setting.bool("enderchest.enabled", true)
			.describedAs("/enderchest (/ec): open your own ender chest anywhere");
	/** @since 2.0.0 */
	public static final Setting<Boolean> SHULKER_HAND_ENABLED = Setting.bool("shulker.hand.enabled", true)
			.describedAs("Shift-right-click a shulker box in hand to open it without placing it (requires mejtaqol.shulker.hand)");
	public static final Setting<Boolean> WORKBENCH_ENABLED = Setting.bool("workstations.crafting", true)
			.describedAs("/workbench (/craft): a crafting table anywhere");
	public static final Setting<Boolean> ANVIL_ENABLED = Setting.bool("workstations.anvil", true)
			.describedAs("/anvil: an anvil anywhere (it never breaks)");
	public static final Setting<Boolean> STONECUTTER_ENABLED = Setting.bool("workstations.stonecutter", true)
			.describedAs("/stonecutter: a stonecutter anywhere");
	public static final Setting<Boolean> GRINDSTONE_ENABLED = Setting.bool("workstations.grindstone", true)
			.describedAs("/grindstone: a grindstone anywhere");
	public static final Setting<Boolean> SMITHING_ENABLED = Setting.bool("workstations.smithing", true)
			.describedAs("/smithing: a smithing table anywhere");
	public static final Setting<Boolean> LOOM_ENABLED = Setting.bool("workstations.loom", true)
			.describedAs("/loom: a loom anywhere");
	public static final Setting<Boolean> CARTOGRAPHY_ENABLED = Setting.bool("workstations.cartography", true)
			.describedAs("/cartography: a cartography table anywhere");
	public static final Setting<Boolean> TRASH_ENABLED = Setting.bool("trash.enabled", true)
			.describedAs("/trash: a container whose items are deleted when it is closed");

	// ---------------------------------------------------------------- cosmetic & fun
	/** @since 2.0.0 */
	public static final Setting<Boolean> HAT_ENABLED = Setting.bool("hat.enabled", true)
			.describedAs("/hat: wear the item in your main hand on your head");
	/** @since 2.0.0 */
	public static final Setting<Boolean> SIT_ENABLED = Setting.bool("sit.enabled", true)
			.describedAs("/sit: sit down where you are standing");
	/** @since 2.2.0 */
	public static final Setting<Boolean> SIT_STAIRS_ENABLED = Setting.bool("sit.stairs_enabled", true)
			.describedAs("Right-click stairs or bottom slabs with an empty main hand to sit on them (requires mejtaqol.sit)");
	/** @since 2.2.0 */
	public static final Setting<Boolean> PLAYTIME_ENABLED = Setting.bool("playtime.enabled", true)
			.describedAs("/playtime: view playtime, rank and cosmetic milestones");
	/** @since 2.2.0 */
	public static final Setting<Boolean> PLAYTIME_MILESTONES_ENABLED = Setting.bool("playtime.milestones_enabled", true)
			.describedAs("Allow claiming cosmetic chat-tag and reward milestones in /playtime");
	/** @since 2.2.0 */
	public static final String PLAYTIME_MILESTONES_SECTION = "playtime.milestones";
	/** @since 2.2.0 */
	public static final Setting<Boolean> LIGHT_ENABLED = Setting.bool("light.enabled", true)
			.describedAs("/light: toggle infinite hidden-particle night vision for builders");
	/** @since 2.2.0 */
	public static final Setting<Boolean> CAMPFIRE_REST_ENABLED = Setting.bool("campfire_rest.enabled", true)
			.describedAs("Sitting or standing near a lit campfire gives cozy particles and gentle non-combat comfort");
	/** @since 2.0.0 */
	public static final Setting<Boolean> NICK_ENABLED = Setting.bool("nick.enabled", true)
			.describedAs("/nick: set or clear your custom display nickname");
	/** @since 2.0.0 */
	public static final Setting<Integer> NICK_MAX_LENGTH = Setting.integer("nick.max_length", 24, 3, 64)
			.describedAs("Maximum plain-text length of a nickname set with /nick");
	/** @since 2.0.0 */
	public static final Setting<Boolean> CONDENSE_ENABLED = Setting.bool("condense.enabled", true)
			.describedAs("/condense: compact ingots, gems and similar materials in your inventory into storage blocks");
	/** @since 2.1.0 */
	public static final Setting<Boolean> CRAWL_ENABLED = Setting.bool("crawl.enabled", true)
			.describedAs("/crawl: toggle 1-block crawl pose anywhere on land");
	/** @since 2.1.0 */
	public static final Setting<Boolean> GLOW_ENABLED = Setting.bool("glow.enabled", true)
			.describedAs("/glow: toggle cosmetic glowing outline");
	/** @since 2.1.0 */
	public static final Setting<Boolean> RENAME_ENABLED = Setting.bool("rename.enabled", true)
			.describedAs("/rename: rename the held item in your main hand without anvil XP");
	/** @since 2.1.0 */
	public static final Setting<Boolean> SIGN_COLOR_ENABLED = Setting.bool("cosmetics.sign_color.enabled", true)
			.describedAs("Allow players with mejtaqol.sign.color to use color codes on signs");
	/** @since 2.1.0 */
	public static final Setting<Boolean> ANVIL_COLOR_ENABLED = Setting.bool("cosmetics.anvil_color.enabled", true)
			.describedAs("Allow players with mejtaqol.anvil.color to use color codes when renaming items in an anvil");
	/** @since 2.1.0 */
	public static final Setting<Boolean> DEATHMSG_ENABLED = Setting.bool("deathmsg.enabled", true)
			.describedAs("/deathmsg: let permitted players set a custom death message");
	/** @since 2.1.0 */
	public static final Setting<Boolean> TRAIL_ENABLED = Setting.bool("trail.enabled", true)
			.describedAs("/trail: let permitted players equip a subtle cosmetic particle trail");

	// ---------------------------------------------------------------- AFK
	public static final Setting<Boolean> AFK_ENABLED = Setting.bool("afk.enabled", true)
			.describedAs("/afk, the AFK broadcast, the [AFK] tag and the idle kick. Who is AFK (also after idling, see afk.auto_minutes in mejtacore.json) is decided by MejtaCore");
	public static final Setting<Boolean> AFK_BROADCAST = Setting.bool("afk.broadcast", true)
			.describedAs("Tell everyone when a player goes AFK or comes back (never for vanished players)");
	public static final Setting<Boolean> AFK_TAB_LIST = Setting.bool("afk.tab_list", true)
			.describedAs("Show [AFK] after AFK players' names in the player list");
	public static final Setting<Integer> AFK_KICK_MINUTES = Setting.integer("afk.kick_minutes", 0, 0, 1440)
			.describedAs("Kick players idle this many minutes (not those with mejtaqol.afk.kick_exempt). 0 = never");
	public static final Setting<String> AFK_KICK_MESSAGE = Setting.string("afk.kick_message", "You were idle for too long.")
			.validatedBy(text -> Templates.valid(text, 200))
			.describedAs("Shown to a player kicked for being idle (& colour codes allowed)");

	// ---------------------------------------------------------------- chat
	public static final Setting<Boolean> REPLY_ENABLED = Setting.bool("reply.enabled", true)
			.describedAs("/r (/reply): answer the last player you exchanged a private message with");
	public static final Setting<Boolean> MOTD_ENABLED = Setting.bool("motd.enabled", false)
			.describedAs("Greet players with motd.text when they join");
	public static final Setting<String> MOTD_TEXT = Setting.string("motd.text", "&6Welcome, {player}! &7Type &f/qol &7to see what you can do.")
			.validatedBy(text -> Templates.valid(text, 256))
			.describedAs("Join greeting. Placeholders: {player}, {online}. & colour codes allowed");
	public static final Setting<String> FIRST_JOIN_TEXT = Setting.string("motd.first_join_broadcast", "&e{player} joined for the first time. Welcome!")
			.validatedBy(text -> Templates.validOrEmpty(text, 256))
			.describedAs("Told to everyone when a player joins for the first time (if motd.enabled; empty string disables broadcast). Placeholders: {player}");
	public static final Setting<Boolean> DEATH_COORDINATES = Setting.bool("death.coordinates", true)
			.describedAs("Tell a player privately where they died");

	/**
	 * Version 2 (1.1.0): the combat lock and automatic AFK moved to MejtaCore ({@code combat.tag_seconds} and
	 * {@code afk.auto_minutes} in mejtacore.json), so their old keys are removed here.
	 * Version 3 (2.0.0): legacy Bronze/Silver/Gold home and /rtp settings moved to MejtaCore 2.0.0 numeric
	 * rank permissions ({@code mejtaqol.homes.max.<n>}, {@code mejtaqol.rtp.cooldown.<n>}).
	 */
	public static final ConfigSpec SPEC = ConfigSpec.builder(3)
			.migration(1, data -> {
				data.remove("teleport.combat_seconds");
				data.remove("afk.auto_minutes");
			})
			.migration(2, data -> {
				data.remove("homes.max_bronze");
				data.remove("homes.max_silver");
				data.remove("homes.max_gold");
				data.remove("rtp.cooldown_seconds_bronze");
				data.remove("rtp.cooldown_seconds_silver");
				data.remove("rtp.cooldown_seconds_gold");
			})
			.add(OP_BYPASS,
					WARMUP_SECONDS, WARMUP_SHORT_SECONDS, WARMUP_SHORT_MILLIS, CANCEL_ON_MOVE, CANCEL_ON_DAMAGE, CROSS_DIMENSION,
					TPA_ENABLED, TPAHERE_ENABLED, TPA_TIMEOUT, TPA_COOLDOWN,
					HOMES_ENABLED, HOMES_MAX, HOMES_MAX_EXTRA, HOMES_COOLDOWN, HOMES_BLOCKED_DIMENSIONS, HOMES_MENU,
					BACK_ENABLED, BACK_ON_DEATH, BACK_COOLDOWN,
					SPAWN_ENABLED, SPAWN_COOLDOWN, SPAWN_ON_FIRST_JOIN,
					WARPS_ENABLED, WARPS_COOLDOWN, WARPS_MENU,
					RTP_ENABLED, RTP_MIN_RADIUS, RTP_MAX_RADIUS, RTP_CENTER, RTP_DIMENSIONS, RTP_ATTEMPTS, RTP_COOLDOWN,
					ENDERCHEST_ENABLED, SHULKER_HAND_ENABLED, WORKBENCH_ENABLED, ANVIL_ENABLED, STONECUTTER_ENABLED, GRINDSTONE_ENABLED,
					SMITHING_ENABLED, LOOM_ENABLED, CARTOGRAPHY_ENABLED, TRASH_ENABLED,
					HAT_ENABLED, SIT_ENABLED, SIT_STAIRS_ENABLED, PLAYTIME_ENABLED, PLAYTIME_MILESTONES_ENABLED,
					LIGHT_ENABLED, CAMPFIRE_REST_ENABLED,
					NICK_ENABLED, NICK_MAX_LENGTH, CONDENSE_ENABLED,
					CRAWL_ENABLED, GLOW_ENABLED, RENAME_ENABLED, SIGN_COLOR_ENABLED, ANVIL_COLOR_ENABLED, DEATHMSG_ENABLED, TRAIL_ENABLED,
					AFK_ENABLED, AFK_BROADCAST, AFK_TAB_LIST, AFK_KICK_MINUTES, AFK_KICK_MESSAGE,
					REPLY_ENABLED, MOTD_ENABLED, MOTD_TEXT, FIRST_JOIN_TEXT, DEATH_COORDINATES)
			.rawSection(PLAYTIME_MILESTONES_SECTION, PlaytimeMilestones::defaultMilestonesJson)
			.build();

	/**
	 * Resolves a cooldown setting for {@code player}. For {@link #RTP_COOLDOWN}, checks MejtaCore's numeric
	 * permission {@code mejtaqol.rtp.cooldown.<n>} (lowest wins) before falling back to the config default.
	 */
	public static int cooldownSeconds(ConfigHandle config, Setting<Integer> setting, ServerPlayer player) {
		int fallback = config.get(setting);
		if (setting == RTP_COOLDOWN) {
			return Math.max(0, MejtaCoreAPI.permissions().getMinInt(player, "mejtaqol.rtp.cooldown", fallback));
		}
		return fallback;
	}

	private QolSettings() {
	}
}
