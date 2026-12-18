package com.mejta.mejtacrates.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.mejta.mejtacrates.data.Crate;
import com.mejta.mejtacrates.data.CrateStore;

class CrateHologramsTest {
	@Test
	void hologramPositionCentersAboveBlock() {
		double[] pos = CrateHolograms.hologramPosition(10, 64, -5);
		assertEquals(10.5, pos[0], 1e-9);
		assertEquals(64 + CrateHolograms.HOLOGRAM_Y_OFFSET, pos[1], 1e-9);
		assertEquals(-4.5, pos[2], 1e-9);
	}

	@Test
	void ringPointOrbitsBlockAtExpectedRadiusAndHeight() {
		int bx = 4;
		int by = 70;
		int bz = -3;
		double radius = 0.85;
		double phase = CrateHolograms.ringPhase(0);
		for (int i = 0; i < 6; i++) {
			double[] pt = CrateHolograms.ringPoint(bx, by, bz, i, 6, radius, phase);
			double dx = pt[0] - (bx + 0.5);
			double dz = pt[2] - (bz + 0.5);
			assertEquals(radius, Math.hypot(dx, dz), 1e-9);
			assertTrue(pt[1] >= by + CrateHolograms.RING_Y_OFFSET - 0.12 - 1e-9);
			assertTrue(pt[1] <= by + CrateHolograms.RING_Y_OFFSET + 0.12 + 1e-9);
		}
		assertEquals(0.0, CrateHolograms.ringPhase(24), 1e-9);
		assertEquals(Math.PI, CrateHolograms.ringPhase(12), 1e-9);
		assertThrows(IllegalArgumentException.class, () -> CrateHolograms.ringPoint(0, 64, 0, 0, 0, 1.0, 0.0));
	}

	@Test
	void rangeCheckUsesBlockCenterAnd24BlockRadius() {
		assertTrue(CrateHolograms.isWithinRange(10.5, 64.5, -4.5, 10, 64, -5, 24.0));
		assertTrue(CrateHolograms.isWithinRange(34.5, 64.5, -4.5, 10, 64, -5, 24.0));
		assertFalse(CrateHolograms.isWithinRange(34.6, 64.5, -4.5, 10, 64, -5, 24.0));
		assertFalse(CrateHolograms.isWithinRange(10.5, 64.5, -4.5, 10, 64, -5, -1.0));
	}

	@Test
	void cleanupRulesMatchTagsAndCrateFilter() {
		Set<String> rareTags = Set.of(CrateHolograms.HOLOGRAM_TAG, CrateHolograms.crateTag("rare"));
		Set<String> otherTags = Set.of("some_other_mod");

		assertTrue(CrateHolograms.isOurHologram(rareTags));
		assertFalse(CrateHolograms.isOurHologram(otherTags));
		assertFalse(CrateHolograms.isOurHologram(null));

		assertTrue(CrateHolograms.shouldCleanup(rareTags, null));
		assertTrue(CrateHolograms.shouldCleanup(rareTags, "rare"));
		assertFalse(CrateHolograms.shouldCleanup(rareTags, "vote"));
		assertFalse(CrateHolograms.shouldCleanup(otherTags, null));
		assertFalse(CrateHolograms.shouldCleanup(List.of(CrateHolograms.crateTag("rare")), "rare"));
	}

	@Test
	void showAndKeepRulesRespectEnabledFlagAndCratePresence() {
		Crate crate = Crate.create("rare", "Rare Crate");
		CrateStore.CrateBlock block = new CrateStore.CrateBlock("minecraft:overworld", 0, 64, 0, "rare");

		assertTrue(CrateHolograms.shouldShowHologram(true, block, Optional.of(crate)));
		assertFalse(CrateHolograms.shouldShowHologram(false, block, Optional.of(crate)));
		assertFalse(CrateHolograms.shouldShowHologram(true, block, Optional.empty()));
		assertFalse(CrateHolograms.shouldShowHologram(true, null, Optional.of(crate)));

		Set<String> rareTags = Set.of(CrateHolograms.HOLOGRAM_TAG, CrateHolograms.crateTag("rare"));
		assertTrue(CrateHolograms.shouldKeepExistingHologram(rareTags, "rare", true));
		assertFalse(CrateHolograms.shouldKeepExistingHologram(rareTags, "rare", false));
		assertFalse(CrateHolograms.shouldKeepExistingHologram(rareTags, "vote", true));
	}
}
