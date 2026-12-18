package com.mejta.mejtadiscord.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtadiscord.sync.RoleSyncService.SyncAction;
import com.mejta.mejtadiscord.sync.RoleSyncService.SyncConfig;
import com.mejta.mejtadiscord.sync.RoleSyncService.SyncDecision;

class RoleSyncServiceTest {
	private static final Rank FREE = new Rank("free", "Free", "", "", 0, null, List.of());
	private static final Rank BASIC = new Rank("basic", "Basic", "", "", 10, "free", List.of());
	private static final Rank PLUS = new Rank("plus", "Plus", "", "", 20, "basic", List.of());
	private static final Rank NITRO = new Rank("nitro", "Nitro", "", "", 30, "plus", List.of());
	private static final Rank STAFF = new Rank("staff", "Staff", "", "", 100, "nitro", List.of());

	private static final Map<String, Rank> RANKS = Map.of(
			"free", FREE,
			"basic", BASIC,
			"plus", PLUS,
			"nitro", NITRO,
			"staff", STAFF);

	private static Optional<Rank> lookup(String id) {
		return Optional.ofNullable(RANKS.get(id));
	}

	private static SyncConfig defaultConfig() {
		return new SyncConfig(true, "999999999999", "444444444444", "nitro",
				Map.of("111111111111", "basic", "222222222222", "plus"), 5);
	}

	@Test
	void validatesAndParsesRoleMappings() {
		assertTrue(RoleSyncService.isValidMappings(""));
		assertTrue(RoleSyncService.isValidMappings("111111111111=basic, 222222222222=plus"));
		assertFalse(RoleSyncService.isValidMappings("not-a-snowflake=basic"));
		assertFalse(RoleSyncService.isValidMappings("111111111111=BAD RANK!"));
		assertFalse(RoleSyncService.isValidMappings("111111111111="));

		Map<String, String> parsed = RoleSyncService.parseMappings("111111111111=Basic, 222222222222=plus");
		assertEquals(Map.of("111111111111", "basic", "222222222222", "plus"), parsed);
	}

	@Test
	void picksHighestWeightMatchingRole() {
		SyncDecision d = RoleSyncService.resolve(
				Set.of("111111111111", "222222222222"), false, defaultConfig(), FREE, "", RoleSyncServiceTest::lookup, FREE);
		assertEquals(SyncAction.SET_RANK, d.action());
		assertEquals("plus", d.targetRankId());
		assertEquals("plus", d.newSyncedRankId());
	}

	@Test
	void detectsNativeBoosterAndBoosterRoleId() {
		// Native Discord premium_since boosting
		SyncDecision nativeBoost = RoleSyncService.resolve(
				Set.of("111111111111"), true, defaultConfig(), BASIC, "basic", RoleSyncServiceTest::lookup, FREE);
		assertEquals(SyncAction.SET_RANK, nativeBoost.action());
		assertEquals("nitro", nativeBoost.targetRankId());
		assertEquals("nitro", nativeBoost.newSyncedRankId());

		// Booster role ID match even without premium_since flag
		SyncDecision roleBoost = RoleSyncService.resolve(
				Set.of("444444444444"), false, defaultConfig(), FREE, "", RoleSyncServiceTest::lookup, FREE);
		assertEquals(SyncAction.SET_RANK, roleBoost.action());
		assertEquals("nitro", roleBoost.targetRankId());
		assertEquals("nitro", roleBoost.newSyncedRankId());
	}

	@Test
	void downgradesAndRevokesDiscordSyncedRanksOnly() {
		// Lost nitro boost, still holds basic role -> downgrades to basic
		SyncDecision downgrade = RoleSyncService.resolve(
				Set.of("111111111111"), false, defaultConfig(), NITRO, "nitro", RoleSyncServiceTest::lookup, FREE);
		assertEquals(SyncAction.SET_RANK, downgrade.action());
		assertEquals("basic", downgrade.targetRankId());
		assertEquals("basic", downgrade.newSyncedRankId());

		// Lost all Discord roles -> revokes back to default rank
		SyncDecision revoke = RoleSyncService.resolve(
				Set.of(), false, defaultConfig(), BASIC, "basic", RoleSyncServiceTest::lookup, FREE);
		assertEquals(SyncAction.CLEAR_RANK, revoke.action());
		assertEquals("free", revoke.targetRankId());
		assertEquals("", revoke.newSyncedRankId());
	}

	@Test
	void neverOverwritesOrRevokesHigherStaffAssignedRank() {
		// Staff member links Discord with basic role -> staff rank untouched
		SyncDecision keepStaff = RoleSyncService.resolve(
				Set.of("111111111111"), true, defaultConfig(), STAFF, "", RoleSyncServiceTest::lookup, FREE);
		assertEquals(SyncAction.NO_CHANGE, keepStaff.action());
		assertEquals("staff", keepStaff.targetRankId());
		assertEquals("", keepStaff.newSyncedRankId());

		// Player previously had Discord-synced basic, then staff promoted them to staff, then they lost basic in Discord -> staff untouched
		SyncDecision keepPromoted = RoleSyncService.resolve(
				Set.of(), false, defaultConfig(), STAFF, "basic", RoleSyncServiceTest::lookup, FREE);
		assertEquals(SyncAction.NO_CHANGE, keepPromoted.action());
		assertEquals("staff", keepPromoted.targetRankId());
		assertEquals("", keepPromoted.newSyncedRankId());
	}

	@Test
	void alreadyAtTargetRankIsNoChange() {
		SyncDecision same = RoleSyncService.resolve(
				Set.of("222222222222"), false, defaultConfig(), PLUS, "plus", RoleSyncServiceTest::lookup, FREE);
		assertEquals(SyncAction.NO_CHANGE, same.action());
		assertEquals("plus", same.newSyncedRankId());
	}
}
