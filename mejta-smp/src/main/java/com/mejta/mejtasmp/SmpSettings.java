package com.mejta.mejtasmp;

import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtasmp.util.Templates;

/**
 * MejtaSMP's settings, in {@code config/mejta/mejtasmp.json}. Keys are stable. Each feature's keys
 * share a prefix, so the settings menu shows one group per feature.
 */
public final class SmpSettings {
	/** What the sidebar shows a player who has not chosen yet. */
	public enum SidebarView {
		OFF,
		MY_STATS,
		TOP_KILLS,
		TOP_PLAYTIME
	}

	/** The score shown next to names in the player list. */
	public enum TabScore {
		NONE,
		KILLS,
		DEATHS,
		HEALTH,
		PING
	}

	/** When a pile of dropped items shows its size above it. */
	public enum ShowCount {
		NEVER,
		STACKED,
		ALWAYS
	}

	/** The locator bar game rule. */
	public enum LocatorBar {
		VANILLA,
		SHOWN,
		HIDDEN
	}

	// ---------------------------------------------------------------- AFK protection
	public static final Setting<Boolean> AFK_PROTECTION = Setting.bool("afk_protection.enabled", true)
			.describedAs("AFK players (MejtaCore's AFK status) cannot be hurt by other players, unless they are in combat");
	public static final Setting<Boolean> AFK_PROTECTION_MOBS = Setting.bool("afk_protection.from_mobs", false)
			.describedAs("Also protect AFK players from mobs (falling, lava and the like still hurt)");
	public static final Setting<Boolean> AFK_PROTECTION_NOTICE = Setting.bool("afk_protection.notify_attacker", true)
			.describedAs("Tell a player who hits an AFK player that they are protected");
	public static final Setting<Boolean> AFK_TAB_LABEL = Setting.bool("afk.tab_label", true)
			.describedAs("Show [AFK] after AFK players' names in the player list (Tab)");
	public static final Setting<Boolean> AFK_AUTO_POSE = Setting.bool("afk.auto_pose", true)
			.describedAs("Make AFK players crouch visually while idle (unless riding, swimming, or flying)");

	// ---------------------------------------------------------------- scoreboard
	public static final Setting<Boolean> SIDEBAR_ENABLED = Setting.bool("scoreboard.sidebar", true)
			.describedAs("The sidebar with stats or a top list; each player picks theirs with /sb");
	public static final Setting<SidebarView> SIDEBAR_DEFAULT = Setting.enumeration("scoreboard.default_view", SidebarView.MY_STATS)
			.describedAs("What the sidebar shows a player who has not picked a view yet");
	public static final Setting<String> SIDEBAR_TITLE = Setting.string("scoreboard.title", "&6&lSMP")
			.validatedBy(text -> Templates.valid(text, 48))
			.describedAs("Title of the sidebar. & colour codes allowed");
	public static final Setting<Boolean> SIDEBAR_SHOW_BALANCE = Setting.bool("scoreboard.show_balance", true)
			.describedAs("Show the player's formatted economy balance in the sidebar when an economy addon is installed");
	public static final Setting<TabScore> TAB_SCORE = Setting.enumeration("scoreboard.tab_list", TabScore.NONE)
			.describedAs("Score shown next to every name in the player list (Tab)");
	public static final Setting<Boolean> TAB_HEADER_FOOTER_ENABLED = Setting.bool("scoreboard.tab_header_footer.enabled", false)
			.describedAs("Send a custom header and footer above and below the player list (Tab)");
	public static final Setting<String> TAB_HEADER = Setting.string("scoreboard.tab_header",
			"&6&lMEJTA SMP\\n&7Online: &f{online}/{max} &8| &7TPS: &a{tps}")
			.validatedBy(text -> text != null && text.length() <= 256 && text.indexOf('\u00a7') < 0)
			.describedAs("Tab list header. Supports \\n, & codes, hex, gradients, and {online}, {max}, {tps}, {ping}, {rank}, {player}, {balance}, {tip}");
	public static final Setting<String> TAB_FOOTER = Setting.string("scoreboard.tab_footer",
			"&7Ping: &b{ping}ms &8| &7Rank: {rank}\\n&e{tip}")
			.validatedBy(text -> text != null && text.length() <= 256 && text.indexOf('\u00a7') < 0)
			.describedAs("Tab list footer. Supports \\n, & codes, hex, gradients, and {online}, {max}, {tps}, {ping}, {rank}, {player}, {balance}, {tip}");
	public static final Setting<String> TAB_FOOTER_TIPS = Setting.string("scoreboard.tab_footer_tips",
			"/quests — Daily & weekly rewards|/crates claim — Claim your rank keys|Link Discord with /link|Voice Chat: mejta.de:24454")
			.validatedBy(text -> text != null && text.length() <= 1024 && text.indexOf('\u00a7') < 0)
			.describedAs("Pipe-separated (|) rotating tips shown by {tip} in the tab header or footer");
	public static final Setting<Integer> TAB_TIP_INTERVAL_SECONDS = Setting.integer("scoreboard.tab_tip_interval_seconds", 15, 5, 300)
			.describedAs("How often (in seconds) {tip} rotates to the next entry");
	public static final Setting<Boolean> LEADERBOARD = Setting.bool("scoreboard.leaderboard", true)
			.describedAs("/leaderboard: top players by kills, deaths, play time, mob kills and best kill streak");

