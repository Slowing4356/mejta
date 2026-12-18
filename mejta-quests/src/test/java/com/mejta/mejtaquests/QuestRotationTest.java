package com.mejta.mejtaquests;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.mejta.mejtaquests.data.QuestCycle;
import com.mejta.mejtaquests.data.QuestDefaults;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestPeriod;
import com.mejta.mejtaquests.data.QuestSelector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestRotationTest {

	@Test
	void dailyKeyResetsAtUtcMidnight() {
		Instant beforeMidnight = Instant.parse("2026-12-18T23:59:59Z");
		Instant atMidnight = Instant.parse("2026-12-19T00:00:00Z");

		assertEquals("2026-12-18", QuestPeriod.dailyKey(beforeMidnight));
		assertEquals("2026-12-19", QuestPeriod.dailyKey(atMidnight));
		assertNotEquals(QuestPeriod.dailyKey(beforeMidnight), QuestPeriod.dailyKey(atMidnight));
	}

	@Test
	void weeklyKeyResetsOnMondayUtc() {
		// 2026-12-20 is Sunday; 2026-12-21 is Monday.
		Instant sundayEnd = Instant.parse("2026-12-20T23:59:59Z");
		Instant mondayStart = Instant.parse("2026-12-21T00:00:00Z");
		Instant sundayEarlier = Instant.parse("2026-12-14T00:00:00Z"); // Monday of the same week as Dec 20

		assertEquals("2026-W51", QuestPeriod.weeklyKey(sundayEarlier));
		assertEquals("2026-W51", QuestPeriod.weeklyKey(sundayEnd));
		assertEquals("2026-W52", QuestPeriod.weeklyKey(mondayStart));
	}

	@Test
	void resetCountdownsComputeCorrectDurations() {
		Instant now = Instant.parse("2026-12-18T18:30:00Z"); // Friday 18:30 UTC
		assertEquals(Duration.ofHours(5).plusMinutes(30), QuestPeriod.timeUntilDailyReset(now));
		assertEquals("5h 30m", QuestPeriod.formatDuration(QuestPeriod.timeUntilDailyReset(now)));

		// Next Monday is 2026-12-21T00:00:00Z -> 2d 5h 30m away
		Duration untilWeekly = QuestPeriod.timeUntilWeeklyReset(now);
		assertEquals(Duration.ofDays(2).plusHours(5).plusMinutes(30), untilWeekly);
		assertEquals("2d 5h", QuestPeriod.formatDuration(untilWeekly));
	}

	@Test
	void deterministicSelectionRepeatsExactlyForSamePeriodAndRotatesAcrossPeriods() {
		List<QuestDefinition> pool = QuestDefaults.defaultPool();

		List<QuestDefinition> day1RunA = QuestSelector.select(pool, QuestCycle.DAILY, "2026-12-18", 3);
		List<QuestDefinition> day1RunB = QuestSelector.select(pool, QuestCycle.DAILY, "2026-12-18", 3);
		assertEquals(3, day1RunA.size());
		assertEquals(day1RunA, day1RunB, "Same UTC day must always produce identical quest selection");
		assertTrue(day1RunA.stream().allMatch(q -> q.cycle() == QuestCycle.DAILY));

		List<QuestDefinition> week1A = QuestSelector.select(pool, QuestCycle.WEEKLY, "2026-W51", 2);
		List<QuestDefinition> week1B = QuestSelector.select(pool, QuestCycle.WEEKLY, "2026-W51", 2);
		assertEquals(2, week1A.size());
		assertEquals(week1A, week1B, "Same ISO week must always produce identical quest selection");
		assertTrue(week1A.stream().allMatch(q -> q.cycle() == QuestCycle.WEEKLY));

		// Across several consecutive days, selection should not stay frozen on the exact same list.
		boolean sawDifferent = false;
		for (int d = 19; d <= 28; d++) {
			List<QuestDefinition> other = QuestSelector.select(pool, QuestCycle.DAILY, "2026-12-" + d, 3);
			if (!other.equals(day1RunA)) {
				sawDifferent = true;
				break;
			}
		}
		assertTrue(sawDifferent, "Daily selection should rotate across different dates");
	}

	@Test
	void selectionCapsAtAvailablePoolSize() {
		List<QuestDefinition> pool = QuestDefaults.defaultPool();
		long weeklyPoolSize = pool.stream().filter(q -> q.cycle() == QuestCycle.WEEKLY).count();

		List<QuestDefinition> selected = QuestSelector.select(pool, QuestCycle.WEEKLY, "2026-W51", 99);
		assertEquals(weeklyPoolSize, selected.size());
	}
}
