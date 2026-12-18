package com.mejta.mejtacore.ranks;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtacore.permissions.PermissionRegistry;

/** {@code /mejtaadmin rank}: list, inspect, get, set and clear players' ranks. Works for offline players. */
public final class RankCommands {
	private static final SuggestionProvider<CommandSourceStack> RANKS = (ctx, builder) -> {
		for (Rank rank : Ranks.get().ranks()) {
			builder.suggest(rank.id());
		}
		return builder.buildFuture();
	};

	private RankCommands() {
	}

	public static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("rank")
				.requires(MejtaCoreAPI.requires(PermissionRegistry.RANKS_MANAGE))
				.executes(RankCommands::usage)
				.then(Commands.literal("ranks").executes(RankCommands::showRanks))
				.then(Commands.literal("list").executes(RankCommands::list))
				.then(Commands.literal("get")
						.then(Commands.argument("player", GameProfileArgument.gameProfile())
								.executes(RankCommands::get)))
				.then(Commands.literal("set")
						.then(Commands.argument("player", GameProfileArgument.gameProfile())
								.then(Commands.argument("rank", StringArgumentType.word()).suggests(RANKS)
										.executes(RankCommands::set))))
				.then(Commands.literal("clear")
						.then(Commands.argument("player", GameProfileArgument.gameProfile())
								.executes(RankCommands::clear)));
	}

	private static int usage(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String names = Ranks.get().ranks().stream().map(Rank::id).collect(Collectors.joining(", "));
		source.sendSystemMessage(Component.literal("Rank commands (ranks: " + names + "):").withStyle(ChatFormatting.GOLD));
		line(source, "/mejtaadmin rank ranks", "configured ranks, weights, inheritance and permissions count");
		line(source, "/mejtaadmin rank list", "every player with a stored rank");
		line(source, "/mejtaadmin rank get <player>", "a player's rank and how they got it");
		line(source, "/mejtaadmin rank set <player> <rank>", "set it; works offline, e.g. from Discord or a store");
		line(source, "/mejtaadmin rank clear <player>", "back to default (" + Ranks.get().defaultRank().displayName() + ")");
		int hours = Ranks.get().playtimeHours();
		String ptRank = Ranks.get().playtimeRankId();
		source.sendSystemMessage(Component.literal(hours > 0 && !ptRank.isEmpty()
				? " Default players earn '" + ptRank + "' after " + hours + " hours of playtime (ranks.playtime_hours)."
				: " Automatic playtime rank promotion is off (ranks.playtime_hours = 0).").withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int showRanks(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		List<Rank> desc = new ArrayList<>(Ranks.get().ranks());
		Collections.reverse(desc);
		source.sendSystemMessage(Component.literal("Configured ranks (" + desc.size() + ", highest weight first):").withStyle(ChatFormatting.GOLD));
		for (Rank rank : desc) {
			String parent = rank.parent() == null ? "none" : rank.parent();
			int effPerms = Ranks.get().effectivePermissions(rank).size();
			source.sendSystemMessage(Component.literal(" [" + rank.weight() + "] ").withStyle(ChatFormatting.DARK_GRAY)
					.append(Ranks.get().prefix(rank))
					.append(Component.literal((rank.prefix().isEmpty() ? "" : " ") + rank.id() + " (" + rank.displayName() + ")")
							.withStyle(ChatFormatting.WHITE))
					.append(Component.literal("  parent=" + parent + " perms=" + effPerms).withStyle(ChatFormatting.GRAY)));
		}
		return desc.size();
	}

	private static int list(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		Map<UUID, RankRecord> all = Ranks.get().all();
		String defId = Ranks.get().defaultRank().id();
		List<Rank> desc = new ArrayList<>(Ranks.get().ranks());
		Collections.reverse(desc);
		long ranked = all.values().stream().filter(r -> !r.rankId().equals(defId)).count();
		source.sendSystemMessage(Component.literal(ranked + " player(s) with a non-default rank:").withStyle(ChatFormatting.GOLD));
		for (Rank rank : desc) {
			if (rank.id().equals(defId)) {
				continue;
			}
			for (RankRecord record : all.values()) {
				if (record.rankId().equals(rank.id())) {
					source.sendSystemMessage(Component.literal(" ").append(Ranks.get().prefix(rank)).append(" ")
							.append(Component.literal(record.name()).withStyle(ChatFormatting.WHITE))
							.append(Component.literal("  " + how(record)).withStyle(ChatFormatting.DARK_GRAY)));
				}
			}
		}
		return (int) ranked;
	}

	private static int get(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		CommandSourceStack source = ctx.getSource();
		for (NameAndId profile : profiles(ctx)) {
			Rank rank = Ranks.get().rank(profile.id());
			String detail = Ranks.get().record(profile.id()).map(RankCommands::how).orElse("default");
			source.sendSystemMessage(Component.literal(profile.name() + ": ").withStyle(ChatFormatting.GOLD)
					.append(Ranks.get().prefix(rank))
					.append(Component.literal((rank.prefix().isEmpty() ? "" : " ") + rank.displayName() + " [" + rank.id() + "]")
							.withStyle(ChatFormatting.WHITE))
					.append(Component.literal("  (" + detail + ")").withStyle(ChatFormatting.GRAY)));
		}
		return 1;
	}

	private static int set(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		CommandSourceStack source = ctx.getSource();
		String typed = StringArgumentType.getString(ctx, "rank");
		Rank rank = Ranks.get().findRank(typed).orElse(null);
		if (rank == null) {
			String valid = Ranks.get().ranks().stream().map(Rank::id).collect(Collectors.joining(", "));
			source.sendFailure(Component.literal("Unknown rank '" + typed + "'; valid ranks: " + valid));
			return 0;
		}
		String defId = Ranks.get().defaultRank().id();
		int count = 0;
		for (NameAndId profile : profiles(ctx)) {
			Ranks.get().set(source.getServer(), MejtaCoreAPI.actor(source), profile.id(), profile.name(), rank, RankRecord.STAFF);
			ServerPlayer online = source.getServer().getPlayerList().getPlayer(profile.id());
			if (online != null) {
				online.sendSystemMessage(rank.id().equals(defId)
						? Component.literal("Your rank is now " + rank.displayName() + ".").withStyle(ChatFormatting.GRAY)
						: Component.literal("Your rank is now ").withStyle(ChatFormatting.GREEN)
								.append(rank.prefix().isEmpty() ? Component.literal(rank.displayName()) : Ranks.get().prefix(rank))
								.append(Component.literal(". Thank you for supporting the server!").withStyle(ChatFormatting.GREEN)));
			}
			String name = profile.name();
			source.sendSuccess(() -> Component.literal(name + " is now " + rank.displayName()
					+ (online == null ? " (offline: applies when they join)" : "") + "."), false);
			count++;
		}
		return count;
	}

	private static int clear(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		CommandSourceStack source = ctx.getSource();
		int count = 0;
		for (NameAndId profile : profiles(ctx)) {
			Ranks.get().clear(source.getServer(), MejtaCoreAPI.actor(source), profile.id(), profile.name());
			String name = profile.name();
			source.sendSuccess(() -> Component.literal(name + " is back to " + Ranks.get().defaultRank().displayName()
					+ "; nothing is stored for them."), false);
			count++;
		}
		return count;
	}

	private static Collection<NameAndId> profiles(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		return GameProfileArgument.getGameProfiles(ctx, "player");
	}

	private static String how(RankRecord record) {
		String when = record.sinceMillis() > 0 ? " since " + new SimpleDateFormat("yyyy-MM-dd").format(new Date(record.sinceMillis())) : "";
		String origin = switch (record.source()) {
			case RankRecord.PLAYTIME -> "earned by playtime";
			case RankRecord.DISCORD -> "synced from Discord";
			default -> "set by " + record.source();
		};
		return origin + when;
	}

	private static void line(CommandSourceStack source, String command, String description) {
		source.sendSystemMessage(Component.literal(" " + command).withStyle(ChatFormatting.YELLOW)
				.append(Component.literal(" - " + description).withStyle(ChatFormatting.GRAY)));
	}
}
