package com.mejta.mejtaquests;

import java.time.Instant;
import java.util.List;

import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditEntry;
import com.mejta.mejtacore.api.audit.AuditOutcome;
import com.mejta.mejtaquests.data.PlayerQuestData;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestPeriod;
import com.mejta.mejtaquests.menu.QuestMenus;

/**
 * {@code /quests} (and alias {@code /quest}): opens the chest GUI, lists active daily/weekly quests,
 * claims completed rewards, and provides {@code /quests admin reset <player>} and {@code /quests admin reload}.
 */
public final class QuestCommands {
	private QuestCommands() {
	}

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQuests.ID, "quests", (root, ctx) -> buildRoot(root));
		MejtaCoreAPI.registerRootCommand(MejtaQuests.ID, "quest", (root, ctx) -> buildRoot(root));
	}

	private static void buildRoot(LiteralArgumentBuilder<CommandSourceStack> root) {
		root.requires(MejtaCoreAPI.requires(QuestPermissions.USE))
				.executes(c -> {
					ServerPlayer player = c.getSource().getPlayerOrException();
					QuestMenus.open(player);
					return 1;
				})
				.then(Commands.literal("list").executes(QuestCommands::list))
				.then(Commands.literal("claim").executes(QuestCommands::claimAll))
				.then(admin());
	}

	private static int list(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		QuestService service = MejtaQuests.service();
		PlayerQuestData data = service.playerData(player);
		Instant now = service.now();

		List<QuestDefinition> daily = service.activeDailyFor(player);
		List<QuestDefinition> weekly = service.activeWeeklyFor(player);

		player.sendSystemMessage(Component.literal("=== Daily Quests ")
				.withStyle(ChatFormatting.GOLD)
				.append(Component.literal("(resets in " + QuestPeriod.formatDuration(QuestPeriod.timeUntilDailyReset(now)) + ")")
						.withStyle(ChatFormatting.GRAY))
				.append(Component.literal(" ===").withStyle(ChatFormatting.GOLD)));
		printSection(player, daily, data);

		player.sendSystemMessage(Component.literal("=== Weekly Quests ")
				.withStyle(ChatFormatting.LIGHT_PURPLE)
				.append(Component.literal("(resets in " + QuestPeriod.formatDuration(QuestPeriod.timeUntilWeeklyReset(now)) + ")")
						.withStyle(ChatFormatting.GRAY))
				.append(Component.literal(" ===").withStyle(ChatFormatting.LIGHT_PURPLE)));
		printSection(player, weekly, data);

		long ready = service.countClaimable(player);
		if (ready > 0) {
			player.sendSystemMessage(Component.literal("You have " + ready + " reward(s) ready! Run /quests claim or open /quests.")
					.withStyle(ChatFormatting.GREEN));
		}
		return daily.size() + weekly.size();
	}

	private static void printSection(ServerPlayer player, List<QuestDefinition> quests, PlayerQuestData data) {
		if (quests.isEmpty()) {
			player.sendSystemMessage(Component.literal("  (none configured)").withStyle(ChatFormatting.GRAY));
			return;
		}
		for (QuestDefinition q : quests) {
			PlayerQuestData.QuestEntry entry = data.entry(q);
			String status = entry.claimed() ? "[CLAIMED]" : entry.isCompleted(q.required()) ? "[READY]" : "";
			ChatFormatting statusColor = entry.claimed() ? ChatFormatting.DARK_GREEN : ChatFormatting.YELLOW;
			player.sendSystemMessage(Component.literal("  " + q.title() + " ").withStyle(ChatFormatting.AQUA)
					.append(QuestMenus.progressBar(entry.progress(), q.required()))
					.append(status.isEmpty() ? Component.empty() : Component.literal(" " + status).withStyle(statusColor)));
		}
	}

	private static int claimAll(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		QuestService service = MejtaQuests.service();
		if (!service.isEnabled()) {
			c.getSource().sendFailure(Component.literal("Quests are currently disabled."));
			return 0;
		}
		int claimed = service.claimAll(player);
		if (claimed == 0) {
			c.getSource().sendSystemMessage(Component.literal("You have no completed quest rewards ready to claim.")
					.withStyle(ChatFormatting.GRAY));
		}
		return claimed;
	}

	private static ArgumentBuilder<CommandSourceStack, ?> admin() {
		return Commands.literal("admin")
				.requires(MejtaCoreAPI.requires(QuestPermissions.ADMIN))
				.then(Commands.literal("reset")
						.then(Commands.argument("player", GameProfileArgument.gameProfile())
								.executes(QuestCommands::resetPlayer)))
				.then(Commands.literal("reload").executes(QuestCommands::reload));
	}

	private static int resetPlayer(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		QuestService service = MejtaQuests.service();
		CommandSourceStack source = c.getSource();
		int count = 0;
		for (NameAndId profile : GameProfileArgument.getGameProfiles(c, "player")) {
			boolean ok = service.resetPlayer(profile.id(), profile.name());
			MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaQuests.ID, "quest.reset")
					.actor(MejtaCoreAPI.actor(source))
					.target(profile.id(), profile.name())
					.outcome(ok ? AuditOutcome.SUCCESS : AuditOutcome.FAILED)
					.build());
			if (ok) {
				count++;
				source.sendSuccess(() -> Component.literal("Reset daily and weekly quest progress for " + profile.name() + "."), true);
			} else {
				source.sendFailure(Component.literal("Could not reset quest progress for " + profile.name() + ": storage error."));
			}
		}
		return count;
	}

	private static int reload(CommandContext<CommandSourceStack> c) {
		MejtaQuests.config().reload();
		int total = MejtaQuests.service().reloadPool();
		List<String> crateWarnings = MejtaQuests.service().validateCrates();
		int daily = MejtaQuests.service().activeDaily().size();
		int weekly = MejtaQuests.service().activeWeekly().size();
		String warnSuffix = crateWarnings.isEmpty() ? "" : " (" + crateWarnings.size() + " missing crate warning(s) logged)";
		c.getSource().sendSuccess(() -> Component.literal("Reloaded MejtaQuests: " + total
				+ " quest(s) in pool (" + daily + " daily active, " + weekly + " weekly active)" + warnSuffix + "."), true);
		return total;
	}
}
