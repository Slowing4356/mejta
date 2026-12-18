package com.mejta.mejtaqol.cosmetic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

class SitManagerTest {
	@Test
	void stairAndSlabPropertiesMatchBottomOnly() {
		assertTrue(SitManager.isSittableStairHalf(Half.BOTTOM));
		assertFalse(SitManager.isSittableStairHalf(Half.TOP));

		assertTrue(SitManager.isSittableSlabType(SlabType.BOTTOM));
		assertFalse(SitManager.isSittableSlabType(SlabType.TOP));
		assertFalse(SitManager.isSittableSlabType(SlabType.DOUBLE));

		assertFalse(SitManager.isSittableBlock(null));
	}

	@Test
	void blockSitTriggerGuardsAndSeatOffset() {
		assertTrue(SitManager.canTriggerBlockSit(true, false, false, false, false, false, true));

		assertFalse(SitManager.canTriggerBlockSit(false, false, false, false, false, false, true)); // item in hand
		assertFalse(SitManager.canTriggerBlockSit(true, true, false, false, false, false, true));  // shifting
		assertFalse(SitManager.canTriggerBlockSit(true, false, true, false, false, false, true));  // spectator
		assertFalse(SitManager.canTriggerBlockSit(true, false, false, true, false, false, true));  // passenger
		assertFalse(SitManager.canTriggerBlockSit(true, false, false, false, true, false, true));  // swimming
		assertFalse(SitManager.canTriggerBlockSit(true, false, false, false, false, true, true));  // fall flying
		assertFalse(SitManager.canTriggerBlockSit(true, false, false, false, false, false, false)); // no perm

		assertEquals(64.4, SitManager.blockSeatY(new BlockPos(10, 64, -5)), 1e-9);
	}
}
