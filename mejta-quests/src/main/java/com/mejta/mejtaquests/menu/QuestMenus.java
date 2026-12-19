package com.mejta.mejtaquests.menu;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.menu.MenuIcons;
import com.mejta.mejtacore.api.menu.ServerMenu;
import com.mejta.mejtaquests.CommunityGoalService;
import com.mejta.mejtaquests.MejtaQuests;
import com.mejta.mejtaquests.QuestPermissions;
import com.mejta.mejtaquests.QuestService;
import com.mejta.mejtaquests.QuestSettings;
import com.mejta.mejtaquests.data.PlayerQuestData;
import com.mejta.mejtaquests.data.QuestCycle;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestDifficulty;
import com.mejta.mejtaquests.data.QuestPeriod;

/**
 * Interactive chest GUI for {@code /quests}, built with MejtaCore's {@link ServerMenu} so it works for
 * vanilla clients and MejtaCore clients alike.
 */
public final class QuestMenus {
	private static final int BAR_SEGMENTS = 10;

	private QuestMenus() {
	}

	public static void open(ServerPlayer player) {
		QuestService service = MejtaQuests.service();
		List<QuestDefinition> daily = service.activeDailyFor(player);
		List<QuestDefinition> weekly = service.activeWeeklyFor(player);
		List<QuestDefinition> chain = service.activeChainFor(player.getUUID());
		int extraDaily = service.extraDailySlots(player.getUUID());
		int extraWeekly = service.extraWeeklySlots(player.getUUID());

		ServerMenu.Builder menu = ServerMenu.builder(Component.literal("Quests, Chains & Community"), 6);

		// Row 0: Daily header
		menu.icon(4, () -> {
			Instant now = service.now();
			PlayerQuestData data = service.playerData(player);
			List<QuestDefinition> currentDaily = service.activeDailyFor(player);
			long claimed = currentDaily.stream().filter(q -> data.entry(q).claimed()).count();
			List<Component> lore = new ArrayList<>();
			lore.add(MenuIcons.line("Resets in: " + QuestPeriod.formatDuration(QuestPeriod.timeUntilDailyReset(now))));
			lore.add(MenuIcons.line("Claimed: " + claimed + " / " + currentDaily.size()));
			if (extraDaily > 0) {
				lore.add(Component.literal("Rank bonus: +" + extraDaily + " daily slot" + (extraDaily == 1 ? "" : "s"))
						.withStyle(ChatFormatting.YELLOW));
			}
			return MenuIcons.of(Items.SUNFLOWER,
					Component.literal("Daily Quests").withStyle(ChatFormatting.GOLD),
					lore);
		});

		// Row 1 (slots 9..17): Daily quests
		placeQuestsRow(menu, 9, QuestCycle.DAILY, daily.size(), player, service);

		// Row 2: Weekly header
		menu.icon(22, () -> {
			Instant now = service.now();
			PlayerQuestData data = service.playerData(player);
			List<QuestDefinition> currentWeekly = service.activeWeeklyFor(player);
			long claimed = currentWeekly.stream().filter(q -> data.entry(q).claimed()).count();
			List<Component> lore = new ArrayList<>();
			lore.add(MenuIcons.line("Resets in: " + QuestPeriod.formatDuration(QuestPeriod.timeUntilWeeklyReset(now))));
			lore.add(MenuIcons.line("Claimed: " + claimed + " / " + currentWeekly.size()));
			if (extraWeekly > 0) {
				lore.add(Component.literal("Rank bonus: +" + extraWeekly + " weekly slot" + (extraWeekly == 1 ? "" : "s"))
						.withStyle(ChatFormatting.YELLOW));
			}
			return MenuIcons.of(Items.NETHER_STAR,
					Component.literal("Weekly Quests").withStyle(ChatFormatting.LIGHT_PURPLE),
					lore);
		});

		// Row 3 (slots 27..35): Weekly quests
		placeQuestsRow(menu, 27, QuestCycle.WEEKLY, weekly.size(), player, service);

		// Row 4 (slots 36..44): Controls & status bar
		menu.icon(37, () -> streakAndRerollsIcon(player, service));

		menu.button(39, () -> {
			long ready = service.countClaimable(player);
			if (ready > 0) {
				return MenuIcons.of(Items.EMERALD,
						Component.literal("Claim All (" + ready + ")").withStyle(ChatFormatting.GREEN),
						Component.literal("Click to claim all completed rewards").withStyle(ChatFormatting.YELLOW));
			}
			return MenuIcons.of(Items.GRAY_DYE,
					Component.literal("No Rewards Ready").withStyle(ChatFormatting.GRAY),
					MenuIcons.line("Complete quests above to unlock rewards"));
		}, click -> {
			int claimed = service.claimAll(click.player());
			if (claimed == 0) {
				click.player().sendSystemMessage(Component.literal("You have no completed quest rewards ready to claim.")
						.withStyle(ChatFormatting.GRAY));
			}
			click.menu().refresh();
		});

		menu.icon(40, () -> {
			Instant now = service.now();
			return MenuIcons.of(Items.BOOK,
					Component.literal("Quest Info").withStyle(ChatFormatting.AQUA),
					MenuIcons.line("Daily reset: " + QuestPeriod.formatDuration(QuestPeriod.timeUntilDailyReset(now)) + " (00:00 UTC)"),
					MenuIcons.line("Weekly reset: " + QuestPeriod.formatDuration(QuestPeriod.timeUntilWeeklyReset(now)) + " (Monday UTC)"),
					MenuIcons.line("Rewards: " + (service.isCratesActive() ? "MejtaCrates keys" : "Direct item rewards")
							+ (service.isEconomyAvailable() ? " + Coins" : "")));
		});

		menu.icon(41, () -> communityGoalIcon(service));

		// Row 5 (slots 45..53): story chain quests
		placeQuestsRow(menu, 45, QuestCycle.CHAIN, chain.size(), player, service);

		menu.closeButton(44);
		menu.fillEmpty()
				.refreshEvery(20)
				.validWhile(p -> MejtaCoreAPI.hasPermission(p, QuestPermissions.USE))
				.open(player);
	}

