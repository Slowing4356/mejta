package com.mejta.mejtaqol.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.CombatTracker;

import com.mejta.mejtaqol.cosmetic.DeathMsgCommand;

/** Substitutes a player's custom {@code /deathmsg} when enabled, permitted, and set. */
@Mixin(ServerPlayer.class)
public abstract class DeathMessageMixin {
	@WrapOperation(
			method = "die",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/damagesource/CombatTracker;getDeathMessage()Lnet/minecraft/network/chat/Component;")
	)
	private Component mejtaqol$customDeathMessage(CombatTracker tracker, Operation<Component> original) {
		Component vanilla = original.call(tracker);
		Component custom = DeathMsgCommand.formatDeathMessage((ServerPlayer) (Object) this);
		return custom != null ? custom : vanilla;
	}
}