	// ---------------------------------------------------------------- XP
	public static final Setting<Boolean> XP_CLUMP = Setting.bool("xp.clump", true)
			.describedAs("Experience orbs close to each other merge into one, whatever their value (less lag)");
	public static final Setting<Double> XP_CLUMP_RADIUS = Setting.decimal("xp.clump_radius", 2.0, 0.5, 8.0)
			.describedAs("How close (in blocks) orbs must be to merge");
	public static final Setting<Boolean> XP_INSTANT = Setting.bool("xp.instant_pickup", true)
			.describedAs("A player takes all touching experience at once instead of one orb every few ticks. Mending works as usual");
	public static final Setting<Boolean> XP_RESPECT_OTHER_CLUMP_MODS = Setting.bool("xp.respect_other_clump_mods", true)
			.describedAs("Disable MejtaSMP XP clumping automatically when another XP clumping mod (e.g. Clumps) is installed");
	public static final Setting<Integer> XP_MAX_ORB_VALUE = Setting.integer("xp.max_orb_value", 2500, 1, Short.MAX_VALUE)
			.describedAs("Maximum experience one merged orb may hold, preventing oversized XP orbs from lagging clients");

	// ---------------------------------------------------------------- drops
	public static final Setting<Double> DROPS_MERGE_RADIUS = Setting.decimal("drops.merge_radius", 1.5, 0.5, 8.0)
			.describedAs("How close (in blocks) equal dropped items must be to merge. Vanilla: 0.5");
	public static final Setting<Boolean> DROPS_STACK = Setting.bool("drops.stack_beyond_max", true)
			.experimental()
			.describedAs("Dropped items merge into piles bigger than a stack (e.g. 1,000 cobblestone as one item), so farms cause less lag. Picked up a stack at a time");
	public static final Setting<Integer> DROPS_MAX_PILE = Setting.integer("drops.max_pile", 50_000, 64, 1_000_000)
			.describedAs("Most items one pile on the ground may hold");
	public static final Setting<ShowCount> DROPS_SHOW_COUNT = Setting.enumeration("drops.show_count", ShowCount.STACKED)
			.describedAs("Show the size of a pile above it: never, only for piles bigger than a stack, or always");

	// ---------------------------------------------------------------- villagers
	public static final Setting<Boolean> INFINITE_TRADING = Setting.bool("villagers.infinite_trading", true)
			.describedAs("Villager and wandering trader trades never run out");

	// ---------------------------------------------------------------- sleep
	public static final Setting<Integer> SLEEP_PERCENTAGE = Setting.integer("sleep.percentage", 0, -1, 100)
			.describedAs("Percent of players who must sleep to skip the night. 0 = one player is enough. -1 = leave the game rule as it is");

