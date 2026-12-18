package com.mejta.mejtaqol.cosmetic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class CondenseRecipesTest {
	@Test
	void recipesHaveUniqueInputsAndValidRatios() {
		Set<String> inputs = new HashSet<>();
		for (CondenseRecipes.Recipe r : CondenseRecipes.ALL) {
			assertTrue(inputs.add(r.inputId()), "duplicate input: " + r.inputId());
			assertTrue(r.inputId().startsWith("minecraft:"), r.inputId());
			assertTrue(r.outputId().startsWith("minecraft:"), r.outputId());
			assertTrue(r.ratio() == 4 || r.ratio() == 9, "unexpected ratio for " + r.inputId() + ": " + r.ratio());
			assertTrue(CondenseRecipes.forInput(r.inputId()).isPresent());
		}
		assertTrue(CondenseRecipes.ALL.size() >= 24);
	}

	@Test
	void plansNineAndFourToOneConversionsWithRemainder() {
		Map<String, Integer> inv = Map.of(
				"minecraft:iron_ingot", 20,      // -> 2 iron_block (18 consumed, 2 left)
				"minecraft:diamond", 8,          // -> 0 (not enough)
				"minecraft:amethyst_shard", 11,  // -> 2 amethyst_block (8 consumed, 3 left)
				"minecraft:snowball", 16,        // -> 4 snow_block (16 consumed)
				"minecraft:dirt", 64             // -> ignored
		);
		CondenseRecipes.Summary summary = CondenseRecipes.plan(inv);
		assertEquals(3, summary.conversions().size());
		assertEquals(18 + 8 + 16, summary.totalItemsConsumed());
		assertEquals(2 + 2 + 4, summary.totalBlocksProduced());
	}

	@Test
	void emptyOrInsufficientInventoryProducesNothing() {
		CondenseRecipes.Summary empty = CondenseRecipes.plan(Map.of());
		assertEquals(0, empty.totalItemsConsumed());
		assertEquals(0, empty.totalBlocksProduced());
		assertTrue(empty.conversions().isEmpty());

		CondenseRecipes.Summary small = CondenseRecipes.plan(Map.of(
				"minecraft:coal", 8,
				"minecraft:quartz", 3));
		assertEquals(0, small.totalBlocksProduced());
	}
}
