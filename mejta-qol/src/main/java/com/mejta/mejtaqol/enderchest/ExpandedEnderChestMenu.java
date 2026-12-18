package com.mejta.mejtaqol.enderchest;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * 3..6 row Ender Chest menu. Slots at or beyond {@code permittedRows * 9} (present only when a downgraded player
 * still has items stored in higher rows) are withdraw-only: players can take or shift-click items out, but cannot
 * place, swap, merge or drag items into them.
 */
public final class ExpandedEnderChestMenu extends AbstractContainerMenu {
	private final Container container;
	private final int effectiveRows;
	private final int permittedRows;
	private final int containerSlots;
	private final int writableSlots;
	private final Runnable onClose;

	public ExpandedEnderChestMenu(
			int containerId,
			Inventory playerInv,
			Container container,
			int effectiveRows,
			int permittedRows,
			Runnable onClose) {
		super(menuTypeForRows(effectiveRows), containerId);
		this.effectiveRows = ExpandedEnderChest.clampRows(effectiveRows);
		this.permittedRows = ExpandedEnderChest.clampRows(permittedRows);
		this.containerSlots = this.effectiveRows * ExpandedEnderChest.SLOTS_PER_ROW;
		this.writableSlots = ExpandedEnderChest.writableSlotCount(this.permittedRows, this.effectiveRows);
		this.container = container;
		this.onClose = onClose;

		checkContainerSize(container, this.containerSlots);
		container.startOpen(playerInv.player);

		for (int row = 0; row < this.effectiveRows; row++) {
			for (int col = 0; col < ExpandedEnderChest.SLOTS_PER_ROW; col++) {
				int index = col + row * ExpandedEnderChest.SLOTS_PER_ROW;
				int x = 8 + col * 18;
				int y = 18 + row * 18;
				if (ExpandedEnderChest.isReadOnlySlot(index, this.permittedRows)) {
					addSlot(new WithdrawOnlySlot(container, index, x, y));
				} else {
					addSlot(new Slot(container, index, x, y));
				}
			}
		}

		int invY = 18 + this.effectiveRows * 18 + 13;
		addStandardInventorySlots(playerInv, 8, invY);
	}

	public int effectiveRows() {
		return effectiveRows;
	}

	public int permittedRows() {
		return permittedRows;
	}

	public boolean isReadOnlySlot(int slotIndex) {
		return slotIndex >= 0 && slotIndex < containerSlots
				&& ExpandedEnderChest.isReadOnlySlot(slotIndex, permittedRows);
	}

	@Override
	public boolean canDragTo(Slot slot) {
		if (slot.index < containerSlots && ExpandedEnderChest.isReadOnlySlot(slot.index, permittedRows)) {
			return false;
		}
		return super.canDragTo(slot);
	}

	@Override
	public void clicked(int slotIndex, int button, ContainerInput input, Player player) {
		if (isReadOnlySlot(slotIndex)) {
			if (input == ContainerInput.PICKUP && !getCarried().isEmpty()) {
				return; // block placing, merging or swapping carried stack into withdraw-only slot
			}
			if (input == ContainerInput.SWAP) {
				int invSlot = button == Inventory.SLOT_OFFHAND ? Inventory.SLOT_OFFHAND : button;
				if (invSlot < 0 || invSlot >= player.getInventory().getContainerSize()
						|| !player.getInventory().getItem(invSlot).isEmpty()) {
					return; // only allow swapping OUT into an empty hotbar/offhand slot
				}
			}
			if (input == ContainerInput.QUICK_CRAFT) {
				return;
			}
		}
		super.clicked(slotIndex, button, input, player);
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		Slot slot = slots.get(index);
		if (slot == null || !slot.hasItem()) {
			return ItemStack.EMPTY;
		}
		ItemStack source = slot.getItem();
		ItemStack copy = source.copy();
		if (index < containerSlots) {
			// Chest (writable OR withdraw-only) -> player inventory
			if (!moveItemStackTo(source, containerSlots, slots.size(), true)) {
				return ItemStack.EMPTY;
			}
		} else {
			// Player inventory -> writable chest slots ONLY (never into read-only downgraded rows)
			if (writableSlots <= 0 || !moveItemStackTo(source, 0, writableSlots, false)) {
				return ItemStack.EMPTY;
			}
		}
		if (source.isEmpty()) {
			slot.setByPlayer(ItemStack.EMPTY);
		} else {
			slot.setChanged();
		}
		return copy;
	}

	@Override
	public boolean stillValid(Player player) {
		return container.stillValid(player);
	}

	@Override
	public void removed(Player player) {
		super.removed(player);
		container.stopOpen(player);
		if (onClose != null) {
			onClose.run();
		}
	}

	private static MenuType<ChestMenu> menuTypeForRows(int rows) {
		return switch (ExpandedEnderChest.clampRows(rows)) {
			case 4 -> MenuType.GENERIC_9x4;
			case 5 -> MenuType.GENERIC_9x5;
			case 6 -> MenuType.GENERIC_9x6;
			default -> MenuType.GENERIC_9x3;
		};
	}

	/** A slot players may take items out of, but never place items into. */
	private static final class WithdrawOnlySlot extends Slot {
		WithdrawOnlySlot(Container container, int slot, int x, int y) {
			super(container, slot, x, y);
		}

		@Override
		public boolean mayPlace(ItemStack stack) {
			return false;
		}
	}
}
