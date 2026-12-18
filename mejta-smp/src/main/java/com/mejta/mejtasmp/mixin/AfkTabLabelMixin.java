package com.mejta.mejtasmp.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtasmp.MejtaSMP;
import com.mejta.mejtasmp.afk.AfkProtection;

/**
 * Appends {@code [AFK]} after an AFK player's name in the player list ({@code afk.tab_label}) unless
 * already present (e.g. from MejtaQoL's {@code AfkTabListMixin}).
 */
@Mixin(value = ServerPlayer.class, priority = 1100)
public abstract class AfkTabLabelMixin {
	@Inject(method = "getTabListDisplayName", at = @At("RETURN"), cancellable = true)
	private void mejtasmp$afkTabLabel(CallbackInfoReturnable<Component> cir) {
		ConfigHandle config = MejtaSMP.configOrNull();
		if (config == null) {
			return;
		}
		Component tagged = AfkProtection.tabListName((ServerPlayer) (Object) this, cir.getReturnValue(), config);
		if (tagged != null) {
			cir.setReturnValue(tagged);
		}
	}
}
