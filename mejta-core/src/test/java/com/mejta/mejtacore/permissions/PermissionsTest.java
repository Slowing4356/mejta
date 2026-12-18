package com.mejta.mejtacore.permissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtacore.core.CoreSettings;
import com.mejta.mejtacore.core.MejtaCore;
import com.mejta.mejtacore.ranks.RankRecord;
import com.mejta.mejtacore.ranks.Ranks;

class PermissionsTest {
	@Test
	void numericPerksScaleAcrossRankInheritance() {
		Ranks ranks = Ranks.get();
		ranks.loadRanks(CoreSettings.defaultRanks(), "free");

		UUID freePlayer = UUID.randomUUID();
		UUID basicPlayer = UUID.randomUUID();
		UUID plusPlayer = UUID.randomUUID();
		UUID nitroPlayer = UUID.randomUUID();
		try {
			ranks.setCachedForTest(freePlayer, new RankRecord("free", "FreeUser", RankRecord.STAFF, 0));
			ranks.setCachedForTest(basicPlayer, new RankRecord("basic", "BasicUser", RankRecord.STAFF, 0));
			ranks.setCachedForTest(plusPlayer, new RankRecord("plus", "PlusUser", RankRecord.STAFF, 0));
			ranks.setCachedForTest(nitroPlayer, new RankRecord("nitro", "NitroUser", RankRecord.STAFF, 0));

			assertEquals(3, MejtaCore.permissions().getInt(freePlayer, "mejtaqol.enderchest.rows", 3));
			assertEquals(4, MejtaCore.permissions().getInt(basicPlayer, "mejtaqol.enderchest.rows", 3));
			assertEquals(5, MejtaCore.permissions().getInt(plusPlayer, "mejtaqol.enderchest.rows", 3));
			assertEquals(6, MejtaCore.permissions().getInt(nitroPlayer, "mejtaqol.enderchest.rows", 3));

			assertEquals(8, MejtaCore.permissions().getInt(freePlayer, "mejtacore.viewdistance", 8));
			assertEquals(10, MejtaCore.permissions().getInt(basicPlayer, "mejtacore.viewdistance", 8));
			assertEquals(12, MejtaCore.permissions().getInt(plusPlayer, "mejtacore.viewdistance", 8));
			assertEquals(16, MejtaCore.permissions().getInt(nitroPlayer, "mejtacore.viewdistance", 8));

			// Cooldowns decrease with rank: child rank overrides parent cleanly!
			assertEquals(300, MejtaCore.permissions().getMinInt(freePlayer, "mejtaqol.rtp.cooldown", 300));
			assertEquals(240, MejtaCore.permissions().getMinInt(basicPlayer, "mejtaqol.rtp.cooldown", 300));
			assertEquals(180, MejtaCore.permissions().getMinInt(plusPlayer, "mejtaqol.rtp.cooldown", 300));
			assertEquals(120, MejtaCore.permissions().getMinInt(nitroPlayer, "mejtaqol.rtp.cooldown", 300));

			// Missing node returns default
			assertEquals(42, MejtaCore.permissions().getInt(nitroPlayer, "unknown.perk", 42));
		} finally {
			ranks.setCachedForTest(freePlayer, null);
			ranks.setCachedForTest(basicPlayer, null);
			ranks.setCachedForTest(plusPlayer, null);
			ranks.setCachedForTest(nitroPlayer, null);
		}
	}

	@Test
	void negationAndWildcardsWorkInChain() {
		Rank parent = new Rank("base", "Base", "", "", 0, null, List.of("demo.*", "demo.feature"));
		Rank child = new Rank("vip", "VIP", "", "", 10, "base", List.of("-demo.feature", "demo.extra"));
		List<Rank> chain = List.of(child, parent);

		assertEquals(Boolean.FALSE, Permissions.matchRankNode(chain, "demo.feature"));
		assertEquals(Boolean.TRUE, Permissions.matchRankNode(chain, "demo.other"));
		assertEquals(Boolean.TRUE, Permissions.matchRankNode(chain, "demo.extra"));
		assertFalse(PermissionRegistry.byRankNode(UUID.randomUUID(), PermissionRegistry.ADMIN.node()));
		assertTrue(PermissionRegistry.isProtectedCoreNode(PermissionRegistry.RANKS_MANAGE.node()));
	}

	@Test
	void decimalPermissionsSupportSubSecondWarmups() {
		Rank free = new Rank("free", "Free", "", "", 0, null, List.of("mejtaqol.teleport.warmup.3"));
		Rank vip = new Rank("vip", "VIP", "", "", 20, "free", List.of("mejtaqol.teleport.warmup.1.5"));
		Rank vipPlus = new Rank("vipplus", "VIP+", "", "", 30, "vip", List.of("mejtaqol.teleport.warmup.0.75"));

		assertEquals(3.0, Permissions.resolveDouble(List.of(free), "mejtaqol.teleport.warmup", false).orElseThrow(), 1e-6);
		assertEquals(1.5, Permissions.resolveDouble(List.of(vip, free), "mejtaqol.teleport.warmup", false).orElseThrow(), 1e-6);
		assertEquals(0.75, Permissions.resolveDouble(List.of(vipPlus, vip, free), "mejtaqol.teleport.warmup", false).orElseThrow(), 1e-6);
	}
}
