package com.mejta.mejtasmp.xaero;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.mejta.mejtasmp.xaero.XaeroControl.XaeroPerms;

class XaeroControlTest {
	@Test
	void freeFairplayLocksRadarCaveModeAndWorldMap() {
		XaeroPerms free = new XaeroPerms(true, false, false, false, false, false);
		List<String> codes = XaeroControl.computeCodes(free, true);
		assertEquals(List.of(
				XaeroControl.RESET,
				XaeroControl.NO_WORLDMAP,
				XaeroControl.FAIRPLAY,
				XaeroControl.WORLDMAP_NO_CAVE
		), codes);
		assertFalse(codes.contains(XaeroControl.NO_MINIMAP));
		assertTrue(XaeroControl.describe(free, true).contains("fair-play"));
	}

	@Test
	void basicMinimapAllowsMinimapInFairplayWithoutWorldMap() {
		XaeroPerms basic = new XaeroPerms(true, true, false, false, false, false);
		List<String> codes = XaeroControl.computeCodes(basic, true);
		assertEquals(List.of(
				XaeroControl.RESET,
				XaeroControl.NO_WORLDMAP,
				XaeroControl.FAIRPLAY,
				XaeroControl.WORLDMAP_NO_CAVE
		), codes);
		assertFalse(codes.contains(XaeroControl.NO_MINIMAP));
	}

	@Test
	void plusWorldMapAndMobRadarUnlocksWorldMapAndMobRadarOnly() {
		XaeroPerms plus = new XaeroPerms(true, true, true, true, false, false);
		List<String> codes = XaeroControl.computeCodes(plus, true);
		assertEquals(List.of(
				XaeroControl.RESET,
				XaeroControl.MINIMAP_NO_PLAYER_RADAR,
				XaeroControl.MINIMAP_NO_CAVE,
				XaeroControl.WORLDMAP_NO_CAVE
		), codes);
		assertFalse(codes.contains(XaeroControl.NO_MINIMAP));
		assertFalse(codes.contains(XaeroControl.NO_WORLDMAP));
		assertFalse(codes.contains(XaeroControl.FAIRPLAY));
		assertTrue(XaeroControl.describe(plus, true).contains("mob radar only"));
	}

	@Test
	void nitroRadarAllAndCaveModeGrantsFullAccessResetOnly() {
		XaeroPerms nitro = new XaeroPerms(true, true, true, true, true, true);
		assertEquals(List.of(XaeroControl.RESET), XaeroControl.computeCodes(nitro, true));
		assertTrue(XaeroControl.describe(nitro, true).contains("full access"));

		// Even if only radar.all + cavemode are granted directly, full access applies.
		XaeroPerms directFull = new XaeroPerms(false, false, false, false, true, true);
		assertEquals(List.of(XaeroControl.RESET), XaeroControl.computeCodes(directFull, true));
	}

	@Test
	void restrictedDisablesMinimapAndWorldMap() {
		XaeroPerms restricted = new XaeroPerms(false, false, false, false, false, false);
		assertEquals(List.of(
				XaeroControl.RESET,
				XaeroControl.NO_MINIMAP,
				XaeroControl.NO_WORLDMAP,
				XaeroControl.FAIRPLAY,
				XaeroControl.WORLDMAP_NO_CAVE
		), XaeroControl.computeCodes(restricted, true));

		assertEquals(List.of(
				XaeroControl.RESET,
				XaeroControl.NO_MINIMAP,
				XaeroControl.NO_WORLDMAP
		), XaeroControl.computeCodes(restricted, false));
	}

	@Test
	void caveModeWithoutRadarDisablesRadarOnly() {
		XaeroPerms caveOnly = new XaeroPerms(true, true, true, false, false, true);
		assertEquals(List.of(
				XaeroControl.RESET,
				XaeroControl.MINIMAP_NO_RADAR
		), XaeroControl.computeCodes(caveOnly, true));
	}

	@Test
	void caveModeWithMobRadarDisablesPlayerRadarOnly() {
		XaeroPerms caveAndMobs = new XaeroPerms(true, true, true, true, false, true);
		assertEquals(List.of(
				XaeroControl.RESET,
				XaeroControl.MINIMAP_NO_PLAYER_RADAR
		), XaeroControl.computeCodes(caveAndMobs, true));
	}

	@Test
	void radarAllWithoutCaveModeDisablesCaveModeOnly() {
		XaeroPerms radarOnly = new XaeroPerms(true, true, true, false, true, false);
		assertEquals(List.of(
				XaeroControl.RESET,
				XaeroControl.MINIMAP_NO_CAVE,
				XaeroControl.WORLDMAP_NO_CAVE
		), XaeroControl.computeCodes(radarOnly, true));
	}

	@Test
	void defaultFairplayOffLeavesRadarAndCaveUnlocked() {
		XaeroPerms minimapAndWorld = new XaeroPerms(true, true, true, false, false, false);
		assertEquals(List.of(XaeroControl.RESET), XaeroControl.computeCodes(minimapAndWorld, false));

		XaeroPerms minimapOnly = new XaeroPerms(true, true, false, false, false, false);
		assertEquals(List.of(XaeroControl.RESET, XaeroControl.NO_WORLDMAP), XaeroControl.computeCodes(minimapOnly, false));
	}

	@Test
	void worldMapOnlyDisablesMinimap() {
		XaeroPerms worldOnly = new XaeroPerms(false, false, true, false, false, false);
		assertEquals(List.of(
				XaeroControl.RESET,
				XaeroControl.NO_MINIMAP,
				XaeroControl.FAIRPLAY,
				XaeroControl.WORLDMAP_NO_CAVE
		), XaeroControl.computeCodes(worldOnly, true));
	}

	@Test
	void instantRankUpgradeAndDowngradeAlwaysPrefixReset() {
		XaeroPerms free = new XaeroPerms(true, false, false, false, false, false);
		XaeroPerms plus = new XaeroPerms(true, true, true, true, false, false);
		XaeroPerms nitro = new XaeroPerms(true, true, true, true, true, true);

		// Upgrade: free -> plus -> nitro
		List<String> freeCodes = XaeroControl.computeCodes(free, true);
		List<String> plusCodes = XaeroControl.computeCodes(plus, true);
		List<String> nitroCodes = XaeroControl.computeCodes(nitro, true);

		assertEquals(XaeroControl.RESET, freeCodes.get(0));
		assertEquals(XaeroControl.RESET, plusCodes.get(0));
		assertEquals(XaeroControl.RESET, nitroCodes.get(0));

		// Upgrade to nitro sends RESET only, unlocking radar and cave mode immediately.
		assertEquals(List.of(XaeroControl.RESET), nitroCodes);

		// Downgrade: nitro -> plus -> free re-applies RESET followed by restrictions.
		assertTrue(plusCodes.contains(XaeroControl.MINIMAP_NO_PLAYER_RADAR));
		assertTrue(plusCodes.contains(XaeroControl.MINIMAP_NO_CAVE));
		assertTrue(plusCodes.contains(XaeroControl.WORLDMAP_NO_CAVE));

		assertTrue(freeCodes.contains(XaeroControl.NO_WORLDMAP));
		assertTrue(freeCodes.contains(XaeroControl.FAIRPLAY));
		assertTrue(freeCodes.contains(XaeroControl.WORLDMAP_NO_CAVE));
	}
}
