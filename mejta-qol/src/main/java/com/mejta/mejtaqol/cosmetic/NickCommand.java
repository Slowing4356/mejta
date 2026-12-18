package com.mejta.mejtaqol.cosmetic;

import java.util.Optional;
import java.util.regex.Pattern;

import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.commands.Commands;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.chat.TextFormatter;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;

/**
 * {@code /nick <name|off>}: sets or clears a player's custom nickname through MejtaCore's {@code ChatService},
 * enforcing plain-text length, character rules, and chat formatting permissions.
 */
public final class NickCommand {
	private static final int MAX_RAW_LENGTH = 256;
	private static final Pattern GRADIENT_PATTERN = Pattern.compile(
			"<gradient:(?:#[0-9a-fA-F]{6})(?::#[0-9a-fA-F]{6})+>(.*?)</gradient>",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
	private static final Pattern STRICT_HEX_PATTERN = Pattern.compile("&#[0-9a-fA-F]{6}|<#[0-9a-fA-F]{6}>");
	private static final Pattern LEGACY_COLOR_PATTERN = Pattern.compile("&[0-9a-fk-orA-FK-OR]");
	private static final Pattern ALLOWED_PLAIN_CHARS = Pattern.compile("[\\p{L}\\p{N}_\\-.'!~ ]+");

	private NickCommand() {
	}

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "nick", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.NICK_ENABLED, QolPermissions.NICK))
				.then(Commands.literal("off")
						.executes(c -> clear(c.getSource().getPlayerOrException())))
				.then(Commands.argument("name", StringArgumentType.greedyString())
						.executes(c -> set(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "name")))));
	}

	public static int clear(ServerPlayer player) {
		MejtaCoreAPI.chat().setNickname(player.level().getServer(), player.getUUID(), null);
		player.sendSystemMessage(Msg.success("Your nickname has been cleared."));
		return 1;
	}

	public static int set(ServerPlayer player, String rawInput) {
		String trimmed = rawInput == null ? "" : rawInput.trim();
		if (trimmed.equalsIgnoreCase("off") || trimmed.equalsIgnoreCase("clear") || trimmed.equalsIgnoreCase("reset")) {
			return clear(player);
		}
		int maxLength = MejtaQoL.config().get(QolSettings.NICK_MAX_LENGTH);
		boolean allowColor = MejtaCoreAPI.permissions().has(player, "mejtacore.chat.color");
		boolean allowHex = MejtaCoreAPI.permissions().has(player, "mejtacore.chat.hex");
		boolean allowGradient = MejtaCoreAPI.permissions().has(player, "mejtacore.chat.gradient");

		Optional<String> error = validate(trimmed, maxLength, allowColor, allowHex, allowGradient);
		if (error.isPresent()) {
			player.sendSystemMessage(Msg.error(error.get()));
			return 0;
		}

		MejtaCoreAPI.chat().setNickname(player.level().getServer(), player.getUUID(), trimmed);
		MutableComponent preview = MejtaCoreAPI.chat().formatForPlayer(player, trimmed);
		player.sendSystemMessage(Msg.success("Your nickname is now ").append(preview).append(Msg.success(".")));
		return 1;
	}

	/**
	 * Validates a raw nickname string. Returns an error message if invalid, or empty if valid.
	 * Pure method for unit testing.
	 */
	public static Optional<String> validate(
			String raw,
			int maxLength,
			boolean allowColor,
			boolean allowHex,
			boolean allowGradient) {
		if (raw == null || raw.isBlank()) {
			return Optional.of("Nickname cannot be empty.");
		}
		String trimmed = raw.trim();
		if (trimmed.length() > MAX_RAW_LENGTH) {
			return Optional.of("Nickname formatting is too long.");
		}
		for (int i = 0; i < trimmed.length(); i++) {
			char c = trimmed.charAt(i);
			if (c == '\n' || c == '\r' || c == '\t' || c == '\u00A7' || Character.isISOControl(c)) {
				return Optional.of("Nickname contains forbidden characters.");
			}
		}
		if (!allowGradient && GRADIENT_PATTERN.matcher(trimmed).find()) {
			return Optional.of("You don't have permission to use gradients in your nickname.");
		}
		if (!allowHex && STRICT_HEX_PATTERN.matcher(trimmed).find()) {
			return Optional.of("You don't have permission to use hex colors in your nickname.");
		}
		if (!allowColor && LEGACY_COLOR_PATTERN.matcher(trimmed).find()) {
			return Optional.of("You don't have permission to use color codes in your nickname.");
		}
		String plain = stripFormatting(trimmed).trim();
		if (plain.isEmpty()) {
			return Optional.of("Nickname must contain visible characters.");
		}
		if (plain.length() > maxLength) {
			return Optional.of("Nickname can be at most " + maxLength + " characters long.");
		}
		if (!ALLOWED_PLAIN_CHARS.matcher(plain).matches()) {
			return Optional.of("Nickname may only use letters, digits, spaces, and _ - . ' ! ~.");
		}
		return Optional.empty();
	}

	/**
	 * Strips legacy {@code &} codes, hex colors, and {@code <gradient:...>} tags without requiring Minecraft
	 * component bootstrapping (matches {@link TextFormatter#strip(String)}).
	 */
	public static String stripFormatting(String text) {
		if (text == null || text.isEmpty()) {
			return "";
		}
		String s = GRADIENT_PATTERN.matcher(text).replaceAll("$1");
		s = STRICT_HEX_PATTERN.matcher(s).replaceAll("");
		s = LEGACY_COLOR_PATTERN.matcher(s).replaceAll("");
		s = s.replace("&&", "&");
		return s;
	}
}
