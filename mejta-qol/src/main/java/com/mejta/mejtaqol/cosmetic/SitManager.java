package com.mejta.mejtaqol.cosmetic;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;

/**
 * {@code /sit} and right-clicking stairs or bottom slabs with an empty main hand: spawns an invisible,
 * silent, no-gravity, invulnerable marker {@link ArmorStand} seat and mounts the player on it.
 * Cleans up seats automatically on dismount, block removal, disconnect, death, and server stop.
 */
public final class SitManager {
	public static final String SEAT_TAG = "mejtaqol_seat";
	public static final double HALF_BLOCK_SEAT_OFFSET = 0.4;

	private final Map<UUID, ArmorStand> activeSeats = new ConcurrentHashMap<>();
	private final Map<UUID, BlockPos> seatBlocks = new ConcurrentHashMap<>();

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "sit", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.SIT_ENABLED, QolPermissions.SIT))
				.executes(c -> MejtaQoL.sit().sit(c.getSource().getPlayerOrException())));
	}

	/** Registers right-click sitting on bottom-half stairs and bottom slabs. */
	public static void registerEvents() {
		UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
			if (world.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
				return InteractionResult.PASS;
			}
			if (hand != InteractionHand.MAIN_HAND || hitResult.getDirection() == Direction.DOWN) {
				return InteractionResult.PASS;
			}
			if (!canAttemptBlockSit(serverPlayer)) {
				return InteractionResult.PASS;
			}
			BlockPos pos = hitResult.getBlockPos();
			BlockState state = world.getBlockState(pos);
			if (!isSittableBlock(state) || !hasSpaceAbove(world, pos)) {
				return InteractionResult.PASS;
			}
			SitManager manager = MejtaQoL.sit();
			if (manager == null) {
				return InteractionResult.PASS;
			}
			return manager.sitOnBlock(serverPlayer, pos, state)
					? InteractionResult.SUCCESS_SERVER
					: InteractionResult.PASS;
		});
	}

	public static boolean canAttemptBlockSit(ServerPlayer player) {
		if (MejtaQoL.config() == null
				|| !MejtaQoL.config().get(QolSettings.SIT_ENABLED)
				|| !MejtaQoL.config().get(QolSettings.SIT_STAIRS_ENABLED)) {
			return false;
		}
		return canTriggerBlockSit(
				player.getMainHandItem().isEmpty(),
				player.isShiftKeyDown(),
				player.isSpectator(),
				player.isPassenger(),
				player.isSwimming(),
				player.isFallFlying(),
				MejtaCoreAPI.hasPermission(player, QolPermissions.SIT));
	}

	public static boolean canTriggerBlockSit(boolean emptyMainHand, boolean shifting, boolean spectator,
			boolean passenger, boolean swimming, boolean fallFlying, boolean hasPermission) {
		return emptyMainHand && !shifting && !spectator && !passenger && !swimming && !fallFlying && hasPermission;
	}

	/** True for bottom-half stairs and bottom slabs. */
	public static boolean isSittableBlock(BlockState state) {
		if (state == null) {
			return false;
		}
		if (state.getBlock() instanceof StairBlock) {
			return state.hasProperty(StairBlock.HALF) && isSittableStairHalf(state.getValue(StairBlock.HALF));
		}
		if (state.getBlock() instanceof SlabBlock) {
			return state.hasProperty(SlabBlock.TYPE) && isSittableSlabType(state.getValue(SlabBlock.TYPE));
		}
		return false;
	}

	public static boolean isSittableStairHalf(Half half) {
		return half == Half.BOTTOM;
	}

	public static boolean isSittableSlabType(SlabType type) {
		return type == SlabType.BOTTOM;
	}

	public static boolean hasSpaceAbove(BlockGetter level, BlockPos pos) {
		BlockPos above = pos.above();
		BlockState aboveState = level.getBlockState(above);
		return aboveState.getCollisionShape(level, above).isEmpty() && aboveState.getFluidState().isEmpty();
	}

	public static double blockSeatY(BlockPos pos) {
		return pos.getY() + HALF_BLOCK_SEAT_OFFSET;
	}

	public static float blockSeatYaw(BlockState state, float fallbackYaw) {
		if (state != null && state.getBlock() instanceof StairBlock && state.hasProperty(StairBlock.FACING)) {
			return state.getValue(StairBlock.FACING).getOpposite().toYRot();
		}
		return fallbackYaw;
	}

	public int sit(ServerPlayer player) {
		if (player.isPassenger()) {
			Entity vehicle = player.getVehicle();
			if (isSeat(vehicle)) {
				player.stopRiding();
				discardSeat(player.getUUID());
				return 1;
			}
			player.sendSystemMessage(Msg.error("You are already riding something."));
			return 0;
		}
		if (!player.onGround()) {
			player.sendSystemMessage(Msg.error("You must be standing on the ground to sit."));
			return 0;
		}
		if (player.isSwimming() || player.isFallFlying()) {
			player.sendSystemMessage(Msg.error("You can't sit right now."));
			return 0;
		}
		if (!mountSeat(player, player.getX(), player.getY() - 0.1, player.getZ(), player.getYRot(), null)) {
			player.sendSystemMessage(Msg.error("Could not sit here."));
			return 0;
		}
		return 1;
	}

	public boolean sitOnBlock(ServerPlayer player, BlockPos pos, BlockState state) {
		if (!isSittableBlock(state)) {
			return false;
		}
		return mountSeat(player,
				pos.getX() + 0.5,
				blockSeatY(pos),
				pos.getZ() + 0.5,
				blockSeatYaw(state, player.getYRot()),
				pos.immutable());
	}

	private boolean mountSeat(ServerPlayer player, double x, double y, double z, float yRot, BlockPos blockPos) {
		discardSeat(player.getUUID());
		ServerLevel level = player.level();
		ArmorStand seat = createSeat(level, x, y, z, yRot);
		if (!level.addFreshEntity(seat)) {
			return false;
		}
		if (!player.startRiding(seat, true, true)) {
			seat.discard();
			return false;
		}
		activeSeats.put(player.getUUID(), seat);
		if (blockPos != null) {
			seatBlocks.put(player.getUUID(), blockPos);
		}
		return true;
	}

	/** Creates an invisible, silent, no-gravity, invulnerable marker {@link ArmorStand} seat entity. */
	public static ArmorStand createSeat(ServerLevel level, double x, double y, double z, float yRot) {
		ArmorStand seat = new ArmorStand(level, x, y, z);
		seat.setInvisible(true);
		seat.setNoGravity(true);
		seat.setInvulnerable(true);
		seat.setSilent(true);
		seat.setNoBasePlate(true);
		byte flags = seat.getEntityData().get(ArmorStand.DATA_CLIENT_FLAGS);
		seat.getEntityData().set(ArmorStand.DATA_CLIENT_FLAGS, (byte) (flags | ArmorStand.CLIENT_FLAG_MARKER));
		seat.setYRot(yRot);
		seat.addTag(SEAT_TAG);
		return seat;
	}

	/** Discards any seat whose passenger has dismounted, died, left, or whose block was broken. */
	public void tick(MinecraftServer server) {
		if (activeSeats.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<UUID, ArmorStand>> it = activeSeats.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, ArmorStand> entry = it.next();
			UUID playerId = entry.getKey();
			ArmorStand seat = entry.getValue();
			Entity passenger = seat.getFirstPassenger();
			BlockPos blockPos = seatBlocks.get(playerId);
			boolean blockBroken = blockPos != null && seat.level() instanceof ServerLevel sl && sl.isLoaded(blockPos)
					&& !isSittableBlock(sl.getBlockState(blockPos));
			if (seat.isRemoved() || passenger == null || !passenger.isAlive()
					|| !passenger.getUUID().equals(playerId) || blockBroken) {
				if (!seat.isRemoved()) {
					seat.ejectPassengers();
					seat.discard();
				}
				seatBlocks.remove(playerId);
				it.remove();
			}
		}
	}

	public void onLeave(UUID playerId) {
		discardSeat(playerId);
	}

	public void onDeath(UUID playerId) {
		discardSeat(playerId);
	}

	public void discardAll() {
		for (ArmorStand seat : activeSeats.values()) {
			if (seat != null && !seat.isRemoved()) {
				seat.discard();
			}
		}
		activeSeats.clear();
		seatBlocks.clear();
	}

	public int activeCount() {
		return activeSeats.size();
	}

	/** Tracks an already-mounted seat (used internally and by server game tests). */
	public void trackSeat(UUID riderId, ArmorStand seat) {
		activeSeats.put(riderId, seat);
	}

	public static boolean isSeat(Entity entity) {
		return entity instanceof ArmorStand && entity.entityTags().contains(SEAT_TAG);
	}

	private void discardSeat(UUID playerId) {
		seatBlocks.remove(playerId);
		ArmorStand seat = activeSeats.remove(playerId);
		if (seat != null && !seat.isRemoved()) {
			seat.ejectPassengers();
			seat.discard();
		}
	}
}
