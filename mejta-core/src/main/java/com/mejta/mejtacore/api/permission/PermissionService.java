package com.mejta.mejtacore.api.permission;

import java.util.OptionalInt;
import java.util.UUID;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

/**
 * Permission Sync API: evaluates boolean and numeric permission nodes against operator levels,
 * {@code mejtacore.rankperms.json}, and the player's configurable rank inheritance chain in {@code mejtacore.json}.
 *
 * <p>Example for numeric perks:
 * <pre>{@code
 * int rows = MejtaCore.permissions().getInt(player, "mejtaqol.enderchest.rows", 3);
 * int homes = MejtaCoreAPI.permissions().getInt(player, "mejtaqol.homes.max", 3);
 * }</pre>
 *
 * <p>Addons never need to hardcode rank names: a rank with {@code mejtaqol.enderchest.rows.6} automatically overrides
 * an inherited {@code mejtaqol.enderchest.rows.3}.
 *
 * @since API version 9
 */
public interface PermissionService {
	/** Whether {@code player} has the given permission node string (by op level, rankperms, or rank permissions). */
	boolean has(ServerPlayer player, String node);

	/** Whether {@code player} has the given {@link MejtaPermission}. */
	boolean has(ServerPlayer player, MejtaPermission permission);

	/** Whether the player UUID (online or offline) has {@code node} via their rank or rankperms. */
	boolean has(UUID player, String node);

	/** Whether a command source has {@code node} (console/command blocks checked via operator level if registered). */
	boolean has(CommandSourceStack source, String node);

	/**
	 * Resolves a numeric permission node of the form {@code <prefix>.<n>} for {@code player}, walking the player's
	 * rank inheritance chain from most specific rank to root so child ranks cleanly override parent ranks. If the same
	 * rank defines multiple matching numbers, the highest value wins. Returns {@code defaultValue} if none matches.
	 */
	int getInt(ServerPlayer player, String prefix, int defaultValue);

	/** Like {@link #getInt(ServerPlayer, String, int)} for a player UUID (online or offline). */
	int getInt(UUID player, String prefix, int defaultValue);

	/**
	 * Like {@link #getInt(ServerPlayer, String, int)}, but when multiple matching values exist on the same rank,
	 * returns the lowest value (useful for cooldowns or warmups where lower is better).
	 */
	int getMinInt(ServerPlayer player, String prefix, int defaultValue);

	/** Like {@link #getMinInt(ServerPlayer, String, int)} for a player UUID (online or offline). */
	int getMinInt(UUID player, String prefix, int defaultValue);

	/** Returns the matched integer for {@code <prefix>.<n>} if present on the player's rank chain. */
	OptionalInt findInt(UUID player, String prefix);

	/**
	 * Resolves a string-suffixed permission node {@code <prefix>.<value>} from the player's rank chain (child rank
	 * overrides parent rank), or {@code defaultValue} if none matches.
	 */
	String getString(ServerPlayer player, String prefix, String defaultValue);

	/** Like {@link #getString(ServerPlayer, String, String)} for a player UUID (online or offline). */
	String getString(UUID player, String prefix, String defaultValue);
}
