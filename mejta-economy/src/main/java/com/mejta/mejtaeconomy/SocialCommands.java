package com.mejta.mejtaeconomy;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.item.ItemStack;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaeconomy.data.MailMessage;

/** Player commands for {@link SocialService}: {@code /trade}, {@code /mail} and {@code /ignore}. */
public final class SocialCommands {
	private static final SimpleCommandExceptionType ONE_PLAYER = new SimpleCommandExceptionType(Component.literal("Name exactly one player"));

	private SocialCommands() {
	}

	public static void register(SocialService social) {
		MejtaCoreAPI.registerRootCommand(EconomyCommands.SOURCE, "trade", (root, ctx) -> root
				.requires(MejtaCoreAPI.requires(EconomyPermissions.TRADE))
				.executes(c -> tradeStatus(c.getSource().getPlayerOrException(), social))
				.then(Commands.literal("accept")
						.then(Commands.argument("player", EntityArgument.player()).executes(c -> acceptTrade(c, social))))
				.then(Commands.literal("deny")
						.then(Commands.argument("player", EntityArgument.player()).executes(c -> denyTrade(c, social))))
				.then(Commands.literal("offer")
						.executes(c -> offer(c, social, 0))
						.then(Commands.argument("amount", IntegerArgumentType.integer(1, 100_000))
								.executes(c -> offer(c, social, IntegerArgumentType.getInteger(c, "amount")))))
				.then(Commands.literal("clear").executes(c -> clearOffers(c, social)))
				.then(Commands.literal("confirm").executes(c -> confirmTrade(c, social)))
				.then(Commands.literal("cancel").executes(c -> cancelTrade(c, social)))
				.then(Commands.argument("player", EntityArgument.player()).executes(c -> requestTrade(c, social))));

		MejtaCoreAPI.registerRootCommand(EconomyCommands.SOURCE, "mail", (root, ctx) -> root
				.requires(MejtaCoreAPI.requires(EconomyPermissions.MAIL))
				.executes(c -> listMail(c.getSource().getPlayerOrException(), social))
				.then(Commands.literal("send")
						.then(Commands.argument("player", GameProfileArgument.gameProfile())
								.then(Commands.argument("message", StringArgumentType.greedyString())
										.executes(c -> sendMail(c, social)))))
				.then(Commands.literal("read")
						.then(Commands.argument("id", IntegerArgumentType.integer(1))
								.executes(c -> readMail(c, social))))
				.then(Commands.literal("delete")
						.then(Commands.argument("id", IntegerArgumentType.integer(1))
								.executes(c -> deleteMail(c, social))))
				.then(Commands.literal("clear").executes(c -> clearMail(c, social))));

		MejtaCoreAPI.registerRootCommand(EconomyCommands.SOURCE, "ignore", (root, ctx) -> root
				.requires(MejtaCoreAPI.requires(EconomyPermissions.IGNORE))
				.executes(c -> listIgnored(c.getSource().getPlayerOrException(), social))
				.then(Commands.literal("list").executes(c -> listIgnored(c.getSource().getPlayerOrException(), social)))
				.then(Commands.literal("add")
						.then(Commands.argument("player", GameProfileArgument.gameProfile()).executes(c -> ignore(c, social, true))))
				.then(Commands.literal("remove")
						.then(Commands.argument("player", GameProfileArgument.gameProfile()).executes(c -> ignore(c, social, false))))
				.then(Commands.argument("player", GameProfileArgument.gameProfile()).executes(c -> ignore(c, social, null))));
	}

	// ---------------------------------------------------------------- trade

