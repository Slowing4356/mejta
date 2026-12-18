package com.mejta.mejtaqol.shulker;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ShulkerBoxBlock;

/**
 * 27-slot portable Shulker Box menu opened directly from hand.
 *
 * <p>Dupe protection:
 * <ul>
 *   <li>Locks the exact inventory slot holding the shulker box (hotbar 0..8 or offhand 40) against clicking,
 *       number-key/offhand swapping, throwing, dragging, and double-click pick-all.</li>
 *   <li>Forbids placing any shulker box item inside the 27 shulker slots.</li>
 *   <li>Writes {@link DataComponents#CONTAINER} back to the locked stack on every container mutation and on close.</li>
 *   <li>Closes cleanly if the player dies or the locked slot no longer holds the exact shulker stack.</li>
 * </ul>
 */
public final class ShulkerMenu extends AbstractContainerMenu {
	private final Player owner;
	private final int lockedInvSlot;
	private final int lockedMenuSlot;
	private final ItemStack lockedStack;
	private final SimpleContainer shulkerContainer;
	private boolean saving;

	public ShulkerMenu(int containerId, Inventory playerInv, int lockedInvSlot, ItemStack lockedStack) {
		super(MenuType.GENERIC_9x3, containerId);
		this.owner = playerInv.player;
		this.lockedInvSlot = lockedInvSlot;
		this.lockedMenuSlot = ShulkerGuards.lockedMenuSlotFor(lockedInvSlot);
		this.lockedStack = lockedStack;

		NonNullList<ItemStack> initial = NonNullList.withSize(ShulkerGuards.CONTAINER_SLOTS, ItemStack.EMPTY);
		ItemContainerContents contents = lockedStack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
		contents.copyInto(initial);

		this.shulkerContainer = new SimpleContainer(ShulkerGuards.CONTAINER_SLOTS) {
			@Override
			public void setChanged() {
				super.setChanged();
				writeBack();
			}
		};
		for (int i = 0; i < ShulkerGuards.CONTAINER_SLOTS; i++) {
			this.shulkerContainer.setItem(i, initial.get(i));
		}

		// 27 shulker box slots (indices 0..26)
		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < 9; col++) {
				int idx = col + row * 9;
				addSlot(new ShulkerContentSlot(shulkerContainer, idx, 8 + col * 18, 18 + row * 18));
			}
		}

		// Player main inventory (slots 27..53 -> Inventory indices 9..35)
		int invY = 85;
		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < 9; col++) {
				addSlot(new Slot(playerInv, col + row * 9 + 9, 8 + col * 18, invY + row * 18));
			}
		}

		// Player hotbar (slots 54..62 -> Inventory indices 0..8)
		int hotbarY = invY + 58;
		for (int col = 0; col < 9; col++) {
			if (col == lockedInvSlot) {
				addSlot(new LockedSlot(playerInv, col, 8 + col * 18, hotbarY));
			} else {
				addSlot(new Slot(playerInv, col, 8 + col * 18, hotbarY));
			}
		}
	}

	public static boolean isShulkerBox(ItemStack stack) {
		return stack != null && !stack.isEmpty() && Block.byItem(stack.getItem()) instanceof ShulkerBoxBlock;
	}

	public int lockedInvSlot() {
		return lockedInvSlot;
	}

	public int lockedMenuSlot() {
		return lockedMenuSlot;
	}

	public Container shulkerContainer() {
		return shulkerContainer;
	}

	@Override
	public boolean canDragTo(Slot slot) {
		if (!ShulkerGuards.canDragToSlot(lockedMenuSlot, slot.index, isShulkerBox(getCarried()))) {
			return false;
		}
		return super.canDragTo(slot);
	}

	@Override
	public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
		if (lockedMenuSlot >= 0 && slot.index == lockedMenuSlot) {
			return false;
		}
		return super.canTakeItemForPickAll(stack, slot);
	}

	@Override
	public void clicked(int slotIndex, int button, ContainerInput input, Player player) {
		boolean isSwap = input == ContainerInput.SWAP;
		boolean isQuickMove = input == ContainerInput.QUICK_MOVE;
		boolean swapSourceIsShulker = false;
		if (isSwap && button >= 0 && button < player.getInventory().getContainerSize()) {
			swapSourceIsShulker = isShulkerBox(player.getInventory().getItem(button));
		}
		boolean clickedItemIsShulker = slotIndex >= 0 && slotIndex < slots.size()
				&& isShulkerBox(slots.get(slotIndex).getItem());

		if (ShulkerGuards.isClickBlocked(lockedInvSlot, lockedMenuSlot, slotIndex, button,
				isSwap, isQuickMove, swapSourceIsShulker, clickedItemIsShulker)) {
			return;
		}
		super.clicked(slotIndex, button, input, player);
		writeBack();
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		if (lockedMenuSlot >= 0 && index == lockedMenuSlot) {
			return ItemStack.EMPTY;
		}
		Slot slot = slots.get(index);
		if (slot == null || !slot.hasItem()) {
			return ItemStack.EMPTY;
		}
		ItemStack source = slot.getItem();
		if (index >= ShulkerGuards.CONTAINER_SLOTS && isShulkerBox(source)) {
			return ItemStack.EMPTY;
		}
		ItemStack copy = source.copy();
		if (index < ShulkerGuards.CONTAINER_SLOTS) {
			if (!moveItemStackTo(source, ShulkerGuards.CONTAINER_SLOTS, slots.size(), true)) {
				return ItemStack.EMPTY;
			}
		} else if (!moveItemStackTo(source, 0, ShulkerGuards.CONTAINER_SLOTS, false)) {
			return ItemStack.EMPTY;
		}
		if (source.isEmpty()) {
			slot.setByPlayer(ItemStack.EMPTY);
		} else {
			slot.setChanged();
		}
		writeBack();
		return copy;
	}

	@Override
	public boolean stillValid(Player player) {
		if (player == null || !player.isAlive() || player.isRemoved()) {
			return false;
		}
		return isHoldingLockedStack(player);
	}

	@Override
	public void removed(Player player) {
		writeBack();
		super.removed(player);
		if (!player.level().isClientSide()) {
			player.level().playSound(null, player.blockPosition(), SoundEvents.SHULKER_BOX_CLOSE,
					SoundSource.PLAYERS, 0.5F, player.level().getRandom().nextFloat() * 0.1F + 0.9F);
		}
	}

	private boolean isHoldingLockedStack(Player player) {
		if (lockedInvSlot < 0 || lockedInvSlot >= player.getInventory().getContainerSize()) {
			return false;
		}
		ItemStack current = player.getInventory().getItem(lockedInvSlot);
		return current == lockedStack && !current.isEmpty() && isShulkerBox(current) && current.getCount() == 1;
	}

	/** Persists the 27 container slots back into the locked shulker box stack's {@link DataComponents#CONTAINER}. */
	public void writeBack() {
		if (saving || owner == null || !isHoldingLockedStack(owner)) {
			return;
		}
		saving = true;
		try {
			List<ItemStack> items = new ArrayList<>(ShulkerGuards.CONTAINER_SLOTS);
			for (int i = 0; i < ShulkerGuards.CONTAINER_SLOTS; i++) {
				items.add(shulkerContainer.getItem(i).copy());
			}
			lockedStack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
			owner.getInventory().setChanged();
		} finally {
			saving = false;
		}
	}

	/** A slot inside the shulker box that refuses any nested shulker box or non-nestable container item. */
	private static final class ShulkerContentSlot extends Slot {
		ShulkerContentSlot(Container container, int slot, int x, int y) {
			super(container, slot, x, y);
		}

		@Override
		public boolean mayPlace(ItemStack stack) {
			return !isShulkerBox(stack) && stack.getItem().canFitInsideContainerItems();
		}
	}

	/** Locked hotbar slot holding the currently open shulker box. */
	private static final class LockedSlot extends Slot {
		LockedSlot(Container container, int slot, int x, int y) {
			super(container, slot, x, y);
		}

		@Override
		public boolean mayPlace(ItemStack stack) {
			return false;
		}

		@Override
		public boolean mayPickup(Player player) {
			return false;
		}

		@Override
		public boolean allowModification(Player player) {
			return false;
		}
	}
}
