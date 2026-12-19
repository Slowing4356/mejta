package com.mejta.mejtacore.mixin;

import java.net.SocketAddress;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.network.Connection;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.OutgoingChatMessage;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;

import com.mejta.mejtacore.chat.ChatManager;
import com.mejta.mejtacore.queue.PriorityQueue;

/**
 * Hooks {@link PlayerList} for:
 * <ol>
 *   <li>Priority Queue soft slots above {@code max-players} ({@code mejtacore.queue.priority})</li>
 *   <li>Custom formatted join messages ({@code mejtacore.joinmsg}), composing cleanly with MejtaUtils vanish</li>
 *   <li>Built-in chat formatter with prefixes, hover tooltips, colors, hex and gradients (runs after Fabric's
 *       {@code ServerMessageEvents.CHAT_MESSAGE} so addons like MejtaDiscord still receive chat)</li>
 * </ol>
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
	@Shadow
	@Final
	private MinecraftServer server;

	@Shadow
	@Final
	private List<ServerPlayer> players;

	@Shadow
	public abstract int getMaxPlayers();

	@Shadow
	public abstract void broadcastSystemMessage(Component message, boolean overlay);

	@WrapOperation(method = "canPlayerLogin", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;canBypassPlayerLimit(Lnet/minecraft/server/players/NameAndId;)Z"))
	private boolean mejtacore$allowPriorityQueue(PlayerList list, NameAndId profile, Operation<Boolean> original) {
		if (original.call(list, profile)) {
			return true;
		}
		return PriorityQueue.allowPrioritySlot(this.server, profile, this.players.size(), this.getMaxPlayers());
	}

	@Inject(method = "canPlayerLogin", at = @At("RETURN"), cancellable = true)
	private void mejtacore$customServerFullMessage(SocketAddress address, NameAndId profile, CallbackInfoReturnable<Component> cir) {
		Component result = cir.getReturnValue();
		if (result != null && result.getContents() instanceof TranslatableContents tc
				&& "multiplayer.disconnect.server_full".equals(tc.getKey())) {
			PriorityQueue.fullMessage().ifPresent(cir::setReturnValue);
		}
	}

	@WrapOperation(method = "placeNewPlayer", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
	private void mejtacore$customJoinMessage(PlayerList list, Component message, boolean overlay, Operation<Void> original,
			Connection connection, ServerPlayer joining, CommonListenerCookie cookie) {
		Optional<Component> custom = ChatManager.get().joinMessage(joining);
		original.call(list, custom.orElse(message), overlay);
	}

	@Inject(method = "broadcastChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Ljava/util/function/Predicate;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/chat/ChatType$Bound;)V",
			at = @At("HEAD"), cancellable = true)
	private void mejtacore$formatPlayerChat(PlayerChatMessage message, Predicate<ServerPlayer> shouldFilter,
			ServerPlayer sender, ChatType.Bound bound, CallbackInfo ci) {
		if (sender == null || !ChatManager.get().isChatFormattingEnabled()) {
			return;
		}
		Component formatted = ChatManager.get().formatChatMessage(sender, message.signedContent());
		for (ServerPlayer recipient : this.players) {
			if (ChatManager.get().canDeliver(sender, recipient)) {
				recipient.sendSystemMessage(formatted, false);
			}
		}
		ci.cancel();
	}

	@WrapOperation(method = "broadcastChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Ljava/util/function/Predicate;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/chat/ChatType$Bound;)V",
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/server/level/ServerPlayer;sendChatMessage(Lnet/minecraft/network/chat/OutgoingChatMessage;ZLnet/minecraft/network/chat/ChatType$Bound;)V"))
	private void mejtacore$filterChatRecipients(ServerPlayer recipient, OutgoingChatMessage message, boolean filtered, ChatType.Bound bound,
			Operation<Void> original, PlayerChatMessage originalMessage, Predicate<ServerPlayer> shouldFilter, ServerPlayer sender,
			ChatType.Bound originalBound) {
		if (sender != null && !ChatManager.get().canDeliver(sender, recipient)) {
			return;
		}
		original.call(recipient, message, filtered, bound);
	}
}