	private static List<QuestDefinition> activeFor(QuestService service, QuestCycle cycle, ServerPlayer player) {
		return switch (cycle) {
			case DAILY -> service.activeDailyFor(player);
			case WEEKLY -> service.activeWeeklyFor(player);
			case CHAIN -> service.activeChainFor(player.getUUID());
		};
	}

	private static void placeQuestsRow(ServerMenu.Builder menu, int rowStart, QuestCycle cycle, int initialCount,
			ServerPlayer player, QuestService service) {
		if (initialCount <= 0) {
			if (cycle == QuestCycle.CHAIN) {
				return;
			}
			menu.icon(rowStart + 4, () -> MenuIcons.of(Items.BARRIER,
					Component.literal("No quests configured").withStyle(ChatFormatting.GRAY)));
			return;
		}
		int count = Math.min(9, initialCount);
		int[] slots = centeredSlots(rowStart, count);
		for (int i = 0; i < count; i++) {
			final int index = i;
			menu.button(slots[i], () -> {
				List<QuestDefinition> current = activeFor(service, cycle, player);
				if (index >= current.size()) {
					return MenuIcons.of(Items.GRAY_STAINED_GLASS_PANE, Component.empty());
				}
				return questIcon(player, service, current.get(index));
			}, click -> {
				List<QuestDefinition> current = activeFor(service, cycle, click.player());
				if (index >= current.size()) {
					click.menu().close();
					return;
				}
				QuestDefinition quest = current.get(index);
				if (cycle == QuestCycle.DAILY && click.type().isShift()) {
					handleRerollClick(click.player(), service, quest);
					click.menu().refresh();
					return;
				}
				QuestService.ClaimOutcome outcome = service.claim(click.player(), quest.id());
				switch (outcome) {
					case CLAIMED -> click.menu().refresh();
					case NOT_COMPLETED -> click.player().sendSystemMessage(
							Component.literal("Quest '" + quest.title() + "' is not completed yet.").withStyle(ChatFormatting.GRAY));
					case ALREADY_CLAIMED -> click.player().sendSystemMessage(
							Component.literal("You already claimed '" + quest.title() + "' for this cycle.").withStyle(ChatFormatting.GRAY));
					case SAVE_FAILED -> click.player().sendSystemMessage(
							Component.literal("Could not save your claim right now; please try again.").withStyle(ChatFormatting.RED));
					case DISABLED -> click.player().sendSystemMessage(
							Component.literal("Quests are currently disabled.").withStyle(ChatFormatting.RED));
					case NOT_ACTIVE -> click.menu().close();
				}
			});
		}
	}

