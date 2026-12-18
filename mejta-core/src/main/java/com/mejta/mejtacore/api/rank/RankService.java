package com.mejta.mejtacore.api.rank;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import com.mejta.mejtacore.api.audit.AuditActor;

/**
 * Per-player custom named ranks, shared by every addon. Obtain with {@code MejtaCoreAPI.ranks()}.
 *
 * <p>Ranks are defined in the {@code ranks} list in {@code config/mejta/mejtacore.json} (by default:
 * {@code free}, {@code basic}, {@code plus}, {@code nitro} with inheritance {@code nitro -> plus -> basic -> free}).
 *
 * <p><b>Numeric perks.</b> Instead of hardcoding rank names in addons, prefer
 * {@code MejtaCoreAPI.permissions().getInt(player, "myaddon.perk", defaultValue)} so any custom rank hierarchy
 * works automatically.
 *
 * <p>Reads are thread-safe. Ranks are cached after their first read.
 *
 * @since API version 8 (redesigned for custom named ranks in API version 9)
 */
public interface RankService {
	/** The player's current rank; {@link #defaultRank()} if none is stored. The player may be offline. */
	Rank rank(UUID player);

	/** Convenience for {@code rank(player).id()}. */
	default String rankId(UUID player) {
		return rank(player).id();
	}

	/** The configured default rank (by default {@code free}). */
	Rank defaultRank();

	/** Finds a configured rank by ID (case-insensitive). */
	Optional<Rank> findRank(String id);

	/** All configured ranks ordered by weight ascending (lowest to highest). */
	List<Rank> ranks();

	/**
	 * Ordered inheritance chain starting at {@code rank} and walking through {@link Rank#parent()} up to the root,
	 * with cycle protection.
	 *
	 * @since API version 9
	 */
	List<Rank> inheritanceChain(Rank rank);

	/** Whether {@code rank} equals {@code ancestorId} or inherits from it. @since API version 9 */
	boolean inherits(Rank rank, String ancestorId);

	/**
	 * Whether the player's rank is {@code rankId}, inherits from {@code rankId}, or has a weight greater than or
	 * equal to {@code rankId}'s configured weight.
	 *
	 * @since API version 9
	 */
	boolean atLeast(UUID player, String rankId);

	/**
	 * All effective permission nodes granted to {@code rank} (including inherited ranks, respecting {@code -node}
	 * negations in higher ranks).
	 *
	 * @since API version 9
	 */
	Set<String> effectivePermissions(Rank rank);

	/** The rank's styled prefix component (supporting {@code &} codes, hex colors, and gradients). */
	Component prefix(Rank rank);

	/** Hours of playtime after which a player on the default rank earns the playtime rank; {@code 0} if off. */
	int playtimeHours();

	/** Rank ID earned via playtime (by default {@code basic}). @since API version 9 */
	String playtimeRankId();

	/**
	 * Assigns a rank to a player (works offline), audits the change, refreshes commands/tablist/view-distance, and
	 * notifies {@link RankListener}s.
	 *
	 * @return {@code true} if {@code rankId} exists and was applied; {@code false} if {@code rankId} is unknown
	 * @since API version 9
	 */
	boolean setRank(MinecraftServer server, AuditActor actor, UUID player, String playerName, String rankId, String source);

	/**
	 * Clears a player's stored rank (returning them to {@link #defaultRank()} so playtime promotion can apply again).
	 *
	 * @since API version 9
	 */
	void clearRank(MinecraftServer server, AuditActor actor, UUID player, String playerName);

	/** Receives every rank change from now on. */
	void addRankListener(RankListener listener);
}
