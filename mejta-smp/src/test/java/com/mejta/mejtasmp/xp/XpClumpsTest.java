package com.mejta.mejtasmp.xp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

class XpClumpsTest {
	@Test
	void detectsKnownOtherClumpMods() {
		for (String modId : XpClumps.OTHER_CLUMP_MODS) {
			assertEquals(Optional.of(modId), XpClumps.detectOtherClumpMod(Set.of(modId)::contains));
		}
		assertEquals(Optional.empty(), XpClumps.detectOtherClumpMod(Set.of("fabric-api", "mejtacore")::contains));
		assertEquals(Optional.empty(), XpClumps.detectOtherClumpMod(null));
	}

	@Test
	void respectsOtherClumpModsSetting() {
		assertFalse(XpClumps.shouldClump(true, true, "clumps"), "yields when another clump mod is present and respected");
		assertTrue(XpClumps.shouldClump(true, false, "clumps"), "clumps anyway when respect_other_clump_mods is false");
		assertTrue(XpClumps.shouldClump(true, true, null), "clumps when no other clump mod is loaded");
		assertFalse(XpClumps.shouldClump(false, false, null), "never clumps when xp.clump is disabled");
		assertFalse(XpClumps.shouldClump(false, true, "clumps"), "never clumps when xp.clump is disabled");
	}

	@Test
	void enforcesMaxOrbValueCap() {
		assertTrue(XpClumps.canMerge(1000, 1500, 2500), "exact boundary 2500 merges");
		assertFalse(XpClumps.canMerge(1000, 1501, 2500), "exceeding 2500 does not merge");
		assertFalse(XpClumps.canMerge(2500, 1, 2500), "orb already at cap does not absorb more");
		assertFalse(XpClumps.canMerge(0, 10, 2500), "zero worth never merges");
		assertFalse(XpClumps.canMerge(10, -5, 2500), "negative worth never merges");
	}

	@Test
	void clampsConfiguredMaxOrbValueIntoShortRange() {
		assertEquals(1, XpClumps.clampMaxOrbValue(0));
		assertEquals(1, XpClumps.clampMaxOrbValue(-100));
		assertEquals(2500, XpClumps.clampMaxOrbValue(2500));
		assertEquals(Short.MAX_VALUE, XpClumps.clampMaxOrbValue(Short.MAX_VALUE));
		assertEquals(Short.MAX_VALUE, XpClumps.clampMaxOrbValue(100_000));
		assertFalse(XpClumps.canMerge(30_000, 5_000, 100_000), "never exceeds Short.MAX_VALUE");
	}
}
