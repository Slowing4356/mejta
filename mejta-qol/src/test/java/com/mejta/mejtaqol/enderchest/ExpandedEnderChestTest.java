package com.mejta.mejtaqol.enderchest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ExpandedEnderChestTest {
	@Test
	void clampsPermittedRowsIntoThreeToSix() {
		assertEquals(3, ExpandedEnderChest.clampRows(-5));
		assertEquals(3, ExpandedEnderChest.clampRows(0));
		assertEquals(3, ExpandedEnderChest.clampRows(3));
		assertEquals(4, ExpandedEnderChest.clampRows(4));
		assertEquals(5, ExpandedEnderChest.clampRows(5));
		assertEquals(6, ExpandedEnderChest.clampRows(6));
		assertEquals(6, ExpandedEnderChest.clampRows(10));
	}

	@Test
	void computesHighestOccupiedExtraRow() {
		boolean[] extra = new boolean[27];
		assertEquals(0, ExpandedEnderChest.highestOccupiedExtraRow(extra));

		extra[0] = true; // global slot 27 -> row 4
		assertEquals(4, ExpandedEnderChest.highestOccupiedExtraRow(extra));

		extra[9] = true; // global slot 36 -> row 5
		assertEquals(5, ExpandedEnderChest.highestOccupiedExtraRow(extra));

		extra[26] = true; // global slot 53 -> row 6
		assertEquals(6, ExpandedEnderChest.highestOccupiedExtraRow(extra));
	}

	@Test
	void rankDowngradeExpandsGuiAndMarksHigherRowsReadOnly() {
		// Downgraded from Nitro (6 rows) to Free (3 rows) with an item still in row 6
		int effective = ExpandedEnderChest.effectiveRows(3, 6);
		assertEquals(6, effective);
		assertEquals(27, ExpandedEnderChest.writableSlotCount(3, effective));

		// Slots 0..26 remain writable; slots 27..53 are read-only withdraw-only
		assertFalse(ExpandedEnderChest.isReadOnlySlot(0, 3));
		assertFalse(ExpandedEnderChest.isReadOnlySlot(26, 3));
		assertTrue(ExpandedEnderChest.isReadOnlySlot(27, 3));
		assertTrue(ExpandedEnderChest.isReadOnlySlot(53, 3));

		// Downgraded from Plus (5 rows) to Basic (4 rows) with items in row 5
		int effectiveBasic = ExpandedEnderChest.effectiveRows(4, 5);
		assertEquals(5, effectiveBasic);
		assertEquals(36, ExpandedEnderChest.writableSlotCount(4, effectiveBasic));
		assertFalse(ExpandedEnderChest.isReadOnlySlot(35, 4));
		assertTrue(ExpandedEnderChest.isReadOnlySlot(36, 4));
		assertTrue(ExpandedEnderChest.isReadOnlySlot(44, 4));

		// Once downgraded player empties extra rows, GUI shrinks back to permitted rows
		assertEquals(3, ExpandedEnderChest.effectiveRows(3, 0));
	}
}
