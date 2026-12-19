package com.mejta.mejtaquests.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.player.Player;

import com.mejta.mejtaquests.MejtaQuests;

/** Counts tamed animals for {@code BREED_TAME} quests and community events. */
@Mixin(TamableAnimal.class)
public abstract class TamableAnimalMixin {
	@Inject(method = "tame", at = @At("RETURN"))
	private void mejtaquests$afterTame(Player player, CallbackInfo ci) {
		if (!(player instanceof ServerPlayer sp)) {
			return;
		}
		TamableAnimal animal = (TamableAnimal) (Object) this;
		if (!animal.isTame()) {
			return;
		}
		var service = MejtaQuests.serviceOrNull();
		if (service != null) {
			String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(animal.getType()).toString();
			service.onTamed(sp, entityId);
		}
	}
}
