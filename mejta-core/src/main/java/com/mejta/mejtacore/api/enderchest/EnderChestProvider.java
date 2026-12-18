package com.mejta.mejtacore.api.enderchest;

import java.util.List;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * Provider interface implemented by an addon that expands player Ender Chests beyond vanilla's 27 slots
 * (such as MejtaQoL), allowing other addons (such as MejtaUtils {@code /ecsee}) to inspect, edit, and validly save
 * expanded 3–6 row Ender Chests without depending on each other directly.
 *
 * @since API version 10
 */
public interface EnderChestProvider {
	/** Effective row count (3..6) for {@code player}, accounting for permitted rows and any occupied extra rows. */
	int rows(MinecraftServer server, UUID player);

	/**
	 * Live combined container (rows * 9 slots) for an online {@code target}: slots 0–26 backed directly by
	 * {@code target.getEnderChestInventory()} and slots 27+ backed by the provider's live extra storage (auto-saving
	 * on {@link Container#setChanged()}).
	 */
	Container liveContainer(ServerPlayer target);

	/** Loads extra slots (slots 27..53, size 27) for an offline player from persistent storage. */
	List<ItemStack> loadOfflineExtra(MinecraftServer server, UUID player);

	/** Atomically saves extra slots (slots 27..53) for an offline player to persistent storage. */
	void saveOfflineExtra(MinecraftServer server, UUID player, List<ItemStack> extraSlots);

	/** Flushes any cached extra slots for {@code player} to disk immediately. */
	void flush(MinecraftServer server, UUID player);
}
