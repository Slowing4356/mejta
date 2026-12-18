package com.mejta.mejtaqol.cosmetic;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;

/**
 * {@code /sit}: spawns an invisible, silent, no-gravity, invulnerable marker {@link ArmorStand} seat at the
 * player's feet and mounts them on it. Cleans up seats automatically on dismount, disconnect, death and server stop.
 */
public final class SitManager {
	public static final String SEAT_TAG = "mejtaqol_seat";

	private final Map<UUID, ArmorStand> activeSeats = new ConcurrentHashMap<>();

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "sit", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.SIT_ENABLED, QolPermissions.SIT))
				.executes(c -> MejtaQoL.sit().sit(c.getSource().getPlayerOrException())));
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

		// Clean up any stale seat reference for this player before creating a new one
		discardSeat(player.getUUID());

		ServerLevel level = player.level();
		ArmorStand seat = createSeat(level, player.getX(), player.getY() - 0.1, player.getZ(), player.getYRot());

		if (!level.addFreshEntity(seat)) {
			player.sendSystemMessage(Msg.error("Could not sit here."));
			return 0;
		}
		if (!player.startRiding(seat, true, true)) {
			seat.discard();
			player.sendSystemMessage(Msg.error("Could not sit here."));
			return 0;
		}
		activeSeats.put(player.getUUID(), seat);
		return 1;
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

	/** Discards any seat whose passenger has dismounted, died, or left. */
	public void tick(MinecraftServer server) {
		if (activeSeats.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<UUID, ArmorStand>> it = activeSeats.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, ArmorStand> entry = it.next();
			ArmorStand seat = entry.getValue();
			Entity passenger = seat.getFirstPassenger();
			if (seat.isRemoved() || passenger == null || !passenger.isAlive() || !passenger.getUUID().equals(entry.getKey())) {
				if (!seat.isRemoved()) {
					seat.discard();
				}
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
		ArmorStand seat = activeSeats.remove(playerId);
		if (seat != null && !seat.isRemoved()) {
			seat.ejectPassengers();
			seat.discard();
		}
	}
}
