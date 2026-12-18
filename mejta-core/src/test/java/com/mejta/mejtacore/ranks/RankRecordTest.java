package com.mejta.mejtacore.ranks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonObject;

import org.junit.jupiter.api.Test;

import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtacore.core.CoreSettings;

class RankRecordTest {
	@Test
	void defaultRanksInheritAndSortByWeight() {
		Ranks ranks = Ranks.get();
		ranks.loadRanks(CoreSettings.defaultRanks(), "free");

		Rank free = ranks.findRank("free").orElseThrow();
		Rank basic = ranks.findRank("basic").orElseThrow();
		Rank plus = ranks.findRank("plus").orElseThrow();
		Rank nitro = ranks.findRank("nitro").orElseThrow();

		assertTrue(ranks.inherits(nitro, "plus"));
		assertTrue(ranks.inherits(nitro, "basic"));
		assertTrue(ranks.inherits(nitro, "free"));
		assertFalse(ranks.inherits(basic, "plus"));

		// Higher weight sorts first in tablist (lexicographically smaller team name)
		assertTrue(RankTeams.teamName(nitro).compareTo(RankTeams.teamName(plus)) < 0);
		assertTrue(RankTeams.teamName(plus).compareTo(RankTeams.teamName(basic)) < 0);
		assertTrue(RankTeams.teamName(basic).compareTo(RankTeams.teamName(free)) < 0);

		Set<String> nitroPerms = ranks.effectivePermissions(nitro);
		assertTrue(nitroPerms.contains("mejtacore.chat.color"));
		assertTrue(nitroPerms.contains("mejtacore.chat.hex"));
		assertTrue(nitroPerms.contains("mejtacore.chat.gradient"));
		assertTrue(nitroPerms.contains("mejtacore.queue.priority"));
	}

	@Test
	void cycleProtectionPreventsInfiniteInheritance() {
		Ranks ranks = Ranks.get();
		Rank a = new Rank("a", "A", "", "#FFFFFF", 10, "b", List.of("test.a"));
		Rank b = new Rank("b", "B", "", "#FFFFFF", 20, "a", List.of("test.b"));
		ranks.loadRanks(List.of(a, b), "a");
		assertEquals(2, ranks.inheritanceChain(a).size());
		// Restore defaults
		ranks.loadRanks(CoreSettings.defaultRanks(), "free");
	}

	@Test
	void recordSurvivesJsonAndMapsLegacyIds() {
		RankRecord record = new RankRecord("nitro", "Steve", RankRecord.STAFF, 1_700_000_000_000L);
		assertEquals(Optional.of(record), RankRecord.fromJson(record.toJson()));

		assertEquals("free", RankRecord.mapLegacyId("member", "free"));
		assertEquals("basic", RankRecord.mapLegacyId("bronze", "free"));
		assertEquals("plus", RankRecord.mapLegacyId("silver", "free"));
		assertEquals("nitro", RankRecord.mapLegacyId("gold", "free"));
	}

	@Test
	void unknownOrBrokenDocuments() {
		JsonObject invalid = new JsonObject();
		invalid.addProperty("rank", "!!!invalid");
		assertEquals(Optional.empty(), RankRecord.fromJson(invalid));

		JsonObject sparse = new JsonObject();
		sparse.addProperty("rank", "basic");
		sparse.addProperty("since", "yesterday");
		assertEquals(Optional.of(new RankRecord("basic", "", RankRecord.STAFF, 0)), RankRecord.fromJson(sparse));
	}

	@Test
	void playtimeOnlyForPlayersWithNothingStored() {
		assertTrue(RankRecord.mayEarn(Optional.empty()));
		assertFalse(RankRecord.mayEarn(Optional.of(new RankRecord("free", "Alex", RankRecord.STAFF, 0))));
		assertEquals(50 * 60 * 60 * 20L, RankRecord.earnTicks(50));
		assertEquals(Long.MAX_VALUE, RankRecord.earnTicks(0));
	}

	@Test
	void atLeastUsesInheritanceAndWeight() {
		Ranks ranks = Ranks.get();
		ranks.loadRanks(CoreSettings.defaultRanks(), "free");
		UUID id = UUID.randomUUID();
		try {
			ranks.setCachedForTest(id, new RankRecord("plus", "Tester", RankRecord.STAFF, 0));
			assertTrue(ranks.atLeast(id, "free"));
			assertTrue(ranks.atLeast(id, "basic"));
			assertTrue(ranks.atLeast(id, "plus"));
			assertFalse(ranks.atLeast(id, "nitro"));
		} finally {
			ranks.setCachedForTest(id, null);
		}
	}

	@Test
	void customRankHierarchyMapsLegacyIdsAndSortsTablistDescending() {
		List<Rank> custom = List.of(
				new Rank("free", "Free", "", "#AAAAAA", 0, null, List.of()),
				new Rank("plus", "Plus", "&#55FFFF[Plus]", "#55FFFF", 10, "free", List.of()),
				new Rank("vip", "VIP", "&#FFAA00[VIP]", "#FFAA00", 20, "plus", List.of()),
				new Rank("vipplus", "VIP+", "<gradient:#FF55FF:#FFAA00>[VIP+]</gradient>", "#FF55FF", 30, "vip", List.of()));
		assertEquals("free", RankRecord.mapLegacyId("member", custom, "free"));
		assertEquals("plus", RankRecord.mapLegacyId("bronze", custom, "free"));
		assertEquals("vipplus", RankRecord.mapLegacyId("gold", custom, "free"));
		assertTrue(RankTeams.teamName(custom.get(3)).compareTo(RankTeams.teamName(custom.get(2))) < 0);
		assertTrue(RankTeams.teamName(custom.get(2)).compareTo(RankTeams.teamName(custom.get(1))) < 0);
		assertTrue(RankTeams.teamName(custom.get(1)).compareTo(RankTeams.teamName(custom.get(0))) < 0);
	}
}
