package com.mejta.mejtaqol.cosmetic;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import net.minecraft.commands.Commands;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.data.Prefs;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;

/**
 * {@code /trail [flame|heart|spark|magic|cherry|soul|note|off]}: spawns subtle cosmetic particles at a
 * moving player's feet every 4 ticks, persisted in {@link Prefs} and suppressed while vanished.
 */
public final class TrailManager {
	public enum TrailType {
		FLAME("flame", () -> ParticleTypes.SMALL_FLAME, 2, 0.01),
		HEART("heart", () -> ParticleTypes.HEART, 1, 0.01),
		SPARK("spark", () -> ParticleTypes.ELECTRIC_SPARK, 2, 0.02),
		MAGIC("magic", () -> ParticleTypes.ENCHANT, 2, 0.05),
		CHERRY("cherry", () -> ParticleTypes.CHERRY_LEAVES, 2, 0.01),
		SOUL("soul", () -> ParticleTypes.SOUL_FIRE_FLAME, 1, 0.01),
		NOTE("note", () -> ParticleTypes.NOTE, 1, 0.01);

		private final String id;
		private final Supplier<ParticleOptions> particle;
		private final int count;
		private final double speed;

		TrailType(String id, Supplier<ParticleOptions> particle, int count, double speed) {
			this.id = id;
			this.particle = particle;
			this.count = count;
			this.speed = speed;
		}

		public String id() {
			return id;
		}

		public ParticleOptions particle() {
			return particle.get();
		}

		public int count() {
			return count;
		}

		public double speed() {
			return speed;
		}

		public static Optional<TrailType> byId(String name) {
			if (name == null) {
				return Optional.empty();
			}
			String normalized = name.trim().toLowerCase(Locale.ROOT);
			for (TrailType type : values()) {
				if (type.id.equals(normalized)) {
					return Optional.of(type);
				}
			}
			return Optional.empty();
		}
	}

	private static final double MIN_MOVE_DIST_SQ = 0.01; // 0.1 blocks in 4 ticks

	private final Prefs prefs;
	private final Map<UUID, Vec3> lastPositions = new ConcurrentHashMap<>();

	public TrailManager(Prefs prefs) {
		this.prefs = prefs;
	}

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "trail", (root, ctx) -> {
			root.requires(Cmds.available(QolSettings.TRAIL_ENABLED, QolPermissions.TRAIL))
					.executes(c -> MejtaQoL.trails().status(c.getSource().getPlayerOrException()))
					.then(Commands.literal("off")
							.executes(c -> MejtaQoL.trails().clear(c.getSource().getPlayerOrException())));
			for (TrailType type : TrailType.values()) {
				root.then(Commands.literal(type.id())
						.executes(c -> MejtaQoL.trails().select(c.getSource().getPlayerOrException(), type)));
			}
		});
	}

	public int status(ServerPlayer player) {
		Optional<String> active = prefs.trail(player.getUUID());
		if (active.isEmpty()) {
			player.sendSystemMessage(Msg.info("No trail active. Options: flame, heart, spark, magic, cherry, soul, note, off."));
		} else {
			player.sendSystemMessage(Msg.info("Active trail: ").append(Msg.highlight(active.get()))
					.append(Msg.info(". Use /trail off to disable.")));
		}
		return 1;
	}

	public int select(ServerPlayer player, TrailType type) {
		prefs.setTrail(player.getUUID(), type.id());
		player.sendSystemMessage(Msg.success("Equipped particle trail: ").append(Msg.highlight(type.id())).append(Msg.success(".")));
		return 1;
	}

	public int clear(ServerPlayer player) {
		prefs.setTrail(player.getUUID(), null);
		lastPositions.remove(player.getUUID());
		player.sendSystemMessage(Msg.info("Particle trail disabled."));
		return 1;
	}

	/** Called every 4 server ticks on END_SERVER_TICK. */
	public void tick(MinecraftServer server) {
		if (server == null || MejtaQoL.config() == null || !MejtaQoL.config().get(QolSettings.TRAIL_ENABLED)) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			UUID id = player.getUUID();
			Optional<TrailType> typeOpt = prefs.trail(id).flatMap(TrailType::byId);
			if (typeOpt.isEmpty()) {
				lastPositions.remove(id);
				continue;
			}
			if (player.isSpectator() || !player.isAlive()
					|| !MejtaCoreAPI.hasPermission(player, QolPermissions.TRAIL)
					|| MejtaCoreAPI.presence().isHidden(id)) {
				lastPositions.remove(id);
				continue;
			}
			Vec3 pos = player.position();
			Vec3 prev = lastPositions.put(id, pos);
			if (prev == null || prev.distanceToSqr(pos) < MIN_MOVE_DIST_SQ) {
				continue;
			}
			TrailType type = typeOpt.get();
			ServerLevel level = player.level();
			level.sendParticles(type.particle(), pos.x, pos.y + 0.15, pos.z, type.count(), 0.2, 0.05, 0.2, type.speed());
		}
	}

	public void onLeave(UUID playerId) {
		lastPositions.remove(playerId);
	}

	public void clearTracking() {
		lastPositions.clear();
	}
}
