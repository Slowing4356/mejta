package com.mejta.mejtaqol.cosmetic;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Pure 9x and 4x material-to-block compression recipes for {@code /condense}.
 * Kept free of Minecraft registry bootstrapping so unit tests can exercise it directly.
 */
public final class CondenseRecipes {
	public record Recipe(String inputId, String outputId, int ratio) {
	}

	public record Conversion(Recipe recipe, int itemsConsumed, int blocksProduced) {
	}

	public record Summary(List<Conversion> conversions, int totalItemsConsumed, int totalBlocksProduced) {
	}

	public static final List<Recipe> ALL = List.of(
			// 9x storage block recipes
			new Recipe("minecraft:iron_ingot", "minecraft:iron_block", 9),
			new Recipe("minecraft:gold_ingot", "minecraft:gold_block", 9),
			new Recipe("minecraft:copper_ingot", "minecraft:copper_block", 9),
			new Recipe("minecraft:netherite_ingot", "minecraft:netherite_block", 9),
			new Recipe("minecraft:coal", "minecraft:coal_block", 9),
			new Recipe("minecraft:diamond", "minecraft:diamond_block", 9),
			new Recipe("minecraft:emerald", "minecraft:emerald_block", 9),
			new Recipe("minecraft:lapis_lazuli", "minecraft:lapis_block", 9),
			new Recipe("minecraft:redstone", "minecraft:redstone_block", 9),
			new Recipe("minecraft:raw_iron", "minecraft:raw_iron_block", 9),
			new Recipe("minecraft:raw_gold", "minecraft:raw_gold_block", 9),
			new Recipe("minecraft:raw_copper", "minecraft:raw_copper_block", 9),
			new Recipe("minecraft:wheat", "minecraft:hay_block", 9),
			new Recipe("minecraft:slime_ball", "minecraft:slime_block", 9),
			new Recipe("minecraft:bone_meal", "minecraft:bone_block", 9),
			new Recipe("minecraft:dried_kelp", "minecraft:dried_kelp_block", 9),
			new Recipe("minecraft:resin_clump", "minecraft:resin_block", 9),
			// 4x storage block recipes
			new Recipe("minecraft:amethyst_shard", "minecraft:amethyst_block", 4),
			new Recipe("minecraft:glowstone_dust", "minecraft:glowstone", 4),
			new Recipe("minecraft:quartz", "minecraft:quartz_block", 4),
			new Recipe("minecraft:brick", "minecraft:bricks", 4),
			new Recipe("minecraft:nether_brick", "minecraft:nether_bricks", 4),
			new Recipe("minecraft:clay_ball", "minecraft:clay", 4),
			new Recipe("minecraft:snowball", "minecraft:snow_block", 4),
			new Recipe("minecraft:resin_brick", "minecraft:resin_bricks", 4));

	private static final Map<String, Recipe> BY_INPUT;

	static {
		Map<String, Recipe> index = new LinkedHashMap<>();
		for (Recipe r : ALL) {
			index.put(r.inputId(), r);
		}
		BY_INPUT = Map.copyOf(index);
	}

	private CondenseRecipes() {
	}

	public static Optional<Recipe> forInput(String itemId) {
		return Optional.ofNullable(BY_INPUT.get(itemId));
	}

	/**
	 * Plans all condensations possible from {@code availableCounts} (item ID -> total count in inventory).
	 */
	public static Summary plan(Map<String, Integer> availableCounts) {
		List<Conversion> conversions = new ArrayList<>();
		int totalItems = 0;
		int totalBlocks = 0;
		for (Recipe recipe : ALL) {
			int count = availableCounts.getOrDefault(recipe.inputId(), 0);
			if (count < recipe.ratio()) {
				continue;
			}
			int blocks = count / recipe.ratio();
			int consumed = blocks * recipe.ratio();
			conversions.add(new Conversion(recipe, consumed, blocks));
			totalItems += consumed;
			totalBlocks += blocks;
		}
		return new Summary(List.copyOf(conversions), totalItems, totalBlocks);
	}
}
