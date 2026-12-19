package com.mejta.mejtaquests.data;

import java.util.Locale;
import java.util.Optional;

/** Reset cadence for a quest. */
public enum QuestCycle {
	DAILY("Daily"),
	WEEKLY("Weekly"),
	CHAIN("Chain");

	private final String displayName;

	QuestCycle(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return displayName;
	}

	public static Optional<QuestCycle> parse(String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		try {
			return Optional.of(valueOf(raw.trim().toUpperCase(Locale.ROOT)));
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}
}
