package com.mejta.mejtacosmetics;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacosmetics.menu.CosmeticsMenus;

/**
 * Root commands {@code /cosmetics} and {@code /tags}, plus {@code /mejtaadmin mejtacosmetics status}.
 */
public final class CosmeticsCommands {
	private CosmeticsCommands() {
	}

	public static void register(CosmeticsService service) {
		MejtaCoreAPI.registerRootCommand(MejtaCosmetics.ID, "cosmetics", (root, ctx) -> buildCosmetics(root, service));
		MejtaCoreAPI.registerRootCommand(MejtaCosmetics.ID, "tags", (root, ctx) -> buildTags(root, service));
		MejtaCoreAPI.registerServerCommands(MejtaCosmetics.ID, (root, ctx) -> root
				.then(Commands.literal("status")
						.requires(MejtaCoreAPI.requires(CosmeticsPermissions.ADMIN))
						.executes(c -> {
							c.getSource().sendSystemMessage(Component.literal("MejtaCosmetics: "
									+ (service.isEnabled() ? "enabled" : "disabled") + ", "
									+ service.tags().size() + " chat tag(s) configured, "
									+ service.store().storedPlayerFiles() + " player file(s).")
									.withStyle(ChatFormatting.GOLD));
							return 1;
						}))
				.then(Commands.literal("reload")
						.requires(MejtaCoreAPI.requires(CosmeticsPermissions.ADMIN))
						.executes(c -> reload(c.getSource(), service))));
	}

	private static void buildCosmetics(LiteralArgumentBuilder<CommandSourceStack> root, CosmeticsService service) {
		root.requires(MejtaCoreAPI.requires(CosmeticsPermissions.USE))
				.executes(c -> {
					ServerPlayer player = c.getSource().getPlayerOrException();
					CosmeticsMenus.open(player);
					return 1;
				})
				.then(Commands.literal("reload")
						.requires(MejtaCoreAPI.requires(CosmeticsPermissions.ADMIN))
						.executes(c -> reload(c.getSource(), service)));
	}

	private static void buildTags(LiteralArgumentBuilder<CommandSourceStack> root, CosmeticsService service) {
		root.requires(MejtaCoreAPI.requires(CosmeticsPermissions.USE))
				.executes(c -> {
					ServerPlayer player = c.getSource().getPlayerOrException();
					CosmeticsMenus.openTags(player);
					return 1;
				})
				.then(Commands.literal("clear")
						.executes(c -> {
							ServerPlayer player = c.getSource().getPlayerOrException();
							service.clearTag(player);
							player.sendSystemMessage(Component.literal("Cleared your active chat tag.").withStyle(ChatFormatting.GRAY));
							return 1;
						}));
	}

	private static int reload(CommandSourceStack source, CosmeticsService service) {
		MejtaCosmetics.config().reload();
		int count = service.reloadTags();
		source.sendSuccess(() -> Component.literal("Reloaded MejtaCosmetics: " + count + " chat tag(s) loaded.")
				.withStyle(ChatFormatting.GREEN), true);
		return count;
	}
}