	private static int tradeStatus(ServerPlayer player, SocialService social) {
		Optional<SocialService.TradeSession> found = social.sessionOf(player.getUUID());
		if (found.isEmpty()) {
			Optional<String> pending = social.pendingRequestName(player.getUUID());
			player.sendSystemMessage(Component.literal(pending.isPresent()
					? name(pending.get()) + " sent you a trade request. Use /trade accept " + pending.get() + "."
					: "No open trade. Use /trade <player>, then /trade offer (holding an item), and /trade confirm.")
					.withStyle(ChatFormatting.GRAY));
			return 0;
		}
		SocialService.TradeSession s = found.get();
		boolean isA = s.playerA.equals(player.getUUID());
		player.sendSystemMessage(Component.literal("Trade with " + s.otherName(player.getUUID()) + ":")
				.withStyle(ChatFormatting.GOLD));
		List<ItemStack> mine = isA ? s.offerA : s.offerB;
		List<ItemStack> theirs = isA ? s.offerB : s.offerA;
		player.sendSystemMessage(Component.literal("  You offer (" + (s.confirmedBy(player.getUUID()) ? "confirmed" : "not confirmed") + "): ")
				.withStyle(ChatFormatting.GRAY).append(describe(mine)));
		player.sendSystemMessage(Component.literal("  They offer (" + (s.confirmedBy(s.other(player.getUUID())) ? "confirmed" : "not confirmed") + "): ")
				.withStyle(ChatFormatting.GRAY).append(describe(theirs)));
		player.sendSystemMessage(Component.literal("  /trade offer [amount] | /trade clear | /trade confirm | /trade cancel")
				.withStyle(ChatFormatting.DARK_GRAY));
		return 1;
	}

	private static String name(String value) {
		return value == null ? "?" : value;
	}

	private static Component describe(List<ItemStack> stacks) {
		if (stacks.isEmpty()) {
			return Component.literal("nothing").withStyle(ChatFormatting.DARK_GRAY);
		}
		StringBuilder b = new StringBuilder();
		for (ItemStack s : stacks) {
			if (b.length() > 0) {
				b.append(", ");
			}
			b.append(s.getCount()).append("x ").append(s.getHoverName().getString());
		}
		return Component.literal(b.toString()).withStyle(ChatFormatting.WHITE);
	}

	private static int requestTrade(CommandContext<CommandSourceStack> c, SocialService social) throws CommandSyntaxException {
		ServerPlayer from = c.getSource().getPlayerOrException();
		ServerPlayer to = EntityArgument.getPlayer(c, "player");
		Optional<String> error = social.requestTrade(from, to);
		if (error.isPresent()) {
			c.getSource().sendFailure(Component.literal(error.get()));
			return 0;
		}
		from.sendSystemMessage(Component.literal("Trade request sent to " + to.getGameProfile().name() + ".").withStyle(ChatFormatting.GREEN));
		String accept = "/trade accept " + from.getGameProfile().name();
		String deny = "/trade deny " + from.getGameProfile().name();
		to.sendSystemMessage(Component.literal("[Trade] ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(from.getGameProfile().name() + " wants to trade. ").withStyle(ChatFormatting.GRAY))
				.append(button("[Accept]", accept, ChatFormatting.GREEN))
				.append(Component.literal(" "))
				.append(button("[Deny]", deny, ChatFormatting.RED)));
		return 1;
	}

	private static int acceptTrade(CommandContext<CommandSourceStack> c, SocialService social) throws CommandSyntaxException {
		ServerPlayer accepter = c.getSource().getPlayerOrException();
		ServerPlayer requester = EntityArgument.getPlayer(c, "player");
		Optional<String> error = social.acceptTrade(accepter, requester);
		if (error.isPresent()) {
			c.getSource().sendFailure(Component.literal(error.get()));
			return 0;
		}
		return 1;
	}

	private static int denyTrade(CommandContext<CommandSourceStack> c, SocialService social) throws CommandSyntaxException {
		ServerPlayer target = c.getSource().getPlayerOrException();
		ServerPlayer requester = EntityArgument.getPlayer(c, "player");
		social.denyTrade(target, requester);
		requester.sendSystemMessage(Component.literal(target.getGameProfile().name() + " declined your trade request.")
				.withStyle(ChatFormatting.YELLOW));
		target.sendSystemMessage(Component.literal("Trade request declined.").withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int offer(CommandContext<CommandSourceStack> c, SocialService social, int amount) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		Optional<String> error = social.addOffer(player, amount);
		if (error.isPresent()) {
			c.getSource().sendFailure(Component.literal(error.get()));
			return 0;
		}
		return 1;
	}

	private static int clearOffers(CommandContext<CommandSourceStack> c, SocialService social) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		Optional<String> error = social.clearOffers(player);
		if (error.isPresent()) {
			c.getSource().sendFailure(Component.literal(error.get()));
			return 0;
		}
		return 1;
	}

	private static int confirmTrade(CommandContext<CommandSourceStack> c, SocialService social) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		Optional<String> error = social.confirmTrade(player);
		if (error.isPresent()) {
			c.getSource().sendFailure(Component.literal(error.get()));
			return 0;
		}
		return 1;
	}

