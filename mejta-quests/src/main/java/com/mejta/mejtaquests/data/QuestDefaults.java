package com.mejta.mejtaquests.data;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

/**
 * Default quest pool written into {@code config/mejta/mejtaquests.json} on first run.
 *
 * <p>Covers mining, exploring biomes (Regions Unexplored + vanilla fallbacks), cooking/crafting meals
 * (Farmer's Delight + vanilla foods), and hunting mobs. Rewards invoke MejtaCrates keys by default
 * ({@code crates give {player} daily|weekly 1}), falling back to vanilla items if MejtaCrates is not active.
 */
public final class QuestDefaults {
	private QuestDefaults() {
	}

	public static List<QuestDefinition> defaultPool() {
		return List.of(
				// ---- Daily quests ----
				new QuestDefinition(
						"daily_mine_ores",
						"Ore Prospector",
						"Mine 24 ore blocks or ancient debris underground.",
						QuestCycle.DAILY,
						QuestType.MINING,
						List.of("*_ore", "minecraft:ancient_debris"),
						24,
						"minecraft:iron_pickaxe",
						"1x Daily Crate Key",
						"crates give {player} daily 1",
						"minecraft:diamond",
						3),
				new QuestDefinition(
						"daily_mine_diamonds",
						"Diamond Fever",
						"Mine 6 diamond ore blocks.",
						QuestCycle.DAILY,
						QuestType.MINING,
						List.of("minecraft:diamond_ore", "minecraft:deepslate_diamond_ore"),
						6,
						"minecraft:diamond",
						"1x Daily Crate Key",
						"crates give {player} daily 1",
						"minecraft:diamond",
						3),
				new QuestDefinition(
						"daily_mine_stone",
						"Deep Delver",
						"Break 128 stone, deepslate, or cobblestone blocks.",
						QuestCycle.DAILY,
						QuestType.MINING,
						List.of("minecraft:stone", "minecraft:deepslate", "minecraft:cobblestone"),
						128,
						"minecraft:deepslate",
						"1x Daily Crate Key",
						"crates give {player} daily 1",
						"minecraft:iron_ingot",
						12),
				new QuestDefinition(
						"daily_explore_biomes",
						"Trailblazer",
						"Explore 3 distinct biomes (Regions Unexplored or vanilla).",
						QuestCycle.DAILY,
						QuestType.BIOME_EXPLORE,
						List.of(
								"regions_unexplored:*",
								"minecraft:cherry_grove",
								"minecraft:meadow",
								"minecraft:flower_forest",
								"minecraft:bamboo_jungle",
								"minecraft:taiga",
								"minecraft:snowy_taiga",
								"minecraft:savanna",
								"minecraft:desert",
								"minecraft:badlands",
								"minecraft:swamp",
								"minecraft:mangrove_swamp",
								"minecraft:dark_forest",
								"minecraft:plains",
								"minecraft:forest"),
						3,
						"minecraft:compass",
						"1x Daily Crate Key",
						"crates give {player} daily 1",
						"minecraft:emerald",
						5),
				new QuestDefinition(
						"daily_cook_meals",
						"Campfire Chef",
						"Cook or craft 8 Farmer's Delight meals or vanilla foods.",
						QuestCycle.DAILY,
						QuestType.CRAFT_OR_COOK,
						List.of(
								"farmersdelight:*",
								"minecraft:bread",
								"minecraft:cooked_beef",
								"minecraft:cooked_porkchop",
								"minecraft:cooked_chicken",
								"minecraft:cooked_mutton",
								"minecraft:cooked_salmon",
								"minecraft:cooked_cod",
								"minecraft:baked_potato",
								"minecraft:pumpkin_pie",
								"minecraft:mushroom_stew",
								"minecraft:rabbit_stew",
								"minecraft:cake"),
						8,
						"minecraft:cooked_beef",
						"1x Daily Crate Key",
						"crates give {player} daily 1",
						"minecraft:golden_carrot",
						8),
				new QuestDefinition(
						"daily_hunt_mobs",
						"Night Watch",
						"Defeat 15 hostile mobs after dark.",
						QuestCycle.DAILY,
						QuestType.MOB_KILL,
						List.of(
								"minecraft:zombie",
								"minecraft:skeleton",
								"minecraft:creeper",
								"minecraft:spider",
								"minecraft:drowned",
								"minecraft:husk",
								"minecraft:stray",
								"minecraft:pillager"),
						15,
						"minecraft:iron_sword",
						"1x Daily Crate Key",
						"crates give {player} daily 1",
						"minecraft:experience_bottle",
						8),

				// ---- Weekly quests ----
				new QuestDefinition(
						"weekly_mine_rares",
						"Deep Vein Hunter",
						"Mine 20 diamond, emerald, or ancient debris ores.",
						QuestCycle.WEEKLY,
						QuestType.MINING,
						List.of(
								"minecraft:ancient_debris",
								"minecraft:diamond_ore",
								"minecraft:deepslate_diamond_ore",
								"minecraft:emerald_ore",
								"minecraft:deepslate_emerald_ore"),
						20,
						"minecraft:netherite_scrap",
						"1x Weekly Crate Key",
						"crates give {player} weekly 1",
						"minecraft:netherite_scrap",
						2),
				new QuestDefinition(
						"weekly_explore_world",
						"Grand Cartographer",
						"Discover 8 distinct biomes across the world (including Regions Unexplored).",
						QuestCycle.WEEKLY,
						QuestType.BIOME_EXPLORE,
						List.of(
								"any_regions_unexplored",
								"regions_unexplored:redwoods",
								"regions_unexplored:cherry_hills",
								"regions_unexplored:alpha_grove",
								"any"),
						8,
						"minecraft:filled_map",
						"1x Weekly Crate Key",
						"crates give {player} weekly 1",
						"minecraft:diamond",
						8),
				new QuestDefinition(
						"weekly_feast_chef",
						"Master Chef",
						"Prepare 32 Farmer's Delight meals or hearty vanilla foods.",
						QuestCycle.WEEKLY,
						QuestType.CRAFT_OR_COOK,
						List.of(
								"farmersdelight:roast_chicken",
								"farmersdelight:beef_stew",
								"farmersdelight:pasta_with_meatballs",
								"farmersdelight:*",
								"minecraft:golden_carrot",
								"minecraft:golden_apple",
								"minecraft:pumpkin_pie",
								"minecraft:cake",
								"minecraft:cooked_beef",
								"minecraft:bread"),
						32,
						"minecraft:golden_apple",
						"1x Weekly Crate Key",
						"crates give {player} weekly 1",
						"minecraft:golden_apple",
						4),
				new QuestDefinition(
						"weekly_monster_slayer",
						"Monster Slayer",
						"Defeat 60 dangerous mobs across the Overworld and Nether.",
						QuestCycle.WEEKLY,
						QuestType.MOB_KILL,
						List.of(
								"minecraft:enderman",
								"minecraft:blaze",
								"minecraft:wither_skeleton",
								"minecraft:witch",
								"minecraft:phantom",
								"minecraft:zombie",
								"minecraft:skeleton",
								"minecraft:creeper"),
						60,
						"minecraft:diamond_sword",
						"1x Weekly Crate Key",
						"crates give {player} weekly 1",
						"minecraft:diamond",
						6));
	}

	public static JsonElement defaultPoolJson() {
		JsonArray array = new JsonArray();
		for (QuestDefinition quest : defaultPool()) {
			array.add(quest.toJson());
		}
		return array;
	}
}
