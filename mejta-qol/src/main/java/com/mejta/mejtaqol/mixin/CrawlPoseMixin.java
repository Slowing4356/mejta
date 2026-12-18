package com.mejta.mejtaqol.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;

import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.cosmetic.CrawlManager;

/** Forces {@link Pose#SWIMMING} on land while a player has {@code /crawl} enabled. */
@Mixin(Player.class)
public abstract class CrawlPoseMixin {
	@Inject(method = "updatePlayerPose", at = @At("TAIL"))
	private void mejtaqol$applyCrawlPose(CallbackInfo ci) {
		if (!((Object) this instanceof ServerPlayer player)) {
			return;
		}
		CrawlManager crawl = MejtaQoL.crawlOrNull();
		if (crawl == null || !crawl.isCrawling(player)) {
			return;
		}
		if (player.getAbilities().flying || player.isFallFlying()) {
			crawl.stop(player);
			return;
		}
		if (player.onGround() && !player.isInWater() && !player.isPassenger() && !player.isSleeping()) {
			player.setPose(Pose.SWIMMING);
		}
	}
}
