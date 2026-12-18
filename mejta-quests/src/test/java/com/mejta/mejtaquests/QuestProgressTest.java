package com.mejta.mejtaquests;

import java.util.List;

import com.google.gson.JsonObject;

import org.junit.jupiter.api.Test;

import com.mejta.mejtaquests.data.PlayerQuestData;
import com.mejta.mejtaquests.data.QuestCycle;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestProgressTest {

	@Test
	void miningTargetMatchingSupportsExactAndWildcards() {
		QuestDefinition oreQuest = new QuestDefinition(
				"daily_ores", "Ore Prospector", "Mine ores", QuestCycle.DAILY, QuestType.MINING,
				List.of("*_ore", "minecraft:ancient_debris"), 10,
				"minecraft:iron_pickaxe", "1x Daily Key", "crates give {player} daily 1", "minecraft:diamond", 2);

		assertTrue(oreQuest.matchesTarget("minecraft:deepslate_diamond_ore"));
		assertTrue(oreQuest.matchesTarget("minecraft:iron_ore"));
		assertTrue(oreQuest.matchesTarget("minecraft:ancient_debris"));
		assertTrue(oreQuest.matchesTarget("MINECRAFT:DEEPSLATE_IRON_ORE"));
		assertFalse(oreQuest.matchesTarget("minecraft:stone"));
		assertFalse(oreQuest.matchesTarget("minecraft:diamond_block"));
	}

	@Test
	void biomeMatchingSupportsRegionsUnexploredWildcardAliasAndVanilla() {
		QuestDefinition ruWildcard = new QuestDefinition(
				"daily_ru", "RU Explorer", "Explore RU biomes", QuestCycle.DAILY, QuestType.BIOME_EXPLORE,
				List.of("regions_unexplored:*", "minecraft:cherry_grove"), 3,
				"minecraft:compass", "1x Daily Key", "crates give {player} daily 1", "minecraft:emerald", 3);

		assertTrue(ruWildcard.matchesTarget("regions_unexplored:redwoods"));
		assertTrue(ruWildcard.matchesTarget("regions_unexplored:cherry_hills"));
		assertTrue(ruWildcard.matchesTarget("regions_unexplored:alpha_grove"));
		assertTrue(ruWildcard.matchesTarget("minecraft:cherry_grove"));
		assertFalse(ruWildcard.matchesTarget("minecraft:plains"));

		QuestDefinition ruAlias = new QuestDefinition(
				"weekly_ru_alias", "Unexplored Alias", "Explore RU biomes", QuestCycle.WEEKLY, QuestType.BIOME_EXPLORE,
				List.of("any_regions_unexplored"), 5,
				"minecraft:filled_map", "1x Weekly Key", "crates give {player} weekly 1", "minecraft:diamond", 5);

		assertTrue(ruAlias.matchesTarget("regions_unexplored:autumnal_maple_forest"));
		assertFalse(ruAlias.matchesTarget("minecraft:forest"));
	}

	@Test
	void cookingMatchingSupportsFarmersDelightAndVanillaMeals() {
		QuestDefinition cookQuest = new QuestDefinition(
				"daily_chef", "Campfire Chef", "Cook meals", QuestCycle.DAILY, QuestType.CRAFT_OR_COOK,
				List.of("farmersdelight:*", "minecraft:bread", "minecraft:cooked_beef"), 8,
				"minecraft:cooked_beef", "1x Daily Key", "crates give {player} daily 1", "minecraft:golden_carrot", 6);

		assertTrue(cookQuest.matchesTarget("farmersdelight:roast_chicken"));
		assertTrue(cookQuest.matchesTarget("farmersdelight:beef_stew"));
		assertTrue(cookQuest.matchesTarget("farmersdelight:pasta_with_meatballs"));
		assertTrue(cookQuest.matchesTarget("minecraft:bread"));
		assertTrue(cookQuest.matchesTarget("minecraft:cooked_beef"));
		assertFalse(cookQuest.matchesTarget("minecraft:cobblestone"));
		assertFalse(cookQuest.matchesTarget("minecraft:cooked_chicken"));
	}

	@Test
	void biomeProgressDeduplicatesRepeatedVisits() {
		QuestDefinition explore = new QuestDefinition(
				"daily_explore", "Trailblazer", "Visit 3 biomes", QuestCycle.DAILY, QuestType.BIOME_EXPLORE,
				List.of("regions_unexplored:*", "minecraft:meadow"), 3,
				"minecraft:compass", "1x Daily Key", "crates give {player} daily 1", "minecraft:emerald", 3);

		PlayerQuestData data = PlayerQuestData.empty("Alex", "2026-12-18", "2026-W51");

		var r1 = data.recordUniqueTarget(explore, "regions_unexplored:redwoods");
		assertTrue(r1.changed());
		assertFalse(r1.justCompleted());
		assertEquals(1, r1.after());

		// Visiting the exact same biome again must NOT advance progress
		var r1Dup = r1.data().recordUniqueTarget(explore, "regions_unexplored:redwoods");
		assertFalse(r1Dup.changed());
		assertEquals(1, r1Dup.after());

		var r2 = r1Dup.data().recordUniqueTarget(explore, "regions_unexplored:cherry_hills");
		assertTrue(r2.changed());
		assertEquals(2, r2.after());

		var r3 = r2.data().recordUniqueTarget(explore, "minecraft:meadow");
		assertTrue(r3.changed());
		assertTrue(r3.justCompleted());
		assertEquals(3, r3.after());

		// Further visits after completion do not over-increment
		var r4 = r3.data().recordUniqueTarget(explore, "regions_unexplored:alpha_grove");
		assertFalse(r4.changed());
		assertEquals(3, r4.after());
	}

	@Test
	void countableProgressCapsAtRequiredAndRoundTripsJson() {
		QuestDefinition mine = new QuestDefinition(
				"daily_diamonds", "Diamond Fever", "Mine 6 diamonds", QuestCycle.DAILY, QuestType.MINING,
				List.of("minecraft:diamond_ore", "minecraft:deepslate_diamond_ore"), 6,
				"minecraft:diamond", "1x Daily Key", "crates give {player} daily 1", "minecraft:diamond", 3);

		PlayerQuestData data = PlayerQuestData.empty("Steve", "2026-12-18", "2026-W51");
		var r1 = data.addProgress(mine, 4);
		assertEquals(4, r1.after());
		assertFalse(r1.justCompleted());

		var r2 = r1.data().addProgress(mine, 5);
		assertEquals(6, r2.after());
		assertTrue(r2.justCompleted());

		JsonObject encoded = r2.data().toJson();
		PlayerQuestData decoded = PlayerQuestData.fromJson(encoded, "Steve");
		assertEquals(r2.data(), decoded);

		// Period rollover resets daily progress while keeping weekly progress intact
		PlayerQuestData rolled = decoded.forPeriods("Steve", "2026-12-19", "2026-W51");
		assertEquals(0, rolled.entry(mine).progress());
		assertEquals("2026-12-19", rolled.dailyPeriod());
		assertEquals("2026-W51", rolled.weeklyPeriod());
	}

	@Test
	void questDefinitionRoundTripsJson() {
		QuestDefinition original = new QuestDefinition(
				"weekly_feast", "Master Chef", "Cook 32 meals", QuestCycle.WEEKLY, QuestType.CRAFT_OR_COOK,
				List.of("farmersdelight:*", "minecraft:bread"), 32,
				"minecraft:golden_apple", "1x Weekly Key", "/crates give {player} weekly 1", "minecraft:golden_apple", 4);

		// Leading slash should be stripped cleanly
		assertEquals("crates give {player} weekly 1", original.rewardCommand());
		assertTrue(original.targetsMejtaCrates());

		QuestDefinition roundTripped = QuestDefinition.fromJson(original.toJson()).orElseThrow();
		assertEquals(original, roundTripped);
	}
}
