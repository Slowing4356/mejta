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
import com.mejta.mejtaquests.MejtaQuests;
import com.mejta.mejtaquests.QuestPermissions;
import com.mejta.mejtaquests.QuestService;
import com.mejta.mejtaquests.data.PlayerQuestData;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestPeriod;

/**
 * Interactive chest GUI for {@code /quests}, built with MejtaCore's {@link ServerMenu} so it works for
 * vanilla clients and MejtaCore clients alike.
 */
public final class QuestMenus {
	private static final int BAR_SEGMENTS = 16;

	private QuestMenus() {
	}

	public static void open(ServerPlayer player) {
		QuestService service = MejtaQuests.service();
		List<QuestDefinition> daily = service.activeDailyFor(player);
		List<QuestDefinition> weekly = service.activeWeeklyFor(player);
		int extraDaily = service.extraDailySlots(player.getUUID());
		int extraWeekly = service.extraWeeklySlots(player.getUUID());

		ServerMenu.Builder menu = ServerMenu.builder(Component.literal("Daily & Weekly Quests"), 5);

		// Row 0: Daily header
		menu.icon(4, () -> {
			Instant now = service.now();
			PlayerQuestData data = service.playerData(player);
			long claimed = daily.stream().filter(q -> data.entry(q).claimed()).count();
			List<Component> lore = new ArrayList<>();
			lore.add(MenuIcons.line("Resets in: " + QuestPeriod.formatDuration(QuestPeriod.timeUntilDailyReset(now))));
			lore.add(MenuIcons.line("Claimed: " + claimed + " / " + daily.size()));
			if (extraDaily > 0) {
				lore.add(Component.literal("Rank bonus: +" + extraDaily + " daily slot" + (extraDaily == 1 ? "" : "s"))
						.withStyle(ChatFormatting.YELLOW));
			}
			return MenuIcons.of(Items.SUNFLOWER,
					Component.literal("Daily Quests").withStyle(ChatFormatting.GOLD),
					lore);
		});

		// Row 1 (slots 9..17): Daily quests
		placeQuestsRow(menu, 9, daily, player, service);

		// Row 2: Weekly header
		menu.icon(22, () -> {
			Instant now = service.now();
			PlayerQuestData data = service.playerData(player);
			long claimed = weekly.stream().filter(q -> data.entry(q).claimed()).count();
			List<Component> lore = new ArrayList<>();
			lore.add(MenuIcons.line("Resets in: " + QuestPeriod.formatDuration(QuestPeriod.timeUntilWeeklyReset(now))));
			lore.add(MenuIcons.line("Claimed: " + claimed + " / " + weekly.size()));
			if (extraWeekly > 0) {
				lore.add(Component.literal("Rank bonus: +" + extraWeekly + " weekly slot" + (extraWeekly == 1 ? "" : "s"))
						.withStyle(ChatFormatting.YELLOW));
			}
			return MenuIcons.of(Items.NETHER_STAR,
					Component.literal("Weekly Quests").withStyle(ChatFormatting.LIGHT_PURPLE),
					lore);
		});

		// Row 3 (slots 27..35): Weekly quests
		placeQuestsRow(menu, 27, weekly, player, service);

		// Row 4 (slots 36..44): Controls bar
		menu.button(39, () -> {
			long ready = service.countClaimable(player);
			if (ready > 0) {
				return MenuIcons.of(Items.EMERALD,
						Component.literal("Claim All (" + ready + ")").withStyle(ChatFormatting.GREEN),
						Component.literal("Click to claim all completed quest rewards").withStyle(ChatFormatting.YELLOW));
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
					MenuIcons.line("Rewards: " + (service.isCratesActive() ? "MejtaCrates keys" : "Direct item rewards")));
		});

		menu.closeButton(44);
		menu.fillEmpty()
				.refreshEvery(20)
				.validWhile(p -> MejtaCoreAPI.hasPermission(p, QuestPermissions.USE))
				.open(player);
	}

