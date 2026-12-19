package com.mejta.mejtaquests;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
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
 * claims completed rewards, rerolls daily quests, and provides {@code /quests admin reset <player>} and
 * {@code /quests admin reload}.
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
				.then(Commands.literal("reroll")
						.then(Commands.argument("quest", StringArgumentType.word())
								.suggests(QuestCommands::suggestRerollableDaily)
								.executes(QuestCommands::reroll)))
				.then(Commands.literal("vote")
						.executes(QuestCommands::voteStatus)
						.then(Commands.argument("option", IntegerArgumentType.integer(1, CommunityGoalService.VOTE_OPTIONS))
								.executes(QuestCommands::vote)))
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
		printSection(player, service, daily, data);

		player.sendSystemMessage(Component.literal("=== Weekly Quests ")
				.withStyle(ChatFormatting.LIGHT_PURPLE)
				.append(Component.literal("(resets in " + QuestPeriod.formatDuration(QuestPeriod.timeUntilWeeklyReset(now)) + ")")
						.withStyle(ChatFormatting.GRAY))
				.append(Component.literal(" ===").withStyle(ChatFormatting.LIGHT_PURPLE)));
		printSection(player, service, weekly, data);

		int streak = data.effectiveDailyStreak(service.currentDailyPeriod());
		int maxRerolls = service.maxRerolls(player.getUUID());
		int remaining = service.remainingRerolls(player.getUUID());
		player.sendSystemMessage(Component.literal("Daily Streak: ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal(streak + " day" + (streak == 1 ? "" : "s")).withStyle(ChatFormatting.GOLD))
				.append(Component.literal(" | Rerolls: ").withStyle(ChatFormatting.GRAY))
				.append(Component.literal(remaining + "/" + maxRerolls).withStyle(remaining > 0 ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY)));

		List<QuestDefinition> chain = service.activeChainFor(player.getUUID());
		if (!chain.isEmpty()) {
			player.sendSystemMessage(Component.literal("=== Quest Chains ===").withStyle(ChatFormatting.LIGHT_PURPLE));
			printSection(player, service, chain, data);
		}

		CommunityGoalService community = service.communityGoal();
		if (community.isEnabled()) {
			CommunityGoalService.GoalState goal = community.currentGoal();
			if (goal.phase() == CommunityGoalService.Phase.VOTING) {
				player.sendSystemMessage(Component.literal("Community Event Vote (" + CommunityGoalService.formatTime(
						goal.voteEndMillis() - community.nowMillis()) + " left): ").withStyle(ChatFormatting.AQUA));
				for (int i = 0; i < goal.options().size(); i++) {
					CommunityGoalService.EventTemplate t = CommunityGoalService.templateById(goal.options().get(i));
					if (t != null) {
						player.sendSystemMessage(Component.literal("  [" + (i + 1) + "] " + t.title() + " - " + t.instructions())
								.withStyle(ChatFormatting.GRAY));
					}
				}
			} else if (goal.phase() == CommunityGoalService.Phase.ACTIVE) {
				player.sendSystemMessage(Component.literal("Community Event: ").withStyle(ChatFormatting.AQUA)
						.append(Component.literal(goal.title() + " ").withStyle(ChatFormatting.WHITE))
						.append(QuestMenus.progressBar(goal.progress(), goal.targetAmount()))
						.append(Component.literal(" " + CommunityGoalService.formatTime(goal.eventEndMillis() - community.nowMillis()))
								.withStyle(ChatFormatting.GRAY)));
			} else if (goal.completed()) {
				player.sendSystemMessage(Component.literal("Community Event: " + goal.title() + " completed!")
						.withStyle(ChatFormatting.GREEN));
			}
		}

		long ready = service.countClaimable(player);
		if (ready > 0) {
			player.sendSystemMessage(Component.literal("You have " + ready + " reward(s) ready! Run /quests claim or open /quests.")
					.withStyle(ChatFormatting.GREEN));
		}
		return daily.size() + weekly.size();
	}

	private static void printSection(ServerPlayer player, QuestService service, List<QuestDefinition> quests, PlayerQuestData data) {
		if (quests.isEmpty()) {
			player.sendSystemMessage(Component.literal("  (none configured)").withStyle(ChatFormatting.GRAY));
			return;
		}
		for (QuestDefinition q : quests) {
			PlayerQuestData.QuestEntry entry = data.entry(q);
			String status = entry.claimed() ? "[CLAIMED]" : entry.isCompleted(q.required()) ? "[READY]" : "";
			ChatFormatting statusColor = entry.claimed() ? ChatFormatting.DARK_GREEN : ChatFormatting.YELLOW;
			player.sendSystemMessage(Component.literal("  " + q.difficulty().badge() + " ").withStyle(q.difficulty().color())
					.append(Component.literal(q.title() + " ").withStyle(ChatFormatting.AQUA))
					.append(QuestMenus.progressBar(entry.progress(), q.required()))
					.append(Component.literal(" \u2022 " + service.formatRewardDisplay(q)).withStyle(ChatFormatting.GRAY))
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

	private static int reroll(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		QuestService service = MejtaQuests.service();
		String questId = StringArgumentType.getString(c, "quest");
		QuestService.RerollResult res = service.reroll(player, questId);
		switch (res.outcome()) {
			case REROLLED -> {
				player.sendSystemMessage(Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
						.append(Component.literal("Rerolled ").withStyle(ChatFormatting.GREEN))
						.append(Component.literal(res.replaced().title()).withStyle(ChatFormatting.GRAY))
						.append(Component.literal(" -> ").withStyle(ChatFormatting.GREEN))
						.append(Component.literal(res.replacement() != null ? res.replacement().title() : "new quest")
								.withStyle(ChatFormatting.AQUA))
						.append(Component.literal(" (" + res.remainingRerolls() + " reroll(s) left today).")
								.withStyle(ChatFormatting.YELLOW)));
				return 1;
			}
			case NO_REROLLS_LEFT -> c.getSource().sendFailure(Component.literal(
					res.maxRerolls() <= 0
							? "You do not have the daily quest reroll perk."
							: "You have used all " + res.maxRerolls() + " daily reroll(s) today."));
			case ALREADY_COMPLETED -> c.getSource().sendFailure(Component.literal("You cannot reroll a completed quest."));
			case NOT_DAILY -> c.getSource().sendFailure(Component.literal("Only active daily quests can be rerolled."));
			case NOT_ACTIVE -> c.getSource().sendFailure(Component.literal("Quest '" + questId + "' is not one of your active daily quests."));
			case NO_ALTERNATIVES -> c.getSource().sendFailure(Component.literal("No unused daily quests remain in the pool today."));
			case SAVE_FAILED -> c.getSource().sendFailure(Component.literal("Could not save reroll right now; please try again."));
			case DISABLED -> c.getSource().sendFailure(Component.literal("Quests are currently disabled."));
		}
		return 0;
	}

	private static int voteStatus(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		CommunityGoalService community = MejtaQuests.service().communityGoal();
		if (!community.isEnabled()) {
			player.sendSystemMessage(Component.literal("Community events are disabled.").withStyle(ChatFormatting.GRAY));
			return 0;
		}
		CommunityGoalService.GoalState state = community.currentGoal();
		if (state.phase() != CommunityGoalService.Phase.VOTING) {
			player.sendSystemMessage(Component.literal("[Community Event] " + (state.phase() == CommunityGoalService.Phase.ACTIVE
					? state.title() + " is active [" + state.progress() + "/" + state.targetAmount() + "]"
					: "No vote is open right now.")).withStyle(ChatFormatting.GRAY));
			return 0;
		}
		player.sendSystemMessage(Component.literal("Vote for the next community event (" + CommunityGoalService.formatTime(
				state.voteEndMillis() - community.nowMillis()) + " left): /quests vote <1-" + state.options().size() + ">")
				.withStyle(ChatFormatting.AQUA));
		for (int i = 0; i < state.options().size(); i++) {
			CommunityGoalService.EventTemplate t = CommunityGoalService.templateById(state.options().get(i));
			if (t != null) {
				player.sendSystemMessage(Component.literal(" [" + (i + 1) + "] " + t.title() + " - " + t.instructions())
						.withStyle(ChatFormatting.WHITE));
			}
		}
		return 1;
	}

	private static int vote(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
		ServerPlayer player = c.getSource().getPlayerOrException();
		int option = IntegerArgumentType.getInteger(c, "option");
		CommunityGoalService community = MejtaQuests.service().communityGoal();
		if (!community.isEnabled() || !community.vote(player.getUUID(), option)) {
			player.sendSystemMessage(Component.literal("That vote cannot be counted right now.").withStyle(ChatFormatting.RED));
			return 0;
		}
		CommunityGoalService.EventTemplate t = community.voteOptions().stream().skip(option - 1).findFirst().orElse(null);
		player.sendSystemMessage(Component.literal("Vote counted" + (t != null ? " for " + t.title() : "") + ".")
				.withStyle(ChatFormatting.GREEN));
		return 1;
	}

	private static int restartEvent(CommandContext<CommandSourceStack> c) {
		CommunityGoalService community = MejtaQuests.service().communityGoal();
		if (!community.isEnabled()) {
			c.getSource().sendFailure(Component.literal("Community events are disabled."));
			return 0;
		}
		community.restart(c.getSource().getServer());
		c.getSource().sendSuccess(() -> Component.literal("Community event restarted: a new 5-minute vote is open.")
				.withStyle(ChatFormatting.GREEN), true);
		return 1;
	}

	private static CompletableFuture<Suggestions> suggestRerollableDaily(
			CommandContext<CommandSourceStack> c, SuggestionsBuilder builder) {
		ServerPlayer player = c.getSource().getPlayer();
		if (player == null) {
			return builder.buildFuture();
		}
		QuestService service = MejtaQuests.service();
		PlayerQuestData data = service.playerData(player);
		List<String> ids = service.activeDailyFor(player).stream()
				.filter(q -> !data.entry(q).claimed() && !data.entry(q).isCompleted(q.required()))
				.map(QuestDefinition::id)
				.toList();
		return SharedSuggestionProvider.suggest(ids, builder);
	}

	private static ArgumentBuilder<CommandSourceStack, ?> admin() {
		return Commands.literal("admin")
				.requires(MejtaCoreAPI.requires(QuestPermissions.ADMIN))
				.then(Commands.literal("event")
						.then(Commands.literal("restart").executes(QuestCommands::restartEvent)))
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
		MejtaQuests.service().communityGoal().onConfigReload(c.getSource().getServer());
		int daily = MejtaQuests.service().activeDaily().size();
		int weekly = MejtaQuests.service().activeWeekly().size();
		String warnSuffix = crateWarnings.isEmpty() ? "" : " (" + crateWarnings.size() + " missing crate warning(s) logged)";
		c.getSource().sendSuccess(() -> Component.literal("Reloaded MejtaQuests: " + total
				+ " quest(s) in pool (" + daily + " daily active, " + weekly + " weekly active)" + warnSuffix + "."), true);
		return total;
	}
}
