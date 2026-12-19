package com.mejta.mejtaquests;

import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtaquests.data.QuestDefaults;

/**
 * MejtaQuests' settings, stored in {@code config/mejta/mejtaquests.json}.
 * The configurable quest pool lives in the structured {@code "quests"} raw JSON section.
 */
public final class QuestSettings {
	public static final String QUESTS_SECTION = "quests";

	public static final Setting<Boolean> ENABLED = Setting.bool("enabled", true)
			.describedAs("Track daily and weekly quest progress and allow players to claim rewards");

	public static final Setting<Integer> DAILY_COUNT = Setting.integer("quests.daily_count", 3, 1, 9)
			.describedAs("Number of active daily quests rotated deterministically each UTC day");

	public static final Setting<Integer> WEEKLY_COUNT = Setting.integer("quests.weekly_count", 2, 1, 9)
			.describedAs("Number of active weekly quests rotated deterministically each ISO week (Monday UTC)");

	public static final Setting<Boolean> NOTIFY_COMPLETION = Setting.bool("notify.completion", true)
			.describedAs("Notify players in chat when they complete a quest and can claim its reward");

	public static final Setting<Boolean> AUDIT_CLAIMS = Setting.bool("audit.claims", true)
			.describedAs("Record every quest reward claim in MejtaCore's shared audit log");

	// ---- Difficulty tier crates & coin bonuses ----

	public static final Setting<String> REWARD_EASY_CRATE = Setting.string("reward.easy_crate", "common")
			.describedAs("Default MejtaCrates crate ID awarded for EASY quests when reward_crate is blank");

	public static final Setting<String> REWARD_MEDIUM_CRATE = Setting.string("reward.medium_crate", "adventurer")
			.describedAs("Default MejtaCrates crate ID awarded for MEDIUM quests when reward_crate is blank");

	public static final Setting<String> REWARD_HARD_CRATE = Setting.string("reward.hard_crate", "explorer")
			.describedAs("Default MejtaCrates crate ID awarded for HARD quests when reward_crate is blank");

	public static final Setting<Integer> REWARD_COIN_BONUS_EASY = Setting.integer("reward.coin_bonus_easy", 50, 0, 1_000_000)
			.describedAs("Bonus coins deposited via MejtaEconomy when claiming an EASY quest (0 = off)");

	public static final Setting<Integer> REWARD_COIN_BONUS_MEDIUM = Setting.integer("reward.coin_bonus_medium", 150, 0, 1_000_000)
			.describedAs("Bonus coins deposited via MejtaEconomy when claiming a MEDIUM quest (0 = off)");

	public static final Setting<Integer> REWARD_COIN_BONUS_HARD = Setting.integer("reward.coin_bonus_hard", 300, 0, 1_000_000)
			.describedAs("Bonus coins deposited via MejtaEconomy when claiming a HARD quest (0 = off)");

	// ---- Daily streak bonuses ----

	public static final Setting<String> STREAK_DAY3_CRATE = Setting.string("streak.day3_crate", "explorer")
			.describedAs("Bonus MejtaCrates crate key awarded on reaching a 3-day daily completion streak");

	public static final Setting<String> STREAK_DAY7_CRATE = Setting.string("streak.day7_crate", "mythic")
			.describedAs("Bonus MejtaCrates crate key awarded on reaching a 7-day daily completion streak (and every 7 days)");

	// ---- Party / co-op weekly community goal ----

	public static final Setting<Boolean> COMMUNITY_ENABLED = Setting.bool("community.enabled", true)
			.describedAs("Enable the server-wide weekly co-op Community Goal");

	public static final Setting<Boolean> COMMUNITY_BOSSBAR = Setting.bool("community.bossbar", true)
			.describedAs("Show live weekly Community Goal progress on a server-wide boss bar");

	public static final Setting<Integer> COMMUNITY_VOTE_MINUTES = Setting.integer("community.vote_minutes", 5, 1, 60)
			.describedAs("Minutes players have to vote in chat for the next community event (5 event options)");
	public static final Setting<Integer> COMMUNITY_EVENT_MINUTES = Setting.integer("community.event_minutes", 40, 1, 180)
			.describedAs("Minutes a chosen community event stays active before expiring");
	public static final Setting<Integer> COMMUNITY_COOLDOWN_MINUTES = Setting.integer("community.cooldown_minutes", 15, 0, 1440)
			.describedAs("Minutes after an event ends before the next vote begins");
	public static final Setting<Integer> COMMUNITY_MONEY_POOL = Setting.integer("community.money_pool", 500, 0, 100_000_000)
			.describedAs("Whole coins shared by contributors in proportion to their work when a community event completes (0 = off)");
	public static final Setting<Integer> COMMUNITY_MIN_CONTRIBUTION_PERCENT = Setting.integer("community.min_contribution_percent", 25, 0, 100)
			.describedAs("Minimum share of the community event's total work (%) a player must contribute to receive keys or coins");

	public static final Setting<String> COMMUNITY_REWARD_COMMAND = Setting.string("community.reward_command", "crates give {player} {crate} 1")
			.describedAs("Console command run for each of the top 3 contributors on community event completion ({player}, {crate} = community.reward_crate)");

	public static final Setting<String> COMMUNITY_REWARD_CRATE = Setting.string("community.reward_crate", "heroic")
			.describedAs("Crate ID given to the top 3 eligible contributors of a completed community event");

	public static final ConfigSpec SPEC = ConfigSpec.builder(3)
			.add(
					ENABLED, DAILY_COUNT, WEEKLY_COUNT, NOTIFY_COMPLETION, AUDIT_CLAIMS,
					REWARD_EASY_CRATE, REWARD_MEDIUM_CRATE, REWARD_HARD_CRATE,
					REWARD_COIN_BONUS_EASY, REWARD_COIN_BONUS_MEDIUM, REWARD_COIN_BONUS_HARD,
					STREAK_DAY3_CRATE, STREAK_DAY7_CRATE,
					COMMUNITY_ENABLED, COMMUNITY_BOSSBAR, COMMUNITY_VOTE_MINUTES, COMMUNITY_EVENT_MINUTES,
					COMMUNITY_COOLDOWN_MINUTES, COMMUNITY_MONEY_POOL, COMMUNITY_MIN_CONTRIBUTION_PERCENT,
					COMMUNITY_REWARD_COMMAND, COMMUNITY_REWARD_CRATE)
			.rawSection(QUESTS_SECTION, QuestDefaults::defaultPoolJson)
			.migration(1, data -> {
				if (data.get("reward.easy_crate").filter("explorer"::equals).isPresent()) {
					data.set("reward.easy_crate", "common");
				}
				if (data.get("reward.medium_crate").filter("heroic"::equals).isPresent()) {
					data.set("reward.medium_crate", "adventurer");
				}
				if (data.get("reward.hard_crate").filter("mythic"::equals).isPresent()) {
					data.set("reward.hard_crate", "explorer");
				}
			})
			.migration(2, data -> {
				if (data.get("community.money_pool").filter(v -> v instanceof Number n && n.longValue() == 1000L).isPresent()) {
					data.set("community.money_pool", 500);
				}
				if (data.get("community.reward_crate").filter("mythic"::equals).isPresent()) {
					data.set("community.reward_crate", "heroic");
				}
			})
			.build();

	private QuestSettings() {
	}
}
