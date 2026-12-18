package com.mejta.mejtacore.api.bossbar;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.BossEvent;

/**
 * Shared server-wide Boss-Bar Event service. Obtain with {@code MejtaCoreAPI.bossBars()}.
 *
 * <p>Used by MejtaCrates (key-all countdowns), MejtaQuests (community goal progress), server restart notices, and
 * other addons so server-wide events show a clean boss bar instead of spamming chat.
 *
 * @since API version 11
 */
public interface BossBarService {
	/**
	 * Creates or updates a server-wide boss bar visible to all online players (and automatically shown to players who
	 * join while it is active).
	 *
	 * @param id       unique bar identifier (e.g. {@code "mejtacrates:keyall"})
	 * @param title    formatted bar title
	 * @param progress clamped to {@code [0.0f, 1.0f]}
	 * @param color    bar color
	 * @param overlay  bar segmentation style
	 */
	void show(MinecraftServer server, String id, Component title, float progress,
			BossEvent.BossBarColor color, BossEvent.BossBarOverlay overlay);

	/** Convenience overload using {@link BossEvent.BossBarOverlay#PROGRESS}. */
	default void show(MinecraftServer server, String id, Component title, float progress, BossEvent.BossBarColor color) {
		show(server, id, title, progress, color, BossEvent.BossBarOverlay.PROGRESS);
	}

	/** Whether a server-wide boss bar with {@code id} is currently active. */
	boolean isActive(String id);

	/** Removes the boss bar with {@code id} from all players. */
	void remove(String id);

	/** Removes all active MejtaCore-managed boss bars. */
	void removeAll();
}
