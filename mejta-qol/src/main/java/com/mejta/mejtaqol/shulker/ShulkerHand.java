package com.mejta.mejtaqol.shulker;

import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;

/**
 * Shift-right-click a shulker box in hand to open its 27-slot inventory without placing it.
 */
public final class ShulkerHand {
	private ShulkerHand() {
	}

	public static void registerEvents() {
		UseItemCallback.EVENT.register((player, world, hand) -> {
			if (world.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
				return InteractionResult.PASS;
			}
			if (!serverPlayer.isShiftKeyDown() || serverPlayer.isSpectator()) {
				return InteractionResult.PASS;
			}
			if (MejtaQoL.config() == null || !MejtaQoL.config().get(QolSettings.SHULKER_HAND_ENABLED)) {
				return InteractionResult.PASS;
			}
			ItemStack stack = serverPlayer.getItemInHand(hand);
			if (!ShulkerMenu.isShulkerBox(stack) || stack.getCount() != 1) {
				return InteractionResult.PASS;
			}
			if (!MejtaCoreAPI.hasPermission(serverPlayer, QolPermissions.SHULKER_HAND)) {
				return InteractionResult.PASS;
			}
			int lockedInvSlot = hand == InteractionHand.MAIN_HAND
					? serverPlayer.getInventory().getSelectedSlot()
					: Inventory.SLOT_OFFHAND;
			open(serverPlayer, lockedInvSlot, stack);
			return InteractionResult.SUCCESS_SERVER;
		});
	}

	public static void open(ServerPlayer player, int lockedInvSlot, ItemStack stack) {
		Component title = stack.getHoverName();
		player.openMenu(new SimpleMenuProvider(
				(id, inv, p) -> new ShulkerMenu(id, inv, lockedInvSlot, stack),
				title));
		player.level().playSound(null, player.blockPosition(), SoundEvents.SHULKER_BOX_OPEN,
				SoundSource.PLAYERS, 0.5F, player.level().getRandom().nextFloat() * 0.1F + 0.9F);
	}
}
