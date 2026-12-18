package com.mejta.mejtaqol.shulker;

/**
 * Pure anti-dupe rules for {@link ShulkerMenu}, kept free of Minecraft bootstrap dependencies so unit tests
 * can verify every locked-slot and nesting invariant directly.
 */
public final class ShulkerGuards {
	public static final int CONTAINER_SLOTS = 27;
	public static final int MAIN_INV_SLOTS = 27;
	public static final int HOTBAR_OFFSET = CONTAINER_SLOTS + MAIN_INV_SLOTS; // 54
	public static final int HOTBAR_SLOTS = 9;
	public static final int OFFHAND_INV_SLOT = 40;

	private ShulkerGuards() {
	}

	/**
	 * Maps a player {@code Inventory} slot index (0..8 for hotbar, 40 for offhand) to its corresponding
	 * menu slot index in a 27-slot chest menu (54..62), or {@code -1} if that slot is not shown (offhand).
	 */
	public static int lockedMenuSlotFor(int lockedInvSlot) {
		if (lockedInvSlot >= 0 && lockedInvSlot < HOTBAR_SLOTS) {
			return HOTBAR_OFFSET + lockedInvSlot;
		}
		return -1;
	}

	/**
	 * Whether a container click must be rejected to prevent moving, swapping, throwing, or nesting the open
	 * shulker box.
	 */
	public static boolean isClickBlocked(
			int lockedInvSlot,
			int lockedMenuSlot,
			int clickedSlot,
			int button,
			boolean isSwap,
			boolean isQuickMove,
			boolean swapSourceIsShulker,
			boolean clickedItemIsShulker) {
		if (lockedMenuSlot >= 0 && clickedSlot == lockedMenuSlot) {
			return true;
		}
		if (isSwap && button == lockedInvSlot) {
			return true;
		}
		if (isSwap && clickedSlot >= 0 && clickedSlot < CONTAINER_SLOTS && swapSourceIsShulker) {
			return true;
		}
		if (isQuickMove && clickedSlot >= CONTAINER_SLOTS && clickedItemIsShulker) {
			return true;
		}
		return false;
	}

	/** Whether dragging an item into {@code slotIndex} is allowed. */
	public static boolean canDragToSlot(int lockedMenuSlot, int slotIndex, boolean carriedIsShulker) {
		if (lockedMenuSlot >= 0 && slotIndex == lockedMenuSlot) {
			return false;
		}
		if (slotIndex >= 0 && slotIndex < CONTAINER_SLOTS && carriedIsShulker) {
			return false;
		}
		return true;
	}
}
