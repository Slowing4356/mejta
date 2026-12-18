package com.mejta.mejtadiscord.sync;

import java.util.Collection;
import java.util.Optional;
import java.util.function.Supplier;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditEntry;
import com.mejta.mejtacore.api.audit.AuditOutcome;
import com.mejta.mejtadiscord.DiscordPermissions;
import com.mejta.mejtadiscord.MejtaDiscord;

/**
 * Registers {@code /link} and {@code /unlink} root commands for players, plus {@code links} and
 * {@code sync [player]} admin subcommands under {@code /mejtaadmin mejtadiscord}.
 */
public final class LinkCommands {
	private final Supplier<LinkManager> linkManagerSupplier;
	private final Supplier<RoleSyncService> roleSyncSupplier;

	public LinkCommands(Supplier<LinkManager> linkManagerSupplier, Supplier<RoleSyncService> roleSyncSupplier) {
		this.linkManagerSupplier = linkManagerSupplier;
		this.roleSyncSupplier = roleSyncSupplier;
	}

	/** Registers top-level {@code /link} and {@code /unlink} commands via MejtaCore. */
	public void registerRootCommands() {
		MejtaCoreAPI.registerRootCommand(MejtaDiscord.ID, "link", (root, ctx) ->
				root.requires(MejtaCoreAPI.requires(DiscordPermissions.LINK))
						.executes(this::link));
		MejtaCoreAPI.registerRootCommand(MejtaDiscord.ID, "unlink", (root, ctx) ->
				root.requires(MejtaCoreAPI.requires(DiscordPermissions.LINK))
						.executes(this::unlink));
	}

	/** Adds {@code links} and {@code sync [player]} to {@code /mejtaadmin mejtadiscord}. */
	public void registerAdminSubcommands(LiteralArgumentBuilder<CommandSourceStack> root) {
		root.then(Commands.literal("links")
						.requires(MejtaCoreAPI.requires(DiscordPermissions.ADMIN))
						.executes(this::listLinks))
				.then(Commands.literal("sync")
						.requires(MejtaCoreAPI.requires(DiscordPermissions.ADMIN))
						.executes(this::syncAll)
						.then(Commands.argument("player", StringArgumentType.word())
								.suggests((ctx, builder) -> {
									LinkManager lm = linkManagerSupplier.get();
									if (lm == null) {
										return builder.buildFuture();
									}
									return SharedSuggestionProvider.suggest(
											lm.store().all().stream().map(LinkStore.LinkRecord::mcName).filter(n -> !n.isBlank()),
											builder);
								})
								.executes(this::syncPlayer)));
	}

	private int link(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer player = ctx.getSource().getPlayer();
		if (player == null) {
			ctx.getSource().sendFailure(Component.literal("Only players can run /link."));
			return 0;
		}
		LinkManager lm = linkManagerSupplier.get();
		if (lm == null) {
			ctx.getSource().sendFailure(Component.literal("Discord linking is not available right now."));
			return 0;
		}
		Optional<LinkStore.LinkRecord> existing = lm.getLink(player.getUUID());
		if (existing.isPresent()) {
			LinkStore.LinkRecord rec = existing.get();
			String who = rec.discordName().isEmpty() ? rec.discordId() : rec.discordName();
			ctx.getSource().sendSystemMessage(Component.literal("[Discord] ").withStyle(ChatFormatting.BLUE)
					.append(Component.literal("Your account is already linked to ").withStyle(ChatFormatting.GRAY))
					.append(Component.literal(who).withStyle(ChatFormatting.WHITE))
					.append(Component.literal(". Run /unlink first to disconnect.").withStyle(ChatFormatting.GRAY)));
			return 0;
		}
		String code = lm.generateCode(player.getUUID(), player.getGameProfile().name());
		Component codeComp = Component.literal(code).withStyle(style -> style
				.withColor(ChatFormatting.AQUA)
				.withBold(true)
				.withClickEvent(new ClickEvent.CopyToClipboard("!link " + code))
				.withHoverEvent(new HoverEvent.ShowText(Component.literal("Click to copy: !link " + code))));
		ctx.getSource().sendSystemMessage(Component.literal("[Discord] ").withStyle(ChatFormatting.BLUE)
				.append(Component.literal("Your link code is ").withStyle(ChatFormatting.GRAY))
				.append(codeComp)
				.append(Component.literal(" (valid for 10 minutes).").withStyle(ChatFormatting.GRAY)));
		ctx.getSource().sendSystemMessage(Component.literal("  Send ").withStyle(ChatFormatting.DARK_GRAY)
				.append(Component.literal("!link " + code).withStyle(ChatFormatting.WHITE))
				.append(Component.literal(" in the Discord chat channel or use ").withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal("/link " + code).withStyle(ChatFormatting.WHITE))
				.append(Component.literal(" in Discord.").withStyle(ChatFormatting.DARK_GRAY)));
		return 1;
	}