	private static void handleRerollClick(ServerPlayer player, QuestService service, QuestDefinition quest) {
		QuestService.RerollResult res = service.reroll(player, quest.id());
		switch (res.outcome()) {
			case REROLLED -> player.sendSystemMessage(Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
					.append(Component.literal("Rerolled ").withStyle(ChatFormatting.GREEN))
					.append(Component.literal(res.replaced().title()).withStyle(ChatFormatting.GRAY))
					.append(Component.literal(" -> ").withStyle(ChatFormatting.GREEN))
					.append(Component.literal(res.replacement() != null ? res.replacement().title() : "new quest").withStyle(ChatFormatting.AQUA))
					.append(Component.literal(" (" + res.remainingRerolls() + " left today).").withStyle(ChatFormatting.YELLOW)));
			case NO_REROLLS_LEFT -> player.sendSystemMessage(Component.literal(
					res.maxRerolls() <= 0
							? "You don't have daily quest rerolls unlocked."
							: "You have used all " + res.maxRerolls() + " daily reroll(s) today.")
					.withStyle(ChatFormatting.RED));
			case ALREADY_COMPLETED -> player.sendSystemMessage(
					Component.literal("You cannot reroll a quest that is already completed.").withStyle(ChatFormatting.GRAY));
			case NO_ALTERNATIVES -> player.sendSystemMessage(
					Component.literal("No unused daily quests remain in the pool today.").withStyle(ChatFormatting.GRAY));
			case NOT_DAILY -> player.sendSystemMessage(
					Component.literal("Only daily quests can be rerolled.").withStyle(ChatFormatting.GRAY));
			case SAVE_FAILED -> player.sendSystemMessage(
					Component.literal("Could not save your reroll right now; please try again.").withStyle(ChatFormatting.RED));
			case DISABLED -> player.sendSystemMessage(
					Component.literal("Quests are currently disabled.").withStyle(ChatFormatting.RED));
			case NOT_ACTIVE -> player.sendSystemMessage(
					Component.literal("That quest is no longer active.").withStyle(ChatFormatting.GRAY));
		}
	}

