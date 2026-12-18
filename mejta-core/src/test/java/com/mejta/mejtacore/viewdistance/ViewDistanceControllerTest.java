package com.mejta.mejtacore.viewdistance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ViewDistanceControllerTest {
	@Test
	void neverExceedsServerCoreDynamicMax() {
		// ServerCore lowered dynamic serverViewDistance to 10; Nitro has 16 -> capped at 10
		assertEquals(10, ViewDistanceController.clamp(10, 16));
		// ServerCore is at 16; Free has 8 -> capped at 8
		assertEquals(8, ViewDistanceController.clamp(16, 8));
		// No rank permission (-1) -> keeps serverDynamicClamped
		assertEquals(12, ViewDistanceController.clamp(12, -1));
		// Never drops below 2 chunks
		assertEquals(2, ViewDistanceController.clamp(1, 1));
	}
}
