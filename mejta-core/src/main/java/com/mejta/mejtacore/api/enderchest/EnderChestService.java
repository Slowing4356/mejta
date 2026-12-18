package com.mejta.mejtacore.api.enderchest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * Shared expanded Ender Chest service. Obtain with {@code MejtaCoreAPI.enderChests()}.
 *
 * <p>When an addon such as MejtaQoL registers an {@link EnderChestProvider}, admin tools like MejtaUtils
 * {@code /ecsee} automatically open, edit, and save the full 3–6 row Ender Chest for both online and offline players.
 *
 * @since API version 10
 */
public interface EnderChestService {
	/** Whether an expanded Ender Chest provider is currently registered. */
	boolean isAvailable();

	/** Registers the expanded Ender Chest provider (called during addon initialization). */
	void registerProvider(EnderChestProvider provider);

	/** Effective row count (3..6) for {@code player}; returns {@code 3} if no provider is registered. */
	int rows(MinecraftServer server, UUID player);

	/** Live combined container for an online player, or empty if no provider is registered. */
	Optional<Container> liveContainer(ServerPlayer target);

	/** Extra slots (27..53) for an offline player, or empty list if no provider is registered. */
	List<ItemStack> loadOfflineExtra(MinecraftServer server, UUID player);

	/** Persists extra slots (27..53) for an offline player if a provider is registered. */
	void saveOfflineExtra(MinecraftServer server, UUID player, List<ItemStack> extraSlots);

	/** Flushes any pending extra-slot writes for {@code player}. */
	void flush(MinecraftServer server, UUID player);
}
