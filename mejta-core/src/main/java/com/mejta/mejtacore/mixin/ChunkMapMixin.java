package com.mejta.mejtacore.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.viewdistance.ViewDistanceController;

/**
 * Caps each player's chunk view distance to their rank's {@code mejtacore.viewdistance.<n>} permission without ever
 * exceeding vanilla's clamped {@code serverViewDistance} (which ServerCore dynamically controls).
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {
	@Inject(method = "getPlayerViewDistance", at = @At("RETURN"), cancellable = true)
	private void mejtacore$clampRankViewDistance(ServerPlayer player, CallbackInfoReturnable<Integer> cir) {
		int clamped = ViewDistanceController.clampForPlayer(player, cir.getReturnValueI());
		if (clamped != cir.getReturnValueI()) {
			cir.setReturnValue(clamped);
		}
	}
}
