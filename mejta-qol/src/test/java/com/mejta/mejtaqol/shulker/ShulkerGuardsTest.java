package com.mejta.mejtaqol.shulker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ShulkerGuardsTest {
	@Test
	void mapsHotbarAndOffhandSlots() {
		assertEquals(54, ShulkerGuards.lockedMenuSlotFor(0));
		assertEquals(62, ShulkerGuards.lockedMenuSlotFor(8));
		assertEquals(-1, ShulkerGuards.lockedMenuSlotFor(ShulkerGuards.OFFHAND_INV_SLOT));
	}

	@Test
	void blocksAllDirectInteractionsWithLockedHotbarSlot() {
		int invSlot = 2;
		int menuSlot = ShulkerGuards.lockedMenuSlotFor(invSlot); // 56

		// Pickup, throw, clone, quick_move on locked slot are all blocked
		assertTrue(ShulkerGuards.isClickBlocked(invSlot, menuSlot, menuSlot, 0, false, false, false, true));
		assertTrue(ShulkerGuards.isClickBlocked(invSlot, menuSlot, menuSlot, 0, false, true, false, true));

		// Number-key swap (pressing key '3' -> button 2) onto ANY slot (inside shulker or player inv) is blocked
		assertTrue(ShulkerGuards.isClickBlocked(invSlot, menuSlot, 5, invSlot, true, false, true, false));
		assertTrue(ShulkerGuards.isClickBlocked(invSlot, menuSlot, 30, invSlot, true, false, true, false));

		// Dragging to locked slot is blocked
		assertFalse(ShulkerGuards.canDragToSlot(menuSlot, menuSlot, false));
	}

	@Test
	void blocksOffhandSwapWhenOpenedFromOffhand() {
		int invSlot = ShulkerGuards.OFFHAND_INV_SLOT;
		int menuSlot = ShulkerGuards.lockedMenuSlotFor(invSlot); // -1

		// Pressing F (button == 40) on any slot is blocked
		assertTrue(ShulkerGuards.isClickBlocked(invSlot, menuSlot, 0, ShulkerGuards.OFFHAND_INV_SLOT, true, false, true, false));
		assertTrue(ShulkerGuards.isClickBlocked(invSlot, menuSlot, 40, ShulkerGuards.OFFHAND_INV_SLOT, true, false, true, false));

		// Normal hotbar swap (button 0) with a non-shulker item is allowed
		assertFalse(ShulkerGuards.isClickBlocked(invSlot, menuSlot, 0, 0, true, false, false, false));
	}

	@Test
	void blocksNestingAnotherShulkerBox() {
		int invSlot = 0;
		int menuSlot = ShulkerGuards.lockedMenuSlotFor(invSlot);

		// Shift-clicking another shulker from player inventory (slot 30) into the open shulker is blocked
		assertTrue(ShulkerGuards.isClickBlocked(invSlot, menuSlot, 30, 0, false, true, false, true));

		// Swapping another shulker from hotbar slot 5 into shulker container slot 10 is blocked
		assertTrue(ShulkerGuards.isClickBlocked(invSlot, menuSlot, 10, 5, true, false, true, false));

		// Dragging a shulker into shulker container slot 10 is blocked, dragging into player inv slot 30 is allowed
		assertFalse(ShulkerGuards.canDragToSlot(menuSlot, 10, true));
		assertTrue(ShulkerGuards.canDragToSlot(menuSlot, 30, true));

		// Normal item interactions remain allowed
		assertFalse(ShulkerGuards.isClickBlocked(invSlot, menuSlot, 10, 0, false, false, false, false));
		assertFalse(ShulkerGuards.isClickBlocked(invSlot, menuSlot, 30, 0, false, true, false, false));
	}
}
