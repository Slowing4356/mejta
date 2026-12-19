package com.mejta.mejtaquests.data;

import java.util.Locale;
import java.util.Optional;

/** Objective category tracked for a quest. */
public enum QuestType {
	MINING("Mining"),
	BIOME_EXPLORE("Exploration"),
	CRAFT_OR_COOK("Cooking & Crafting"),
	MOB_KILL("Hunting"),
	FISH_CAUGHT("Fishing"),
	SMELTING("Smelting"),
	BLOCK_PLACE("Block Placing"),
	BREED_TAME("Breeding & Taming"),
	VILLAGER_TRADE("Villager Trading"),
	ENCHANT_BREW("Enchanting & Brewing"),
	TRAVEL_DISTANCE("Travel"),
	BOSS_KILL("Boss Kills"),
	CRATE_OPEN("Crate Openings"),
	MARKET_SALE("Market Sales");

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