	private static void placeQuestsRow(ServerMenu.Builder menu, int rowStart, List<QuestDefinition> quests,
			ServerPlayer player, QuestService service) {
		if (quests.isEmpty()) {
			menu.icon(rowStart + 4, () -> MenuIcons.of(Items.BARRIER,
					Component.literal("No quests configured").withStyle(ChatFormatting.GRAY)));
			return;
		}
		int count = Math.min(9, quests.size());
		int[] slots = centeredSlots(rowStart, count);
		for (int i = 0; i < count; i++) {
			QuestDefinition quest = quests.get(i);
			menu.button(slots[i], () -> questIcon(player, service, quest), click -> {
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

	private static ItemStack questIcon(ServerPlayer player, QuestService service, QuestDefinition quest) {
		PlayerQuestData.QuestEntry entry = service.playerData(player).entry(quest);
		boolean claimed = entry.claimed();
		boolean claimable = entry.isClaimable(quest.required());

		Item item = claimed ? Items.LIME_STAINED_GLASS_PANE : resolveIcon(quest.icon());
		MutableComponent title = Component.literal(quest.title()).withStyle(
				claimed ? ChatFormatting.DARK_GREEN : claimable ? ChatFormatting.GREEN : ChatFormatting.GOLD);
		if (claimable) {
			title.append(Component.literal(" [CLAIM!]").withStyle(ChatFormatting.YELLOW));
		} else if (claimed) {
			title.append(Component.literal(" [CLAIMED]").withStyle(ChatFormatting.DARK_GREEN));
		}

		List<Component> lore = new ArrayList<>();
		if (!quest.description().isEmpty()) {
			lore.add(MenuIcons.line(quest.description()));
		}
		lore.add(Component.literal(quest.cycle().displayName() + " \u2022 " + quest.type().displayName()).withStyle(ChatFormatting.DARK_AQUA));
		lore.add(progressBar(entry.progress(), quest.required()));
		String rewardText = quest.targetsMejtaCrates() && !service.isCratesActive() && quest.hasFallbackItem()
				? quest.fallbackCount() + "x " + prettyItemId(quest.fallbackItem())
				: quest.rewardLabel();
		lore.add(Component.literal("Reward: ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal(rewardText).withStyle(ChatFormatting.AQUA)));
		if (claimable) {
			lore.add(Component.literal("Click to claim reward!").withStyle(ChatFormatting.YELLOW));
		} else if (claimed) {
			lore.add(Component.literal("Reward claimed for this cycle").withStyle(ChatFormatting.DARK_GREEN));
		} else {
			lore.add(Component.literal("In progress").withStyle(ChatFormatting.DARK_GRAY));
		}
		return MenuIcons.of(item, title, lore);
	}

	public static MutableComponent progressBar(int progress, int required) {
		int clamped = Math.max(0, Math.min(progress, required));
		int filled = required <= 0 ? BAR_SEGMENTS : (int) Math.round((double) clamped / required * BAR_SEGMENTS);
		int pct = required <= 0 ? 100 : (int) Math.floor((double) clamped * 100.0 / required);
		String done = "|".repeat(Math.max(0, Math.min(filled, BAR_SEGMENTS)));
		String todo = ".".repeat(Math.max(0, BAR_SEGMENTS - done.length()));
		return Component.literal("[").withStyle(ChatFormatting.DARK_GRAY)
				.append(Component.literal(done).withStyle(ChatFormatting.GREEN))
				.append(Component.literal(todo).withStyle(ChatFormatting.GRAY))
				.append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal(clamped + "/" + required + " (" + pct + "%)")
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

	private static String prettyItemId(String id) {
		int colon = id.indexOf(':');
		String path = colon >= 0 ? id.substring(colon + 1) : id;
		return path.replace('_', ' ');
	}
}
