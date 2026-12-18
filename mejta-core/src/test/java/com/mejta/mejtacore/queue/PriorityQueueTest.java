package com.mejta.mejtacore.queue;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PriorityQueueTest {
	@Test
	void reservesSoftSlotsAboveMaxPlayers() {
		// max=20, reserved=3 -> priority allowed at 20, 21, 22; blocked at 23
		assertTrue(PriorityQueue.canEnterOverflow(20, 20, 3, true));
		assertTrue(PriorityQueue.canEnterOverflow(22, 20, 3, true));
		assertFalse(PriorityQueue.canEnterOverflow(23, 20, 3, true));
		// Non-priority never allowed in overflow
		assertFalse(PriorityQueue.canEnterOverflow(20, 20, 3, false));
		// 0 reserved slots disables overflow
		assertFalse(PriorityQueue.canEnterOverflow(20, 20, 0, true));
	}
}
