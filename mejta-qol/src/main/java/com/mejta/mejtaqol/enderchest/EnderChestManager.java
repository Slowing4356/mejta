package com.mejta.mejtaqol.enderchest;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.enderchest.EnderChestProvider;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.util.Msg;

/**
 * Coordinates expanded 3..6 row Ender Chests for both {@code /ec} ({@code /enderchest}) and physical
 * Ender Chest blocks, backed by {@link EnderChestStorage}, and exposes them to other addons via
 * MejtaCore's {@link EnderChestProvider}.
 */
public final class EnderChestManager implements EnderChestProvider {
	public static final String ROWS_PERMISSION_PREFIX = "mejtaqol.enderchest.rows";

	private final EnderChestStorage storage;

	public EnderChestManager(Path directory) {
		this.storage = new EnderChestStorage(directory);
	}

	public EnderChestStorage storage() {
		return storage;
	}

	/** Registers right-click handling on physical Ender Chest blocks. */
	public static void registerEvents() {
		UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
			if (world.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
				return InteractionResult.PASS;
			}
			if (hand != InteractionHand.MAIN_HAND || serverPlayer.isShiftKeyDown() || serverPlayer.isSpectator()) {
				return InteractionResult.PASS;
			}
			BlockPos pos = hitResult.getBlockPos();
			if (!world.getBlockState(pos).is(Blocks.ENDER_CHEST)) {
				return InteractionResult.PASS;
			}
			BlockPos above = pos.above();
			if (world.getBlockState(above).isRedstoneConductor(world, above)) {
				return InteractionResult.SUCCESS_SERVER; // blocked above, matches vanilla EnderChestBlock
			}
			if (!(world.getBlockEntity(pos) instanceof EnderChestBlockEntity blockEntity)) {
				return InteractionResult.PASS;
			}
			EnderChestManager manager = MejtaQoL.enderChests();
			if (manager == null) {
				return InteractionResult.PASS;
			}
			manager.open(serverPlayer, blockEntity);
			return InteractionResult.SUCCESS_SERVER;
		});
	}

	/** Permitted Ender Chest rows (3..6) for {@code player} from {@code mejtaqol.enderchest.rows.<n>}. */
	public static int permittedRows(ServerPlayer player) {
		return ExpandedEnderChest.clampRows(
				MejtaCoreAPI.permissions().getInt(player, ROWS_PERMISSION_PREFIX, ExpandedEnderChest.MIN_ROWS));
	}

	/**
	 * Opens {@code player}'s expanded Ender Chest.
	 *
	 * @param blockEntity the physical Ender Chest block entity, or {@code null} when opened via {@code /ec}
	 */
	public void open(ServerPlayer player, EnderChestBlockEntity blockEntity) {
		MinecraftServer server = player.level().getServer();
		PlayerEnderChestContainer vanilla = player.getEnderChestInventory();
		vanilla.setActiveChest(blockEntity);

		NonNullList<ItemStack> extra = storage.load(server.registryAccess(), player.getUUID());
		int permitted = permittedRows(player);
		int highestOccupied = ExpandedEnderChest.highestOccupiedExtraRow(extra);
		int effective = ExpandedEnderChest.effectiveRows(permitted, highestOccupied);

		Runnable saveNow = () -> storage.save(server.registryAccess(), player.getUUID());
		ExpandedEnderChest.CombinedContainer combined = new ExpandedEnderChest.CombinedContainer(
				vanilla, extra, effective, saveNow);

		Component title = effective > permitted
				? Component.literal("Ender Chest (Withdraw-Only Rows)")
				: Component.translatable("container.enderchest");

		player.openMenu(new SimpleMenuProvider(
				(id, inv, p) -> new ExpandedEnderChestMenu(id, inv, combined, effective, permitted, saveNow),
				title));
		player.awardStat(Stats.OPEN_ENDERCHEST);

		if (effective > permitted) {
			player.sendSystemMessage(Msg.info("Rows above " + permitted
					+ " are withdraw-only after a rank change. You can take items out anytime."));
		}
	}

	public void onLeave(MinecraftServer server, ServerPlayer player) {
		if (server != null && player != null) {
			storage.saveAndUnload(server.registryAccess(), player.getUUID());
		}
	}

	public void onServerStop(MinecraftServer server) {
		storage.saveAllAndClear(server == null ? null : server.registryAccess());
	}

	public void reset() {
		storage.clear();
	}

	// ---------------------------------------------------------------- EnderChestProvider

	@Override
	public int rows(MinecraftServer server, UUID uuid) {
		int permitted = ExpandedEnderChest.clampRows(
				MejtaCoreAPI.permissions().getInt(uuid, ROWS_PERMISSION_PREFIX, ExpandedEnderChest.MIN_ROWS));
		int highestOccupied = server == null
				? 0
				: ExpandedEnderChest.highestOccupiedExtraRow(storage.peekOrRead(server.registryAccess(), uuid));
		return ExpandedEnderChest.effectiveRows(permitted, highestOccupied);
	}

	@Override
	public Container liveContainer(ServerPlayer target) {
		MinecraftServer server = target.level().getServer();
		PlayerEnderChestContainer vanilla = target.getEnderChestInventory();
		NonNullList<ItemStack> extra = storage.load(server.registryAccess(), target.getUUID());
		int permitted = permittedRows(target);
		int effective = ExpandedEnderChest.effectiveRows(permitted, ExpandedEnderChest.highestOccupiedExtraRow(extra));
		Runnable saveNow = () -> storage.save(server.registryAccess(), target.getUUID());
		return new ExpandedEnderChest.CombinedContainer(vanilla, extra, effective, saveNow);
	}

	@Override
	public List<ItemStack> loadOfflineExtra(MinecraftServer server, UUID uuid) {
		NonNullList<ItemStack> extra = storage.peekOrRead(server.registryAccess(), uuid);
		List<ItemStack> result = new ArrayList<>(ExpandedEnderChest.EXTRA_SLOTS);
		for (int i = 0; i < ExpandedEnderChest.EXTRA_SLOTS; i++) {
			result.add(extra.get(i).copy());
		}
		return result;
	}

	@Override
	public void saveOfflineExtra(MinecraftServer server, UUID uuid, List<ItemStack> extraSlots) {
		storage.saveExternal(server.registryAccess(), uuid, extraSlots);
	}

	@Override
	public void flush(MinecraftServer server, UUID uuid) {
		if (server != null && uuid != null) {
			storage.save(server.registryAccess(), uuid);
		}
	}
}
