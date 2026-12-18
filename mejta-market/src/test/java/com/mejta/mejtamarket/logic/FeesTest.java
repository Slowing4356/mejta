package com.mejta.mejtamarket.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtacore.ranks.Ranks;

class FeesTest {
	@Test
	void percentagesRoundHalfUpAndNeverExceedTheAmount() {
		assertEquals(25, Fees.percentOf(5000, 0.5));
		assertEquals(150, Fees.percentOf(5000, 3.0));
		assertEquals(4850, Fees.proceeds(5000, 3.0));
		assertEquals(250, Fees.percentOf(5000, 5.0));
		assertEquals(1, Fees.percentOf(10, 5.0));
		assertEquals(0, Fees.percentOf(9, 5.0));
		assertEquals(4750, Fees.proceeds(5000, 5.0));
		assertEquals(0, Fees.proceeds(10, 100.0));
		assertEquals(-1, Fees.total(Long.MAX_VALUE, 2));
	}

	@Test
	void rankFeeScalingPicksLowestAllowedRate() {
		Rank free = new Rank("free", "Free", "", "#AAAAAA", 0, null, List.of(
				"mejtamarket.fees.sales_tax.3.0", "mejtamarket.fees.listing.0.5"));
		Rank plus = new Rank("plus", "Plus", "", "#55FFFF", 20, "free", List.of(
				"mejtamarket.fees.sales_tax.2.0", "mejtamarket.fees.listing.0.25"));
		Rank nitro = new Rank("nitro", "Nitro", "", "#FF73FA", 30, "plus", List.of(
				"mejtamarket.fees.sales_tax.1.0", "mejtamarket.fees.sales_tax.0.0", "mejtamarket.fees.listing.0.0"));
		Ranks.get().loadRanks(List.of(free, plus, nitro), "free");

		// Default (free) rank -> 3.0% tax, 0.5% listing fee
		UUID unknown = UUID.randomUUID();
		assertEquals(3.0, Fees.salesTaxPercent(unknown, 3.0));
		assertEquals(0.5, Fees.listingFeePercent(unknown, 0.5));
		assertEquals(0.0, Fees.clampPercent(-5.0, 0.0, 50.0));
		assertEquals(50.0, Fees.clampPercent(80.0, 0.0, 50.0));

		// Check inheritance resolution directly via Ranks.get()
		assertEquals(2.0, com.mejta.mejtacore.permissions.Permissions.resolveDouble(
				Ranks.get().inheritanceChain(plus), Fees.SALES_TAX_NODE, false).orElse(3.0));
		assertEquals(0.25, com.mejta.mejtacore.permissions.Permissions.resolveDouble(
				Ranks.get().inheritanceChain(plus), Fees.LISTING_FEE_NODE, false).orElse(0.5));
		assertEquals(0.0, com.mejta.mejtacore.permissions.Permissions.resolveDouble(
				Ranks.get().inheritanceChain(nitro), Fees.SALES_TAX_NODE, false).orElse(3.0));
	}

	@Test
	void categoriesAndSearch() {
		assertEquals(Categories.Category.ORES, Categories.of(new Categories.ItemFacts("minecraft:iron_ingot", false, false, false, false)));
		assertEquals(Categories.Category.BLOCKS, Categories.of(new Categories.ItemFacts("minecraft:iron_door", true, false, false, false)));
		assertEquals(Categories.Category.TOOLS, Categories.of(new Categories.ItemFacts("minecraft:iron_pickaxe", false, false, false, true)));
		assertEquals(Categories.Category.FOOD_AND_COOKING, Categories.of(new Categories.ItemFacts("minecraft:golden_carrot", false, true, false, false)));
		assertEquals(Categories.Category.FOOD_AND_COOKING, Categories.of(new Categories.ItemFacts("minecraft:wheat", false, false, false, false)));
		assertEquals(Categories.Category.FOOD_AND_COOKING, Categories.of(new Categories.ItemFacts("farmersdelight:bacon_and_eggs", false, true, false, false)));
		assertEquals(Categories.Category.FOOD_AND_COOKING, Categories.of(new Categories.ItemFacts("farmersdelight:cooking_pot", true, false, false, false)));
		assertEquals(Categories.Category.FARMING, Categories.of(new Categories.ItemFacts("minecraft:wheat_seeds", false, false, false, false)));
		assertEquals(Categories.Category.DECOR, Categories.of(new Categories.ItemFacts("mcwbridges:oak_log_bridge_middle", true, false, false, false)));
		assertEquals(Categories.Category.DECOR, Categories.of(new Categories.ItemFacts("mcwlights:golden_lantern", true, false, false, false)));
		assertEquals(Categories.Category.DECOR, Categories.of(new Categories.ItemFacts("minecraft:lantern", true, false, false, false)));
		assertEquals(Categories.Category.OTHER, Categories.of(new Categories.ItemFacts("minecraft:pig_spawn_egg", false, false, false, false)));
		assertTrue(Search.matches("iron pick", "minecraft:iron_pickaxe", "Iron Pickaxe", "Steve"));
		assertFalse(Search.matches("diamond", "minecraft:iron_pickaxe", "Iron Pickaxe", "Steve"));
	}
}
