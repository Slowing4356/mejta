package com.mejta.mejtamarket.price;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class BasePricesTest {
	private static BigDecimal price(String id, boolean block, boolean food, boolean armor, boolean tool, boolean weapon, int stack,
			String rarity) {
		return BasePrices.wholeUnits(new BasePrices.Facts(id, stack, block, food, armor, tool, weapon, rarity));
	}

	private static BigDecimal plain(String id) {
		return price(id, false, false, false, false, false, 64, "COMMON");
	}

	@Test
	void commonMaterialsMatchThePriceListAnchors() {
		assertEquals(0, new BigDecimal("100").compareTo(plain("minecraft:diamond")));
		assertEquals(0, new BigDecimal("100").compareTo(price("minecraft:diamond_ore", true, false, false, false, false, 64, "COMMON")));
		assertEquals(0, new BigDecimal("40").compareTo(plain("minecraft:emerald")));
		assertEquals(0, new BigDecimal("20").compareTo(plain("minecraft:gold_ingot")));
		assertEquals(0, new BigDecimal("12").compareTo(plain("minecraft:iron_ingot")));
		assertEquals(0, new BigDecimal("4").compareTo(plain("minecraft:copper_ingot")));
		assertEquals(0, new BigDecimal("4").compareTo(plain("minecraft:coal")));
	}

	@Test
	void blocksToolsAndArmorScaleFromTheirMaterial() {
		assertEquals(0, new BigDecimal("108").compareTo(price("minecraft:iron_block", true, false, false, false, false, 64, "COMMON")));
		assertEquals(0, new BigDecimal("900").compareTo(price("minecraft:diamond_block", true, false, false, false, false, 64, "COMMON")));
		assertEquals(0, new BigDecimal("302").compareTo(price("minecraft:diamond_pickaxe", false, false, false, true, false, 1, "COMMON")));
		assertEquals(0, new BigDecimal("84").compareTo(price("minecraft:iron_chestplate", false, false, true, false, false, 1, "COMMON")));
		assertEquals(0, new BigDecimal("32").compareTo(price("minecraft:iron_sword", false, false, false, true, true, 1, "COMMON")));
	}

	@Test
	void foodWoodAndRareItemsHaveSensiblePrices() {
		assertEquals(0, new BigDecimal("2").compareTo(price("minecraft:oak_log", true, false, false, false, false, 64, "COMMON")));
		assertEquals(0, new BigDecimal("5").compareTo(price("minecraft:cooked_beef", false, true, false, false, false, 64, "COMMON")));
		assertEquals(0, new BigDecimal("600").compareTo(plain("minecraft:elytra")));
		assertEquals(0, new BigDecimal("50").compareTo(plain("minecraft:golden_apple")));
		assertEquals(0, new BigDecimal("400").compareTo(plain("minecraft:netherite_ingot")));
		assertEquals(0, new BigDecimal("40").compareTo(plain("minecraft:netherite_scrap")));
	}

	@Test
	void unknownAndModdedItemsStillGetAPrice() {
		BigDecimal common = price("mymod:weird_thing", false, false, false, false, false, 64, "COMMON");
		BigDecimal rare = price("mymod:weird_thing", false, false, false, false, false, 64, "RARE");
		BigDecimal unique = price("mymod:weird_thing", false, false, false, false, false, 1, "RARE");
		assertTrue(common.signum() > 0);
		assertTrue(rare.compareTo(common) > 0);
		assertTrue(unique.compareTo(rare) > 0);
	}
}
