package com.mejta.mejtaquests.data;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.Objects;

/**
 * UTC period keys and reset countdowns for daily (UTC midnight) and weekly (Monday 00:00 UTC) quests.
 */
public final class QuestPeriod {
	private QuestPeriod() {
	}

	/** ISO UTC date, e.g. {@code 2026-12-18}. Resets at 00:00 UTC. */
	public static String dailyKey(Instant now) {
		Objects.requireNonNull(now, "now");
		return LocalDate.ofInstant(now, ZoneOffset.UTC).toString();
	}

	/** ISO week-based year and week, e.g. {@code 2026-W51}. Resets every Monday at 00:00 UTC. */
	public static String weeklyKey(Instant now) {
		Objects.requireNonNull(now, "now");
		LocalDate date = LocalDate.ofInstant(now, ZoneOffset.UTC);
		int weekYear = date.get(IsoFields.WEEK_BASED_YEAR);
		int week = date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
		return String.format("%04d-W%02d", weekYear, week);
	}

	public static String periodKey(QuestCycle cycle, Instant now) {
		return switch (cycle) {
			case DAILY -> dailyKey(now);
			case WEEKLY -> weeklyKey(now);
			case CHAIN -> "chain";
		};
	}

	/** Duration until next 00:00 UTC. */
	public static Duration timeUntilDailyReset(Instant now) {
		Objects.requireNonNull(now, "now");
		LocalDate tomorrow = LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(1);
		Instant reset = tomorrow.atStartOfDay(ZoneOffset.UTC).toInstant();
		Duration diff = Duration.between(now, reset);
		return diff.isNegative() ? Duration.ZERO : diff;
	}

	/** Duration until next Monday 00:00 UTC. */
	public static Duration timeUntilWeeklyReset(Instant now) {
		Objects.requireNonNull(now, "now");
		LocalDate nextMonday = LocalDate.ofInstant(now, ZoneOffset.UTC).with(TemporalAdjusters.next(DayOfWeek.MONDAY));
		Instant reset = nextMonday.atStartOfDay(ZoneOffset.UTC).toInstant();
		Duration diff = Duration.between(now, reset);
		return diff.isNegative() ? Duration.ZERO : diff;
	}

	/** Compact human-readable countdown, e.g. {@code 3d 5h}, {@code 4h 12m}, or {@code 18m}. */
	public static String formatDuration(Duration duration) {
		long totalMinutes = Math.max(0L, duration.toMinutes());
		long days = totalMinutes / (24L * 60L);
		long hours = (totalMinutes % (24L * 60L)) / 60L;
		long minutes = totalMinutes % 60L;
		if (days > 0) {
			return days + "d " + hours + "h";
		}
		if (hours > 0) {
			return hours + "h " + minutes + "m";
		}
		if (minutes > 0) {
			return minutes + "m";
		}
		return "<1m";
	}
}
