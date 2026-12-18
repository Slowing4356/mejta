package com.mejta.mejtaquests.data;

import java.util.Locale;
import java.util.Optional;

/** Objective category tracked for a quest. */
public enum QuestType {
	MINING("Mining"),
	BIOME_EXPLORE("Exploration"),
	CRAFT_OR_COOK("Cooking & Crafting"),
	MOB_KILL("Hunting"),
	FISH_CAUGHT("Fishing");

	private final String displayName;

	QuestType(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return displayName;
	}

	public static Optional<QuestType> parse(String raw) {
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