	private static ItemStack questIcon(ServerPlayer player, QuestService service, QuestDefinition quest) {
		PlayerQuestData.QuestEntry entry = service.playerData(player).entry(quest);
		boolean claimed = entry.claimed();
		boolean claimable = entry.isClaimable(quest.required());
		QuestDifficulty difficulty = quest.difficulty();

		Item item = claimed ? Items.LIME_STAINED_GLASS_PANE : resolveIcon(quest.icon());
		MutableComponent title = Component.literal(quest.title()).withStyle(
				claimed ? ChatFormatting.DARK_GREEN : claimable ? ChatFormatting.GREEN : ChatFormatting.GOLD);
		if (claimable) {
			title.append(Component.literal(" [CLAIM!]").withStyle(ChatFormatting.YELLOW));
		} else if (claimed) {
			title.append(Component.literal(" [CLAIMED]").withStyle(ChatFormatting.DARK_GREEN));
		}

		List<Component> lore = new ArrayList<>();
		lore.add(Component.literal(difficulty.badge()).withStyle(difficulty.color())
				.append(Component.literal(" \u2022 " + quest.type().displayName()).withStyle(ChatFormatting.DARK_AQUA)));
		if (!quest.description().isEmpty()) {
			lore.add(MenuIcons.line(quest.description()));
		}
		lore.add(progressBar(entry.progress(), quest.required()));
		lore.add(Component.literal("Reward: ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal(service.formatRewardDisplay(quest)).withStyle(ChatFormatting.AQUA)));
		if (claimable) {
			lore.add(Component.literal("Click to claim!").withStyle(ChatFormatting.YELLOW));
		} else if (claimed) {
			lore.add(Component.literal("Claimed for this cycle").withStyle(ChatFormatting.DARK_GREEN));
		} else if (quest.cycle() == QuestCycle.DAILY && service.remainingRerolls(player.getUUID()) > 0) {
			lore.add(Component.literal("Shift-click to reroll (" + service.remainingRerolls(player.getUUID()) + " left)")
					.withStyle(ChatFormatting.YELLOW));
		} else {
			lore.add(Component.literal("In progress").withStyle(ChatFormatting.DARK_GRAY));
		}
		return MenuIcons.of(item, title, lore);
	}

	private static ItemStack streakAndRerollsIcon(ServerPlayer player, QuestService service) {
		PlayerQuestData data = service.playerData(player);
		String today = service.currentDailyPeriod();
		int streak = data.effectiveDailyStreak(today);
		boolean doneToday = today.equals(data.lastCompletedDay());
		int maxRerolls = service.maxRerolls(player.getUUID());
		int remaining = service.remainingRerolls(player.getUUID());
		String day3 = QuestService.prettyName(service.config().get(QuestSettings.STREAK_DAY3_CRATE));
		String day7 = QuestService.prettyName(service.config().get(QuestSettings.STREAK_DAY7_CRATE));

		List<Component> lore = new ArrayList<>();
		lore.add(Component.literal("Daily Streak: ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal(streak + " day" + (streak == 1 ? "" : "s"))
						.withStyle(streak > 0 ? ChatFormatting.GOLD : ChatFormatting.WHITE))
				.append(Component.literal(doneToday ? " (Today complete!)" : " (Claim all dailies today)")
						.withStyle(doneToday ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY)));
		lore.add(MenuIcons.line("Day 3 Bonus: 1x " + day3 + " Key"));
		lore.add(MenuIcons.line("Day 7+ Bonus: 1x " + day7 + " Key"));
		if (maxRerolls > 0) {
			lore.add(Component.literal("Daily Rerolls: ").withStyle(ChatFormatting.GRAY)
					.append(Component.literal(remaining + "/" + maxRerolls + " left")
							.withStyle(remaining > 0 ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY)));
		} else {
			lore.add(MenuIcons.line("Daily Rerolls: 0 (rank perk)"));
		}
		return MenuIcons.of(Items.BLAZE_POWDER,
				Component.literal("Streak & Rerolls").withStyle(ChatFormatting.GOLD),
				lore);
	}

	private static ItemStack communityGoalIcon(QuestService service) {
		CommunityGoalService community = service.communityGoal();
		if (!community.isEnabled()) {
			return MenuIcons.of(Items.GRAY_DYE,
					Component.literal("Community Event").withStyle(ChatFormatting.GRAY),
					MenuIcons.line("Currently disabled"));
		}
		CommunityGoalService.GoalState goal = community.currentGoal();
		String crateName = QuestService.prettyName(community.configuredCrate());
		List<Component> lore = new ArrayList<>();
		if (goal.phase() == CommunityGoalService.Phase.VOTING) {
			lore.add(MenuIcons.line("Vote in chat or with /quests vote <1-" + goal.options().size() + ">:"));
			for (int i = 0; i < goal.options().size(); i++) {
				CommunityGoalService.EventTemplate t = CommunityGoalService.templateById(goal.options().get(i));
				if (t != null) {
					lore.add(Component.literal(" [" + (i + 1) + "] " + t.title()).withStyle(ChatFormatting.YELLOW));
				}
			}
			lore.add(MenuIcons.line("Voting ends in " + CommunityGoalService.formatTime(goal.voteEndMillis() - community.nowMillis())));
			return MenuIcons.of(Items.BEACON, Component.literal("Community Event Vote").withStyle(ChatFormatting.AQUA), lore);
		}
		if (goal.phase() == CommunityGoalService.Phase.ACTIVE) {
			lore.add(Component.literal(goal.title()).withStyle(ChatFormatting.YELLOW));
			lore.add(progressBar(goal.progress(), goal.targetAmount()));
			lore.add(MenuIcons.line("Ends in " + CommunityGoalService.formatTime(goal.eventEndMillis() - community.nowMillis())));
			int minPercent = Math.max(0, Math.min(100, service.config().get(QuestSettings.COMMUNITY_MIN_CONTRIBUTION_PERCENT)));
			lore.add(Component.literal("Reward: ").withStyle(ChatFormatting.GRAY)
					.append(Component.literal("Top 3 eligible: 1x " + crateName + " Key + shared coin pool (min " + minPercent + "%)")
							.withStyle(ChatFormatting.AQUA)));
			lore.add(MenuIcons.line(goal.contributors().size() + " contributor(s) so far"));
			return MenuIcons.of(Items.BEACON, Component.literal("Community Event Active").withStyle(ChatFormatting.AQUA), lore);
		}
		if (goal.phase() == CommunityGoalService.Phase.COMPLETED) {
			lore.add(Component.literal(goal.title()).withStyle(ChatFormatting.YELLOW));
			lore.add(Component.literal("COMPLETED! Rewards paid to contributors.").withStyle(ChatFormatting.GREEN));
			lore.add(MenuIcons.line("Next vote in " + CommunityGoalService.formatTime(goal.nextVoteMillis() - community.nowMillis())));
			return MenuIcons.of(Items.EMERALD_BLOCK, Component.literal("Community Event Complete").withStyle(ChatFormatting.GREEN), lore);
		}
		lore.add(MenuIcons.line(goal.phase() == CommunityGoalService.Phase.EXPIRED
				? "Last event expired without finishing."
				: "No event running right now."));
		lore.add(MenuIcons.line("Next vote in " + CommunityGoalService.formatTime(goal.nextVoteMillis() - community.nowMillis())));
		return MenuIcons.of(Items.CLOCK, Component.literal("Community Event").withStyle(ChatFormatting.GRAY), lore);
	}

	public static MutableComponent progressBar(int progress, int required) {
		int clamped = Math.max(0, Math.min(progress, required));
		int filled = required <= 0 ? BAR_SEGMENTS : (int) Math.round((double) clamped / required * BAR_SEGMENTS);
		String done = "|".repeat(Math.max(0, Math.min(filled, BAR_SEGMENTS)));
		String todo = ".".repeat(Math.max(0, BAR_SEGMENTS - done.length()));
		return Component.literal("[").withStyle(ChatFormatting.DARK_GRAY)
				.append(Component.literal(done).withStyle(ChatFormatting.GREEN))
				.append(Component.literal(todo).withStyle(ChatFormatting.GRAY))
				.append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal(clamped + "/" + required)
						.withStyle(clamped >= required ? ChatFormatting.GREEN : ChatFormatting.WHITE));
	}

	private static int[] centeredSlots(int rowStart, int count) {
		return switch (count) {
			case 1 -> new int[] {rowStart + 4};
			case 2 -> new int[] {rowStart + 3, rowStart + 5};
			case 3 -> new int[] {rowStart + 2, rowStart + 4, rowStart + 6};
			case 4 -> new int[] {rowStart + 1, rowStart + 3, rowStart + 5, rowStart + 7};
			case 5 -> new int[] {rowStart + 2, rowStart + 3, rowStart + 4, rowStart + 5, rowStart + 6};
			default -> {
				int start = rowStart + (9 - count) / 2;
				int[] out = new int[count];
				for (int i = 0; i < count; i++) {
					out[i] = start + i;
				}
				yield out;
			}
		};
	}

	private static Item resolveIcon(String iconId) {
		Identifier id = Identifier.tryParse(iconId);
		if (id != null) {
			Item found = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
			if (found != null && found != Items.AIR) {
				return found;
			}
		}
		return Items.PAPER;
	}
}
