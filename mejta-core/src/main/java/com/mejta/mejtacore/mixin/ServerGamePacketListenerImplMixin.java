package com.mejta.mejtacore.mixin;

import java.util.Optional;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;

import com.mejta.mejtacore.chat.ChatManager;

/**
 * Replaces vanilla leave messages with MejtaCore's formatted / custom leave messages, composing cleanly with
 * MejtaUtils's vanish leave-hiding wrapper.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
	@Shadow
	public ServerPlayer player;

	@WrapOperation(method = "removePlayerFromWorld", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
	private void mejtacore$customLeaveMessage(PlayerList list, Component message, boolean overlay, Operation<Void> original) {
		Optional<Component> custom = ChatManager.get().leaveMessage(this.player);
		original.call(list, custom.orElse(message), overlay);
	}
}