	private int unlink(CommandContext<CommandSourceStack> ctx) {
		ServerPlayer player = ctx.getSource().getPlayer();
		if (player == null) {
			ctx.getSource().sendFailure(Component.literal("Only players can run /unlink."));
			return 0;
		}
		LinkManager lm = linkManagerSupplier.get();
		if (lm == null) {
			ctx.getSource().sendFailure(Component.literal("Discord linking is not available right now."));
			return 0;
		}
		Optional<LinkStore.LinkRecord> removed = lm.unlink(player.getUUID());
		if (removed.isEmpty()) {
			ctx.getSource().sendFailure(Component.literal("Your Minecraft account is not linked to Discord."));
			return 0;
		}
		LinkStore.LinkRecord rec = removed.get();
		RoleSyncService sync = roleSyncSupplier.get();
		boolean rankReset = sync != null && sync.revokeOnUnlink(ctx.getSource().getServer(), rec);
		MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaDiscord.ID, "discord.unlink")
				.actor(MejtaCoreAPI.actor(player))
				.target(rec.discordId())
				.outcome(AuditOutcome.SUCCESS)
				.build());
		ctx.getSource().sendSystemMessage(Component.literal("[Discord] ").withStyle(ChatFormatting.BLUE)
				.append(Component.literal("Unlinked your account from Discord"
						+ (rankReset ? " and reset your Discord-synced rank." : ".")).withStyle(ChatFormatting.GRAY)));
		return 1;
	}

	private int listLinks(CommandContext<CommandSourceStack> ctx) {
		LinkManager lm = linkManagerSupplier.get();
		if (lm == null) {
			ctx.getSource().sendFailure(Component.literal("Link store is not initialized."));
			return 0;
		}
		Collection<LinkStore.LinkRecord> all = lm.store().all();
		ctx.getSource().sendSystemMessage(Component.literal("Linked Discord accounts: " + all.size()).withStyle(ChatFormatting.GOLD));
		int shown = 0;
		for (LinkStore.LinkRecord rec : all) {
			if (shown >= 50) {
				ctx.getSource().sendSystemMessage(Component.literal(" ... and " + (all.size() - shown) + " more")
						.withStyle(ChatFormatting.DARK_GRAY));
				break;
			}
			String mc = rec.mcName().isEmpty() ? rec.mcUuid().toString() : rec.mcName();
			String dc = rec.discordName().isEmpty() ? rec.discordId() : rec.discordName() + " (" + rec.discordId() + ")";
			String rankPart = rec.syncedRankId().isEmpty() ? "" : " [rank: " + rec.syncedRankId() + "]";
			ctx.getSource().sendSystemMessage(Component.literal(" " + mc + " <-> " + dc + rankPart).withStyle(ChatFormatting.GRAY));
			shown++;
		}
		return all.size();
	}

	private int syncAll(CommandContext<CommandSourceStack> ctx) {
		RoleSyncService sync = roleSyncSupplier.get();
		if (sync == null) {
			ctx.getSource().sendFailure(Component.literal("Role sync service is not running."));
			return 0;
		}
		int count = sync.syncAllLinkedAsync();
		MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaDiscord.ID, "discord.sync")
				.actor(MejtaCoreAPI.actor(ctx.getSource()))
				.target("all:" + count)
				.outcome(count > 0 ? AuditOutcome.SUCCESS : AuditOutcome.FAILED)
				.build());
		if (count == 0) {
			ctx.getSource().sendFailure(Component.literal("No linked accounts queued for sync (ensure sync.enabled and sync.guild_id are configured, and at least one player is linked)."));
			return 0;
		}
		ctx.getSource().sendSuccess(() -> Component.literal("Queued Discord role sync for " + count + " linked account(s)."), true);
		return count;
	}

	private int syncPlayer(CommandContext<CommandSourceStack> ctx) {
		String targetName = StringArgumentType.getString(ctx, "player");
		LinkManager lm = linkManagerSupplier.get();
		RoleSyncService sync = roleSyncSupplier.get();
		if (lm == null || sync == null) {
			ctx.getSource().sendFailure(Component.literal("Role sync service is not running."));
			return 0;
		}
		Optional<LinkStore.LinkRecord> record = Optional.empty();
		MinecraftServer server = ctx.getSource().getServer();
		ServerPlayer online = server.getPlayerList().getPlayerByName(targetName);
		if (online != null) {
			record = lm.getLink(online.getUUID());
		}
		if (record.isEmpty()) {
			record = lm.store().byMcName(targetName);
		}
		if (record.isEmpty()) {
			ctx.getSource().sendFailure(Component.literal("Player '" + targetName + "' is not linked to Discord."));
			return 0;
		}
		sync.syncPlayerAsync(record.get());
		MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaDiscord.ID, "discord.sync")
				.actor(MejtaCoreAPI.actor(ctx.getSource()))
				.target(record.get().mcName())
				.outcome(AuditOutcome.SUCCESS)
				.build());
		String name = record.get().mcName().isEmpty() ? targetName : record.get().mcName();
		ctx.getSource().sendSuccess(() -> Component.literal("Queued Discord role sync for " + name + "."), true);
		return 1;
	}
}
