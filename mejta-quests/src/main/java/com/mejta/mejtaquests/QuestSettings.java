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

	public static final ConfigSpec SPEC = ConfigSpec.builder(1)
			.add(ENABLED, DAILY_COUNT, WEEKLY_COUNT, NOTIFY_COMPLETION, AUDIT_CLAIMS)
			.rawSection(QUESTS_SECTION, QuestDefaults::defaultPoolJson)
			.build();

	private QuestSettings() {
	}
}
