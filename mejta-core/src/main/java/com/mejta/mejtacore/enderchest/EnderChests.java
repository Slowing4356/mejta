package com.mejta.mejtacore.enderchest;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import com.mejta.mejtacore.api.enderchest.EnderChestProvider;
import com.mejta.mejtacore.api.enderchest.EnderChestService;

/** {@link EnderChestService} singleton delegating to the registered {@link EnderChestProvider}. */
public final class EnderChests implements EnderChestService {
	private static final EnderChests INSTANCE = new EnderChests();
	private volatile EnderChestProvider provider;

	private EnderChests() {
	}

	public static EnderChests get() {
		return INSTANCE;
	}

	@Override
	public boolean isAvailable() {
		return provider != null;
	}

	@Override
	public void registerProvider(EnderChestProvider provider) {
		this.provider = Objects.requireNonNull(provider, "provider");
	}

	@Override
	public int rows(MinecraftServer server, UUID player) {
		EnderChestProvider p = provider;
		return p == null ? 3 : Math.clamp(p.rows(server, player), 3, 6);
	}

	@Override
	public Optional<Container> liveContainer(ServerPlayer target) {
		EnderChestProvider p = provider;
		if (p == null || target == null) {
			return Optional.empty();
		}
		return Optional.ofNullable(p.liveContainer(target));
	}

	@Override
	public List<ItemStack> loadOfflineExtra(MinecraftServer server, UUID player) {
		EnderChestProvider p = provider;
		return p == null ? List.of() : p.loadOfflineExtra(server, player);
	}

	@Override
	public void saveOfflineExtra(MinecraftServer server, UUID player, List<ItemStack> extraSlots) {
		EnderChestProvider p = provider;
		if (p != null) {
			p.saveOfflineExtra(server, player, extraSlots);
		}
	}

	@Override
	public void flush(MinecraftServer server, UUID player) {
		EnderChestProvider p = provider;
		if (p != null) {
			p.flush(server, player);
		}
	}
}
