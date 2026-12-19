package com.mejta.mejtaquests.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;

import com.mejta.mejtaquests.MejtaQuests;

/** Counts blocks placed by players for {@code BLOCK_PLACE} quests and community events. */
@Mixin(BlockItem.class)
public abstract class BlockItemPlaceMixin {
	@Inject(method = "place", at = @At("RETURN"))
	private void mejtaquests$afterPlace(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
		if (cir.getReturnValue() == null || !cir.getReturnValue().consumesAction()
				|| !(context.getPlayer() instanceof ServerPlayer player)) {
			return;
		}
		var service = MejtaQuests.serviceOrNull();
		if (service != null) {
			String blockId = BuiltInRegistries.BLOCK.getKey(context.getLevel().getBlockState(context.getClickedPos()).getBlock()).toString();
			service.onBlockPlaced(player, blockId);
		}
	}
}
