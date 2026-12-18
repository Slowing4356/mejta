package com.mejta.mejtaqol.enderchest;

import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;

/**
 * Row calculation, rank-downgrade read-only rules, and combined 3..6 row Ender Chest container
 * backed by vanilla slots (0..26) plus persisted extra slots (27..53).
 */
public final class ExpandedEnderChest {
	public static final int MIN_ROWS = 3;
	public static final int MAX_ROWS = 6;
	public static final int SLOTS_PER_ROW = 9;
	public static final int VANILLA_SLOTS = MIN_ROWS * SLOTS_PER_ROW; // 27
	public static final int EXTRA_SLOTS = (MAX_ROWS - MIN_ROWS) * SLOTS_PER_ROW; // 27

	private ExpandedEnderChest() {
	}

	/** Clamps a permitted row count into the valid 3..6 chest range. */
	public static int clampRows(int rows) {
		return Math.clamp(rows, MIN_ROWS, MAX_ROWS);
	}

	/**
	 * Highest occupied chest row (4..6) across the 27 extra slots (indices 0..26 correspond to slots 27..53),
	 * or {@code 0} if all extra slots are empty. Pure method for unit testing.
	 */
	public static int highestOccupiedExtraRow(boolean[] extraOccupied) {
		if (extraOccupied == null) {
			return 0;
		}
		int max = Math.min(extraOccupied.length, EXTRA_SLOTS);
		for (int i = max - 1; i >= 0; i--) {
			if (extraOccupied[i]) {
				return (MIN_ROWS + 1) + (i / SLOTS_PER_ROW);
			}
		}
		return 0;
	}

	/** Highest occupied chest row (4..6) across the 27 extra item stacks, or {@code 0} if empty. */
	public static int highestOccupiedExtraRow(NonNullList<ItemStack> extra) {
		if (extra == null) {
			return 0;
		}
		int max = Math.min(extra.size(), EXTRA_SLOTS);
		for (int i = max - 1; i >= 0; i--) {
			if (!extra.get(i).isEmpty()) {
				return (MIN_ROWS + 1) + (i / SLOTS_PER_ROW);
			}
		}
		return 0;
	}

	/**
	 * Rows to display in the GUI: at least the player's permitted rows, expanded to the highest occupied extra
	 * row so players never lose items after a rank downgrade.
	 */
	public static int effectiveRows(int permittedRows, int highestOccupiedRow) {
		int permitted = clampRows(permittedRows);
		return clampRows(Math.max(permitted, highestOccupiedRow));
	}

	/** Number of writable slots in the opened chest (0 .. writableSlots-1). */
	public static int writableSlotCount(int permittedRows, int effectiveRows) {
		return Math.min(clampRows(permittedRows), clampRows(effectiveRows)) * SLOTS_PER_ROW;
	}

	/** Whether {@code slotIndex} (0-based within the chest) is withdraw-only because of a rank downgrade. */
	public static boolean isReadOnlySlot(int slotIndex, int permittedRows) {
		return slotIndex >= clampRows(permittedRows) * SLOTS_PER_ROW;
	}

	/**
	 * Combined {@link Container} presenting vanilla Ender Chest slots (0..26) followed by extra slots (27..53),
	 * flushing extra slots to disk on every mutation.
	 */
	public static final class CombinedContainer implements Container {
		private final PlayerEnderChestContainer vanilla;
		private final NonNullList<ItemStack> extra;
		private final int size;
		private final Runnable onSave;

		public CombinedContainer(PlayerEnderChestContainer vanilla, NonNullList<ItemStack> extra, int effectiveRows, Runnable onSave) {
			this.vanilla = vanilla;
			this.extra = extra;
			this.size = clampRows(effectiveRows) * SLOTS_PER_ROW;
			this.onSave = onSave;
		}

		@Override
		public int getContainerSize() {
			return size;
		}

		@Override
		public boolean isEmpty() {
			for (int i = 0; i < size; i++) {
				if (!getItem(i).isEmpty()) {
					return false;
				}
			}
			return true;
		}

		@Override
		public ItemStack getItem(int slot) {
			if (slot < 0 || slot >= size) {
				return ItemStack.EMPTY;
			}
			return slot < VANILLA_SLOTS ? vanilla.getItem(slot) : extra.get(slot - VANILLA_SLOTS);
		}

		@Override
		public ItemStack removeItem(int slot, int amount) {
			if (slot < 0 || slot >= size) {
				return ItemStack.EMPTY;
			}
			if (slot < VANILLA_SLOTS) {
				return vanilla.removeItem(slot, amount);
			}
			ItemStack removed = ContainerHelper.removeItem(extra, slot - VANILLA_SLOTS, amount);
			if (!removed.isEmpty()) {
				onSave.run();
			}
			return removed;
		}

		@Override
		public ItemStack removeItemNoUpdate(int slot) {
			if (slot < 0 || slot >= size) {
				return ItemStack.EMPTY;
			}
			if (slot < VANILLA_SLOTS) {
				return vanilla.removeItemNoUpdate(slot);
			}
			ItemStack removed = ContainerHelper.takeItem(extra, slot - VANILLA_SLOTS);
			if (!removed.isEmpty()) {
				onSave.run();
			}
			return removed;
		}

		@Override
		public void setItem(int slot, ItemStack stack) {
			if (slot < 0 || slot >= size) {
				return;
			}
			if (slot < VANILLA_SLOTS) {
				vanilla.setItem(slot, stack);
			} else {
				extra.set(slot - VANILLA_SLOTS, stack);
				onSave.run();
			}
		}

		@Override
		public void setChanged() {
			vanilla.setChanged();
			onSave.run();
		}

		@Override
		public boolean stillValid(Player player) {
			return vanilla.stillValid(player);
		}

		@Override
		public void startOpen(ContainerUser user) {
			vanilla.startOpen(user);
		}

		@Override
		public void stopOpen(ContainerUser user) {
			vanilla.stopOpen(user);
		}

		@Override
		public void clearContent() {
			vanilla.clearContent();
			for (int i = 0; i < extra.size(); i++) {
				extra.set(i, ItemStack.EMPTY);
			}
			onSave.run();
		}
	}
}