	// ---------------------------------------------------------------- dimensions
	public static final Setting<Boolean> NETHER_OPEN = Setting.bool("dimensions.nether", true)
			.describedAs("Portals may take players and entities to the Nether");
	public static final Setting<Boolean> END_OPEN = Setting.bool("dimensions.end", true)
			.describedAs("Portals may take players and entities to the End");
	public static final Setting<LocatorBar> LOCATOR_BAR = Setting.enumeration("dimensions.locator_bar", LocatorBar.HIDDEN)
			.describedAs("The locator bar that shows where other players are: shown, hidden, or left as the game rule says");

	// ---------------------------------------------------------------- operators
	public static final Setting<Boolean> OP_BYPASS = Setting.bool("op_bypass.enabled", false)
			.describedAs("Let mejtasmp.dimensions.bypass use portals to closed dimensions and mejtasmp.antialt.bypass skip the account limit"
					+ " (operators by default). Off: operators follow the rules like everyone else");

	// ---------------------------------------------------------------- anti-alt
	public static final Setting<Boolean> ANTIALT = Setting.bool("antialt.enabled", true)
			.describedAs("Limit how many accounts may play from one internet address. Addresses are stored only as salted hashes, never shown or logged");
	public static final Setting<Integer> ANTIALT_MAX_ONLINE = Setting.integer("antialt.max_online", 2, 1, 20)
			.describedAs("Accounts that may be online at once from one address");
	public static final Setting<Integer> ANTIALT_MAX_ACCOUNTS = Setting.integer("antialt.max_accounts", 0, 0, 50)
			.describedAs("Different accounts that may ever join from one address. 0 = no limit");
	public static final Setting<String> ANTIALT_MESSAGE = Setting.string("antialt.kick_message", "Too many accounts from your connection.")
			.validatedBy(text -> Templates.valid(text, 200))
			.describedAs("Shown to a player who is refused. & colour codes allowed");

	// ---------------------------------------------------------------- Xaero's Minimap & World Map
	public static final Setting<Boolean> XAERO_ENABLED = Setting.bool("xaero.enabled", true)
			.describedAs("Send Xaero's Minimap and World Map server control codes per player based on permissions");
	public static final Setting<Boolean> XAERO_DEFAULT_FAIRPLAY = Setting.bool("xaero.default_fairplay", true)
			.describedAs("Lock radar and cave mode for players who do not have radar or cave mode permissions");

	public static final ConfigSpec SPEC = ConfigSpec.builder(1)
			.add(OP_BYPASS,
					AFK_PROTECTION, AFK_PROTECTION_MOBS, AFK_PROTECTION_NOTICE, AFK_TAB_LABEL, AFK_AUTO_POSE,
					SIDEBAR_ENABLED, SIDEBAR_DEFAULT, SIDEBAR_TITLE, SIDEBAR_SHOW_BALANCE, TAB_SCORE,
					TAB_HEADER_FOOTER_ENABLED, TAB_HEADER, TAB_FOOTER, TAB_FOOTER_TIPS, TAB_TIP_INTERVAL_SECONDS, LEADERBOARD,
					XP_CLUMP, XP_CLUMP_RADIUS, XP_INSTANT, XP_RESPECT_OTHER_CLUMP_MODS, XP_MAX_ORB_VALUE,
					DROPS_MERGE_RADIUS, DROPS_STACK, DROPS_MAX_PILE, DROPS_SHOW_COUNT,
					INFINITE_TRADING,
					SLEEP_PERCENTAGE,
					NETHER_OPEN, END_OPEN, LOCATOR_BAR,
					ANTIALT, ANTIALT_MAX_ONLINE, ANTIALT_MAX_ACCOUNTS, ANTIALT_MESSAGE,
					XAERO_ENABLED, XAERO_DEFAULT_FAIRPLAY)
			.build();

	private SmpSettings() {
	}
}
