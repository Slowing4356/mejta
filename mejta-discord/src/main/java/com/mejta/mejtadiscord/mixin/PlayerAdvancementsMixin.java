package com.mejta.mejtadiscord.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.gamerules.GameRules;

import com.mejta.mejtadiscord.MejtaDiscord;

/**
 * Hooks newly completed advancements that announce in chat so {@link MejtaDiscord} can post a gold
 * advancement embed to Discord (respecting vanish and the {@code SHOW_ADVANCEMENT_MESSAGES} gamerule).
 */
@Mixin(PlayerAdvancements.class)
public abstract class PlayerAdvancementsMixin {
	@Shadow
	private ServerPlayer player;

	@Inject(method = "award", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/advancements/AdvancementRewards;grant(Lnet/minecraft/server/level/ServerPlayer;)V"))
	private void mejtadiscord$onAdvancementCompleted(AdvancementHolder advancement, String criterionKey,
			CallbackInfoReturnable<Boolean> cir) {
		if (this.player == null) {
			return;
		}
		advancement.value().display().ifPresent(display -> {
			if (!display.shouldAnnounceChat()) {
				return;
			}
			if (!Boolean.TRUE.equals(this.player.level().getGameRules().get(GameRules.SHOW_ADVANCEMENT_MESSAGES))) {
				return;
			}
			MejtaDiscord.onAdvancement(this.player, display);
		});
	}
}
