package com.mejta.mejtaqol.cosmetic;

import java.util.Optional;

import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.data.Prefs;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;
import com.mejta.mejtaqol.util.Players;

/**
 * {@code /deathmsg set <message> | clear | view}: lets permitted players set a custom death message
 * persisted in {@link Prefs}, supporting {@code {player}} and player chat formatting permissions.
 */
public final class DeathMsgCommand {
	public static final int MAX_PLAIN_LENGTH = 100;
	private static final int MAX_RAW_LENGTH = 300;

	private DeathMsgCommand() {
	}

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "deathmsg", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.DEATHMSG_ENABLED, QolPermissions.DEATHMSG))
				.executes(c -> view(c.getSource().getPlayerOrException()))
				.then(Commands.literal("view")
						.executes(c -> view(c.getSource().getPlayerOrException())))
				.then(Commands.literal("clear")
						.executes(c -> clear(c.getSource().getPlayerOrException())))
				.then(Commands.literal("set")
						.then(Commands.argument("message", StringArgumentType.greedyString())
								.executes(c -> set(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "message"))))));
	}

	public static int view(ServerPlayer player) {
		Optional<String> current = MejtaQoL.prefs().deathMessage(player.getUUID());
		if (current.isEmpty()) {
			player.sendSystemMessage(Msg.info("You have no custom death message set. Use /deathmsg set <message>."));
			return 1;
		}
		Component preview = render(player, current.get());
		player.sendSystemMessage(Msg.info("Your custom death message: ").append(preview));
		return 1;
	}

	public static int clear(ServerPlayer player) {
		MejtaQoL.prefs().setDeathMessage(player.getUUID(), null);
		player.sendSystemMessage(Msg.success("Your custom death message has been cleared."));
		return 1;
	}

	public static int set(ServerPlayer player, String rawMessage) {
		String trimmed = rawMessage == null ? "" : rawMessage.trim();
		Optional<String> error = validate(trimmed);
		if (error.isPresent()) {
			player.sendSystemMessage(Msg.error(error.get()));
			return 0;
		}
		MejtaQoL.prefs().setDeathMessage(player.getUUID(), trimmed);
		Component preview = render(player, trimmed);
		player.sendSystemMessage(Msg.success("Death message set: ").append(preview));
		return 1;
	}

	/**
	 * Returns the player's custom death message if enabled, permitted, and configured; otherwise {@code null}
	 * so vanilla's death message is kept.
	 */
	public static Component formatDeathMessage(ServerPlayer player) {
		if (player == null || MejtaQoL.config() == null || MejtaQoL.prefs() == null) {
			return null;
		}
		if (!MejtaQoL.config().get(QolSettings.DEATHMSG_ENABLED)) {
			return null;
		}
		if (!MejtaCoreAPI.hasPermission(player, QolPermissions.DEATHMSG)) {
			return null;
		}
		Optional<String> template = MejtaQoL.prefs().deathMessage(player.getUUID());
		if (template.isEmpty()) {
			return null;
		}
		return render(player, template.get());
	}

	private static MutableComponent render(ServerPlayer player, String template) {
		String name = Players.name(player).replace("\u00A7", "");
		String substituted = template.contains("{player}")
				? template.replace("{player}", name)
				: name + " " + template;
		return MejtaCoreAPI.chat().formatForPlayer(player, substituted);
	}

	/** Pure validation for unit tests: rejects empty, control chars, or stripped length > 100. */
	public static Optional<String> validate(String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.of("Death message cannot be empty.");
		}
		String trimmed = raw.trim();
		if (trimmed.length() > MAX_RAW_LENGTH) {
			return Optional.of("Death message formatting is too long.");
		}
		for (int i = 0; i < trimmed.length(); i++) {
			char c = trimmed.charAt(i);
			if (c == '\n' || c == '\r' || c == '\t' || c == '\u00A7' || Character.isISOControl(c)) {
				return Optional.of("Death message contains forbidden characters.");
			}
		}
		String plain = NickCommand.stripFormatting(trimmed).trim();
		if (plain.isEmpty()) {
			return Optional.of("Death message must contain visible characters.");
		}
		if (plain.length() > MAX_PLAIN_LENGTH) {
			return Optional.of("Death message can be at most " + MAX_PLAIN_LENGTH + " characters long.");
		}
		return Optional.empty();
	}
}
