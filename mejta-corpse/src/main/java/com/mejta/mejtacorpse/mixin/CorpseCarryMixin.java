package com.mejta.mejtacorpse.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.world.entity.Entity;

import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacorpse.CorpseManager;
import com.mejta.mejtacorpse.CorpseSettings;
import com.mejta.mejtacorpse.MejtaCorpse;

/**
 * Refuses any attempt to make a corpse entity ride another entity (such as CarryOn or boat/minecart
 * pickup mechanics) while {@code compat.carryon_immunity} is enabled.
 */
@Mixin(Entity.class)
public abstract class CorpseCarryMixin {
	@Inject(method = "startRiding(Lnet/minecraft/world/entity/Entity;ZZ)Z", at = @At("HEAD"), cancellable = true)
	private void mejtacorpse$refuseRiding(Entity vehicle, boolean force, boolean sendEventAndTriggers, CallbackInfoReturnable<Boolean> cir) {
		CorpseManager manager = MejtaCorpse.managerOrNull();
		ConfigHandle config = MejtaCorpse.config();
		if (manager != null && config != null && config.get(CorpseSettings.CARRYON_IMMUNITY)
				&& manager.isCorpseEntity((Entity) (Object) this)) {
			cir.setReturnValue(false);
		}
	}
}
