package com.mejta.mejtacore.chat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.permissions.PermissionRegistry;

/**
 * {@code /joinmsg}: lets supporters with {@code mejtacore.joinmsg} customize their join and leave messages.
 */
public final class JoinMessageCommands {
	private JoinMessageCommands() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		if (dispatcher.getRoot().getChild("joinmsg") != null) {
			return;
		}
		dispatcher.register(Commands.literal("joinmsg")
				.requires(MejtaCoreAPI.requires(PermissionRegistry.JOIN_MSG))
				.executes(JoinMessageCommands::view)
				.then(Commands.literal("view").executes(JoinMessageCommands::view))
				.then(Commands.literal("set")
						.then(Commands.argument("message", StringArgumentType.greedyString())
								.executes(ctx -> set(ctx, true))))
				.then(Commands.literal("leave")
						.then(Commands.argument("message", StringArgumentType.greedyString())
								.executes(ctx -> set(ctx, false))))
				.then(Commands.literal("clear").executes(JoinMessageCommands::clear)));
	}

	private static int view(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer player = ctx.getSource().getPlayer();
		if (player == null) {
			ctx.getSource().sendFailure(Component.literal("Only players can use /joinmsg."));
			return 0;
		}
		ChatManager.PlayerChatPrefs prefs = ChatManager.get().prefs(player.getUUID());
		player.sendSystemMessage(Component.literal("Custom join/leave messages:").withStyle(ChatFormatting.GOLD));
		player.sendSystemMessage(Component.literal(" Join: ").withStyle(ChatFormatting.GRAY)
				.append(prefs.joinMessage().isEmpty()
						? Component.literal("(default)").withStyle(ChatFormatting.DARK_GRAY)
						: ChatManager.get().formatForPlayer(player, prefs.joinMessage())));
		player.sendSystemMessage(Component.literal(" Leave: ").withStyle(ChatFormatting.GRAY)
				.append(prefs.leaveMessage().isEmpty()
						? Component.literal("(default)").withStyle(ChatFormatting.DARK_GRAY)
						: ChatManager.get().formatForPlayer(player, prefs.leaveMessage())));
		player.sendSystemMessage(Component.literal(" Use /joinmsg set <text>, /joinmsg leave <text>, or /joinmsg clear.")
				.withStyle(ChatFormatting.DARK_GRAY));
		return 1;
	}

	private static int set(CommandContext<CommandSourceStack> ctx, boolean join) {
		ServerPlayer player = ctx.getSource().getPlayer();
		if (player == null) {
			ctx.getSource().sendFailure(Component.literal("Only players can use /joinmsg."));
			return 0;
		}
		String msg = StringArgumentType.getString(ctx, "message").trim();
		int max = ChatManager.get().maxJoinMsgLength();
		if (msg.isEmpty() || msg.length() > max) {
			ctx.getSource().sendFailure(Component.literal("Message must be between 1 and " + max + " characters."));
			return 0;
		}
		if (join) {
			ChatManager.get().setJoinMessage(player.getUUID(), msg);
		} else {
			ChatManager.get().setLeaveMessage(player.getUUID(), msg);
		}
		Component preview = join
				? ChatManager.get().joinMessage(player).orElse(Component.literal(msg))
				: ChatManager.get().leaveMessage(player).orElse(Component.literal(msg));
		player.sendSystemMessage(Component.literal((join ? "Join" : "Leave") + " message updated! Preview: ")
				.withStyle(ChatFormatting.GREEN).append(preview));
		return 1;
	}

	private static int clear(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer player = ctx.getSource().getPlayer();
		if (player == null) {
			ctx.getSource().sendFailure(Component.literal("Only players can use /joinmsg."));
			return 0;
		}
		ChatManager.get().clearJoinLeave(player.getUUID());
		player.sendSystemMessage(Component.literal("Custom join/leave messages cleared.").withStyle(ChatFormatting.GREEN));
		return 1;
	}
}