	private static int cancelTrade(CommandContext<CommandSourceStack> c, SocialService social) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		if (social.sessionOf(player.getUUID()).isEmpty()) {
			c.getSource().sendFailure(Component.literal("You are not in a trade."));
			return 0;
		}
		social.cancelTrade(player, "You cancelled the trade.");
		return 1;
	}

	// ---------------------------------------------------------------- mail

	private static int listMail(ServerPlayer player, SocialService social) {
		List<MailMessage> inbox = social.inbox(player.getUUID());
		if (inbox.isEmpty()) {
			player.sendSystemMessage(Component.literal("Your mailbox is empty.").withStyle(ChatFormatting.GRAY));
			return 0;
		}
		player.sendSystemMessage(Component.literal("Your mail (" + inbox.size() + ", " + social.unreadCount(player.getUUID()) + " unread):")
				.withStyle(ChatFormatting.GOLD));
		int shown = 0;
		for (int i = inbox.size() - 1; i >= 0 && shown < 20; i--, shown++) {
			MailMessage m = inbox.get(i);
			MutableComponent line = Component.literal((m.read() ? "  " : "  * ")).withStyle(m.read() ? ChatFormatting.GRAY : ChatFormatting.YELLOW)
					.append(Component.literal("#" + m.id() + " ").withStyle(ChatFormatting.AQUA))
					.append(Component.literal("from " + m.fromName() + " ").withStyle(ChatFormatting.WHITE))
					.append(Component.literal("(" + ago(m.millis()) + "): ").withStyle(ChatFormatting.DARK_GRAY))
					.append(Component.literal(preview(m.text())).withStyle(m.read() ? ChatFormatting.GRAY : ChatFormatting.WHITE))
					.append(Component.literal(" "))
					.append(button("[Read]", "/mail read " + m.id(), ChatFormatting.GREEN));
			player.sendSystemMessage(line);
		}
		if (inbox.size() > shown) {
			player.sendSystemMessage(Component.literal("  ... and " + (inbox.size() - shown) + " older message(s). /mail clear removes all.")
					.withStyle(ChatFormatting.DARK_GRAY));
		}
		return inbox.size();
	}

	private static int sendMail(CommandContext<CommandSourceStack> c, SocialService social) throws CommandSyntaxException {
		ServerPlayer sender = c.getSource().getPlayerOrException();
		NameAndId target = oneProfile(c);
		String text = StringArgumentType.getString(c, "message");
		Optional<String> error = social.sendMail(sender.getUUID(), sender.getGameProfile().name(), target.id(), target.name(), text);
		if (error.isPresent()) {
			c.getSource().sendFailure(Component.literal(error.get()));
			return 0;
		}
		sender.sendSystemMessage(Component.literal("Mail sent to " + target.name() + ".").withStyle(ChatFormatting.GREEN));
		ServerPlayer online = c.getSource().getServer().getPlayerList().getPlayer(target.id());
		if (online != null) {
			online.sendSystemMessage(Component.literal("You have new mail from " + sender.getGameProfile().name() + ". Use /mail.")
					.withStyle(ChatFormatting.AQUA));
		}
		return 1;
	}

	private static int readMail(CommandContext<CommandSourceStack> c, SocialService social) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		int id = IntegerArgumentType.getInteger(c, "id");
		Optional<MailMessage> found = social.inbox(player.getUUID()).stream().filter(m -> m.id() == id).findFirst();
		if (found.isEmpty()) {
			c.getSource().sendFailure(Component.literal("No mail with number " + id + "."));
			return 0;
		}
		MailMessage m = found.get();
		if (!social.markRead(player.getUUID(), id)) {
			player.sendSystemMessage(Component.literal("Could not save read state.").withStyle(ChatFormatting.RED));
		}
		player.sendSystemMessage(Component.literal("Mail #" + m.id() + " from " + m.fromName() + " (" + ago(m.millis()) + "):")
				.withStyle(ChatFormatting.GOLD));
		player.sendSystemMessage(Component.literal("  " + m.text()).withStyle(ChatFormatting.WHITE));
		player.sendSystemMessage(Component.literal("  ").append(suggestButton("[Reply]", "/mail send " + m.fromName() + " ", ChatFormatting.AQUA))
				.append(Component.literal(" ")).append(button("[Delete]", "/mail delete " + m.id(), ChatFormatting.RED)));
		return 1;
	}

	private static int deleteMail(CommandContext<CommandSourceStack> c, SocialService social) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		int id = IntegerArgumentType.getInteger(c, "id");
		if (!social.deleteMail(player.getUUID(), id)) {
			c.getSource().sendFailure(Component.literal("No mail with number " + id + "."));
			return 0;
		}
		player.sendSystemMessage(Component.literal("Deleted mail #" + id + ".").withStyle(ChatFormatting.GREEN));
		return 1;
	}

	private static int clearMail(CommandContext<CommandSourceStack> c, SocialService social) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		int cleared = social.clearMail(player.getUUID());
		player.sendSystemMessage(Component.literal(cleared == 0 ? "Your mailbox was already empty." : "Cleared " + cleared + " message(s).")
				.withStyle(ChatFormatting.GREEN));
		return cleared;
	}

	// ---------------------------------------------------------------- ignore

	private static int listIgnored(ServerPlayer player, SocialService social) {
		Map<UUID, String> ignored = social.ignoredBy(player.getUUID());
		if (ignored.isEmpty()) {
			player.sendSystemMessage(Component.literal("You have not ignored anyone.").withStyle(ChatFormatting.GRAY));
			return 0;
		}
		player.sendSystemMessage(Component.literal("Ignored players (" + ignored.size() + "): " + String.join(", ", ignored.values()))
				.withStyle(ChatFormatting.GOLD));
		player.sendSystemMessage(Component.literal("Use /ignore <player> to toggle or /ignore remove <player>.").withStyle(ChatFormatting.DARK_GRAY));
		return ignored.size();
	}

	private static int ignore(CommandContext<CommandSourceStack> c, SocialService social, Boolean setTo) throws CommandSyntaxException {
		ServerPlayer viewer = c.getSource().getPlayerOrException();
		NameAndId target = oneProfile(c);
		if (target.id().equals(viewer.getUUID())) {
			c.getSource().sendFailure(Component.literal("You cannot ignore yourself."));
			return 0;
		}
		boolean currently = social.isIgnoring(viewer.getUUID(), target.id());
		boolean want = setTo != null ? setTo : !currently;
		if (currently != want) {
			social.toggleIgnore(viewer.getUUID(), target.id(), target.name());
		}
		viewer.sendSystemMessage(Component.literal(want ? "Now ignoring " + target.name() + "." : "No longer ignoring " + target.name() + ".")
				.withStyle(want ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
		return 1;
	}

	// ---------------------------------------------------------------- helpers

	private static NameAndId oneProfile(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		Collection<NameAndId> profiles = GameProfileArgument.getGameProfiles(c, "player");
		if (profiles.size() != 1) {
			throw ONE_PLAYER.create();
		}
		return profiles.iterator().next();
	}

	private static MutableComponent button(String label, String command, ChatFormatting color) {
		return Component.literal(label).withStyle(style -> style.withColor(color)
				.withClickEvent(new ClickEvent.RunCommand(command))
				.withHoverEvent(new HoverEvent.ShowText(Component.literal(command))));
	}

	private static MutableComponent suggestButton(String label, String command, ChatFormatting color) {
		return Component.literal(label).withStyle(style -> style.withColor(color)
				.withClickEvent(new ClickEvent.SuggestCommand(command))
				.withHoverEvent(new HoverEvent.ShowText(Component.literal(command))));
	}

	private static String preview(String text) {
		String clean = text.replace('\n', ' ');
		return clean.length() <= 48 ? clean : clean.substring(0, 45) + "...";
	}

	private static String ago(long millis) {
		long minutes = Math.max(0, (System.currentTimeMillis() - millis) / 60_000L);
		if (minutes < 1) {
			return "just now";
		}
		if (minutes < 60) {
			return minutes + "m ago";
		}
		long hours = minutes / 60;
		if (hours < 48) {
			return hours + "h ago";
		}
		return (hours / 24) + "d ago";
	}
}
