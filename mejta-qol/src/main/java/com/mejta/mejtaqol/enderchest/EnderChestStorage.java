package com.mejta.mejtaqol.enderchest;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

import com.mejta.mejtaqol.MejtaQoL;

/**
 * Persists extra Ender Chest rows (slots 27..53, stored locally as indices 0..26) as compressed NBT files
 * under {@code <gameDir>/mejta-data/mejtaqol/enderchests/<uuid>.nbt} using atomic temp-file writes.
 */
public final class EnderChestStorage {
	private static final int DATA_VERSION = 1;

	private final Path directory;
	private final Map<UUID, NonNullList<ItemStack>> cache = new ConcurrentHashMap<>();

	public EnderChestStorage(Path directory) {
		this.directory = directory;
	}

	/** Loads (or returns the cached) 27 extra slots for {@code uuid}. */
	public NonNullList<ItemStack> load(HolderLookup.Provider registries, UUID uuid) {
		return cache.computeIfAbsent(uuid, id -> readFromDisk(registries, id));
	}

	/** Returns the cached 27 extra slots if loaded, otherwise reads a fresh copy from disk without caching. */
	public NonNullList<ItemStack> peekOrRead(HolderLookup.Provider registries, UUID uuid) {
		NonNullList<ItemStack> cached = cache.get(uuid);
		if (cached != null) {
			return cached;
		}
		return readFromDisk(registries, uuid);
	}

	/**
	 * Writes up to 27 extra slots for {@code uuid} atomically to disk. If {@code uuid} is currently cached
	 * (player online), updates the cached list in place so any open live container stays in sync.
	 */
	public synchronized void saveExternal(HolderLookup.Provider registries, UUID uuid, List<ItemStack> extraSlots) {
		NonNullList<ItemStack> cached = cache.get(uuid);
		NonNullList<ItemStack> target = cached != null
				? cached
				: NonNullList.withSize(ExpandedEnderChest.EXTRA_SLOTS, ItemStack.EMPTY);
		for (int i = 0; i < ExpandedEnderChest.EXTRA_SLOTS; i++) {
			ItemStack stack = (extraSlots != null && i < extraSlots.size() && extraSlots.get(i) != null)
					? extraSlots.get(i).copy()
					: ItemStack.EMPTY;
			target.set(i, stack);
		}
		if (registries != null) {
			writeToDisk(registries, uuid, target);
		}
	}

	/** Saves {@code uuid}'s extra slots immediately if loaded. */
	public synchronized void save(HolderLookup.Provider registries, UUID uuid) {
		NonNullList<ItemStack> extra = cache.get(uuid);
		if (extra == null) {
			return;
		}
		writeToDisk(registries, uuid, extra);
	}

	/** Flushes {@code uuid}'s extra slots to disk and removes them from memory (call on disconnect). */
	public synchronized void saveAndUnload(HolderLookup.Provider registries, UUID uuid) {
		NonNullList<ItemStack> extra = cache.remove(uuid);
		if (extra != null) {
			writeToDisk(registries, uuid, extra);
		}
	}

	/** Flushes every cached player's extra slots and clears the cache (call on server stop). */
	public synchronized void saveAllAndClear(HolderLookup.Provider registries) {
		for (Map.Entry<UUID, NonNullList<ItemStack>> entry : cache.entrySet()) {
			if (registries != null) {
				writeToDisk(registries, entry.getKey(), entry.getValue());
			}
		}
		cache.clear();
	}

	/** Clears the in-memory cache without writing (used when starting a fresh world). */
	public synchronized void clear() {
		cache.clear();
	}

	public Path fileFor(UUID uuid) {
		return directory.resolve(uuid + ".nbt");
	}

	private NonNullList<ItemStack> readFromDisk(HolderLookup.Provider registries, UUID uuid) {
		NonNullList<ItemStack> items = NonNullList.withSize(ExpandedEnderChest.EXTRA_SLOTS, ItemStack.EMPTY);
		Path file = fileFor(uuid);
		if (!Files.isRegularFile(file)) {
			return items;
		}
		try {
			CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
			RegistryOps<Tag> ops = registries.createSerializationContext(NbtOps.INSTANCE);
			ListTag list = root.getListOrEmpty("Items");
			for (int i = 0; i < list.size(); i++) {
				CompoundTag entry = list.getCompoundOrEmpty(i);
				int slot = entry.getIntOr("Slot", -1);
				if (slot < 0 || slot >= ExpandedEnderChest.EXTRA_SLOTS) {
					continue;
				}
				entry.read("Item", ItemStack.CODEC, ops).ifPresent(stack -> {
					if (!stack.isEmpty()) {
						items.set(slot, stack);
					}
				});
			}
		} catch (IOException | RuntimeException e) {
			if (MejtaQoL.log() != null) {
				MejtaQoL.log().error("Failed to read expanded ender chest for {} from {}", uuid, file, e);
			}
		}
		return items;
	}

	private void writeToDisk(HolderLookup.Provider registries, UUID uuid, NonNullList<ItemStack> items) {
		Path target = fileFor(uuid);
		boolean anyItem = false;
		for (int i = 0; i < items.size(); i++) {
			if (!items.get(i).isEmpty()) {
				anyItem = true;
				break;
			}
		}
		if (!anyItem) {
			try {
				Files.deleteIfExists(target);
			} catch (IOException e) {
				if (MejtaQoL.log() != null) {
					MejtaQoL.log().warn("Failed to remove empty ender chest file {}", target, e);
				}
			}
			return;
		}
		try {
			Files.createDirectories(directory);
			RegistryOps<Tag> ops = registries.createSerializationContext(NbtOps.INSTANCE);
			CompoundTag root = new CompoundTag();
			root.putInt("DataVersion", DATA_VERSION);
			ListTag list = new ListTag();
			for (int i = 0; i < items.size(); i++) {
				ItemStack stack = items.get(i);
				if (stack.isEmpty()) {
					continue;
				}
				CompoundTag entry = new CompoundTag();
				entry.putInt("Slot", i);
				entry.store("Item", ItemStack.CODEC, ops, stack);
				list.add(entry);
			}
			root.put("Items", list);

			Path tmp = directory.resolve(uuid + ".nbt.tmp");
			NbtIo.writeCompressed(root, tmp);
			try {
				Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException ignored) {
				Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException | RuntimeException e) {
			if (MejtaQoL.log() != null) {
				MejtaQoL.log().error("Failed to write expanded ender chest for {} to {}", uuid, target, e);
			}
		}
	}
}
