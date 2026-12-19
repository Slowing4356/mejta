package com.mejta.mejtaquests.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.FurnaceResultSlot;
import net.minecraft.world.item.ItemStack;

import com.mejta.mejtaquests.MejtaQuests;

/** Counts items taken from a furnace's result slot for {@code SMELTING} quests and community events. */
@Mixin(FurnaceResultSlot.class)
public abstract class FurnaceResultSlotMixin {
	@Inject(method = "onTake", at = @At("HEAD"))
	private void mejtaquests$onTake(Player player, ItemStack stack, CallbackInfo ci) {
		if (!(player instanceof ServerPlayer sp) || stack == null || stack.isEmpty()) {
			return;
		}
		var service = MejtaQuests.serviceOrNull();
		if (service != null) {
			String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
			service.onSmelted(sp, itemId, Math.max(1, stack.getCount()));
		}
	}
}
