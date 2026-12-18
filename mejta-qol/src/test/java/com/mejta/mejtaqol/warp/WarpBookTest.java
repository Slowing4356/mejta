package com.mejta.mejtaqol.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

import com.mejta.mejtaqol.location.Location;

class WarpBookTest {
	static final Location SPAWN = new Location("minecraft:overworld", 0, 70, 0, 0, 0);

	@Test
	void setGetDeleteAndRoundTrip() {
		WarpBook book = new WarpBook();
		assertTrue(book.set("Shop", SPAWN, "minecraft:emerald", "Admin"));
		assertTrue(book.set("arena", SPAWN, "", null));
		assertFalse(book.set("bad name", SPAWN, null, null));
		assertEquals("minecraft:emerald", book.get("SHOP").orElseThrow().icon());
		assertEquals(WarpBook.DEFAULT_ICON, book.get("arena").orElseThrow().icon());
		assertEquals("", book.get("arena").orElseThrow().creator());

		WarpBook copy = WarpBook.fromJson(book.toJson());
		assertEquals(book.all(), copy.all());
		assertTrue(copy.delete("shop"));
		assertEquals(1, copy.size());
	}

	@Test
	void readsOldOrDamagedFiles() {
		WarpBook book = WarpBook.fromJson(JsonParser.parseString("""
				{"warps": {"a": {"dimension": "minecraft:overworld", "x": 1, "y": 2, "z": 3},
				           "b": {"dimension": "minecraft:overworld", "x": 1, "y": 2, "z": 3, "icon": {"x": 1}},
				           "c": {"x": 1}}}""").getAsJsonObject());
		assertEquals(2, book.size());
		assertEquals(WarpBook.DEFAULT_ICON, book.get("a").orElseThrow().icon());
		assertEquals(WarpBook.DEFAULT_ICON, book.get("b").orElseThrow().icon());
		assertEquals(WarpBook.DEFAULT_CATEGORY, book.get("a").orElseThrow().category());
		assertEquals(WarpBook.DEFAULT_CATEGORY, book.get("b").orElseThrow().category());
	}

	@Test
	void categoriesPersistAndFilterCleanly() {
		WarpBook book = new WarpBook();
		assertTrue(book.set("hub", SPAWN, "minecraft:beacon", "Admin", "spawn"));
		assertTrue(book.set("ironfarm", SPAWN, "minecraft:iron_ingot", "Admin", "FARMS"));
		assertTrue(book.set("cherry", SPAWN, "minecraft:cherry_sapling", "Admin", "biomes"));
		assertTrue(book.set("winter", SPAWN, "minecraft:snowball", "Admin", "holidays"));
		assertTrue(book.set("misc", SPAWN, null, null, null));
		assertFalse(book.set("badcat", SPAWN, null, null, "unknown"));

		assertEquals("farms", book.get("ironfarm").orElseThrow().category());
		assertEquals(WarpBook.DEFAULT_CATEGORY, book.get("misc").orElseThrow().category());
		assertEquals(5, book.byCategory("all").size());
		assertEquals(1, book.byCategory("spawn").size());
		assertEquals(1, book.byCategory("farms").size());
		assertEquals(1, book.byCategory("biomes").size());
		assertEquals(1, book.byCategory("holidays").size());
		assertEquals("cherry", book.byCategory("BIOMES").getFirst().name());
		assertTrue(book.byCategory("invalid").isEmpty());

		WarpBook reloaded = WarpBook.fromJson(book.toJson());
		assertEquals(book.all(), reloaded.all());
		assertEquals("biomes", reloaded.get("cherry").orElseThrow().category());

		// Unknown category in JSON gracefully defaults to general
		WarpBook damaged = WarpBook.fromJson(JsonParser.parseString("""
				{"warps": {"legacy": {"dimension": "minecraft:overworld", "x": 0, "y": 64, "z": 0, "category": "bogus"}}}
				""").getAsJsonObject());
		assertEquals(WarpBook.DEFAULT_CATEGORY, damaged.get("legacy").orElseThrow().category());

		assertEquals(WarpsMenu.Filter.BIOMES, WarpsMenu.Filter.fromCategory("biomes"));
		assertEquals(WarpsMenu.Filter.SPAWN, WarpsMenu.Filter.fromCategory("SPAWN"));
		assertEquals(WarpsMenu.Filter.ALL, WarpsMenu.Filter.fromCategory("general"));
	}
}
