package com.mejta.mejtaqol.cosmetic;

import java.util.Optional;

import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;

/**
 * {@code /rename <name|clear>}: renames the held item in the player's main hand without anvil XP,
 * respecting chat formatting permissions (color, hex, gradient).
 */
public final class RenameCommand {
	public static final int MAX_PLAIN_LENGTH = 48;
	private static final int MAX_RAW_LENGTH = 256;

	private RenameCommand() {
	}

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "rename", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.RENAME_ENABLED, QolPermissions.RENAME))
				.then(Commands.literal("clear")
						.executes(c -> clear(c.getSource().getPlayerOrException())))
				.then(Commands.argument("name", StringArgumentType.greedyString())
						.executes(c -> rename(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "name")))));
	}

	public static int clear(ServerPlayer player) {
		ItemStack held = player.getMainHandItem();
		if (held.isEmpty()) {
			player.sendSystemMessage(Msg.error("Hold an item in your main hand to clear its name."));
			return 0;
		}
		held.remove(DataComponents.CUSTOM_NAME);
		player.getInventory().setChanged();
		player.sendSystemMessage(Msg.success("Cleared custom name from held item."));
		return 1;
	}

	public static int rename(ServerPlayer player, String rawName) {
		ItemStack held = player.getMainHandItem();
		if (held.isEmpty()) {
			player.sendSystemMessage(Msg.error("Hold an item in your main hand to rename it."));
			return 0;
		}
		String trimmed = rawName == null ? "" : rawName.trim();
		if (trimmed.equalsIgnoreCase("clear")) {
			return clear(player);
		}
		Optional<String> error = validate(trimmed);
		if (error.isPresent()) {
			player.sendSystemMessage(Msg.error(error.get()));
			return 0;
		}
		MutableComponent formatted = MejtaCoreAPI.chat().formatForPlayer(player, trimmed)
				.withStyle(style -> style.withItalic(false));
		held.set(DataComponents.CUSTOM_NAME, formatted);
		player.getInventory().setChanged();
		player.sendSystemMessage(Msg.success("Renamed item to ").append(formatted).append(Msg.success(".")));
		return 1;
	}

	/** Pure validation for unit tests: checks length, control chars, and stripped visible length <= 48. */
	public static Optional<String> validate(String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.of("Item name cannot be empty.");
		}
		String trimmed = raw.trim();
		if (trimmed.length() > MAX_RAW_LENGTH) {
			return Optional.of("Item name formatting is too long.");
		}
		for (int i = 0; i < trimmed.length(); i++) {
			char c = trimmed.charAt(i);
			if (c == '\n' || c == '\r' || c == '\t' || c == '\u00A7' || Character.isISOControl(c)) {
				return Optional.of("Item name contains forbidden characters.");
			}
		}
		String plain = NickCommand.stripFormatting(trimmed).trim();
		if (plain.isEmpty()) {
			return Optional.of("Item name must contain visible characters.");
		}
		if (plain.length() > MAX_PLAIN_LENGTH) {
			return Optional.of("Item name can be at most " + MAX_PLAIN_LENGTH + " characters long.");
		}
		return Optional.empty();
	}
}
