package com.mejta.mejtacosmetics;

import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.Vec3;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacosmetics.data.ParticleStyle;
import com.mejta.mejtacosmetics.data.PlayerCosmeticsData;

/**
 * Purely visual, vanish-aware particle effects: arrow trails, elytra flight trails,
 * harmless join firework bursts, and subtle death bursts.
 */
public final class CosmeticsEffects {
	private static final double MIN_ARROW_SPEED_SQ = 0.005;

	private record TrackedArrow(WeakReference<AbstractArrow> arrow, UUID ownerId) {
	}

	private final CosmeticsService service;
	private final Map<UUID, TrackedArrow> trackedArrows = new ConcurrentHashMap<>();
	private int tickCounter;

	public CosmeticsEffects(CosmeticsService service) {
		this.service = service;
	}

	public void onEntityLoad(Entity entity) {
		if (!(entity instanceof AbstractArrow arrow)) {
			return;
		}
		if (!service.isEnabled()) {
			return;
		}
		Entity owner = arrow.getOwner();
		if (!(owner instanceof ServerPlayer player)) {
			return;
		}
		UUID ownerId = player.getUUID();
		if (!service.hasPermission(player, CosmeticsPermissions.ARROW_TRAIL.node())) {
			return;
		}
		if (ParticleStyle.parseArrowTrail(service.playerData(ownerId).arrowTrail()).isEmpty()) {
			return;
		}
		trackedArrows.put(arrow.getUUID(), new TrackedArrow(new WeakReference<>(arrow), ownerId));
	}

	public void onEntityUnload(Entity entity) {
		if (entity instanceof AbstractArrow) {
			trackedArrows.remove(entity.getUUID());
		}
	}

	public void tick(MinecraftServer server) {
		if (server == null || !service.isEnabled()) {
			return;
		}
		int interval = Math.max(1, service.trailIntervalTicks());
		if (++tickCounter % interval != 0) {
			return;
		}
		tickArrowTrails(server);
		tickElytraTrails(server);
	}

	private void tickArrowTrails(MinecraftServer server) {
		if (trackedArrows.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<UUID, TrackedArrow>> it = trackedArrows.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<UUID, TrackedArrow> entry = it.next();
			AbstractArrow arrow = entry.getValue().arrow().get();
			if (arrow == null || arrow.isRemoved() || !arrow.isAlive() || arrow.onGround()
					|| arrow.getDeltaMovement().lengthSqr() < MIN_ARROW_SPEED_SQ) {
				it.remove();
				continue;
			}
			UUID ownerId = entry.getValue().ownerId();
			if (MejtaCoreAPI.presence().isHidden(ownerId)) {
				continue;
			}
			ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
			if (owner == null || !service.hasPermission(owner, CosmeticsPermissions.ARROW_TRAIL.node())) {
				it.remove();
				continue;
			}
			Optional<ParticleStyle> styleOpt = ParticleStyle.parseArrowTrail(service.playerData(ownerId).arrowTrail());
			if (styleOpt.isEmpty()) {
				it.remove();
				continue;
			}
			if (arrow.level() instanceof ServerLevel level) {
				Vec3 pos = arrow.position();
				level.sendParticles(particleFor(styleOpt.get()), pos.x, pos.y, pos.z, 2, 0.04, 0.04, 0.04, 0.01);
			}
		}
	}

	private void tickElytraTrails(MinecraftServer server) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			UUID id = player.getUUID();
			if (player.isSpectator() || !player.isAlive() || !player.isFallFlying()) {
				continue;
			}
			if (MejtaCoreAPI.presence().isHidden(id)) {
				continue;
			}
			if (!service.hasPermission(player, CosmeticsPermissions.ELYTRA_TRAIL.node())) {
				continue;
			}
			Optional<ParticleStyle> styleOpt = ParticleStyle.parseElytraTrail(service.playerData(id).elytraTrail());
			if (styleOpt.isEmpty()) {
				continue;
			}
			Vec3 behind = player.position().subtract(player.getLookAngle().scale(0.6)).add(0, 0.5, 0);
			player.level().sendParticles(particleFor(styleOpt.get()), behind.x, behind.y, behind.z, 2, 0.15, 0.1, 0.15, 0.01);
		}
	}

	public void onJoin(ServerPlayer player) {
		service.syncOnJoin(player);
		if (!service.isEnabled()) {
			return;
		}
		UUID id = player.getUUID();
		if (MejtaCoreAPI.presence().isHidden(id)) {
			return;
		}
		if (!service.hasPermission(player, CosmeticsPermissions.JOIN_FIREWORK.node())) {
			return;
		}
		PlayerCosmeticsData data = service.playerData(id);
		if (!data.joinFirework()) {
			return;
		}
		ServerLevel level = player.level();
		double x = player.getX();
		double y = player.getY() + 1.2;
		double z = player.getZ();
		level.sendParticles(ParticleTypes.FIREWORK, x, y, z, 18, 0.35, 0.35, 0.35, 0.12);
		level.sendParticles(ParticleTypes.END_ROD, x, y, z, 10, 0.25, 0.25, 0.25, 0.08);
		if (service.joinFireworkSound()) {
			level.playSound(null, x, y, z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 0.6f, 1.2f);
			level.playSound(null, x, y, z, SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.PLAYERS, 0.5f, 1.1f);
		}
	}

	public void onDeath(ServerPlayer player) {
		if (!service.isEnabled()) {
			return;
		}
		UUID id = player.getUUID();
		if (MejtaCoreAPI.presence().isHidden(id)) {
			return;
		}
		if (!service.hasPermission(player, CosmeticsPermissions.DEATH_BURST.node())) {
			return;
		}
		Optional<ParticleStyle> styleOpt = ParticleStyle.parseDeathBurst(service.playerData(id).deathBurst());
		if (styleOpt.isEmpty()) {
			return;
		}
		ServerLevel level = player.level();
		level.sendParticles(particleFor(styleOpt.get()), player.getX(), player.getY() + 0.9, player.getZ(),
				14, 0.35, 0.35, 0.35, 0.03);
	}

	public void clearTracking() {
		trackedArrows.clear();
		tickCounter = 0;
	}

	public static ParticleOptions particleFor(ParticleStyle style) {
		return switch (style) {
			case FLAME -> ParticleTypes.SMALL_FLAME;
			case HEART -> ParticleTypes.HEART;
			case SPARK -> ParticleTypes.ELECTRIC_SPARK;
			case CHERRY -> ParticleTypes.CHERRY_LEAVES;
			case END_ROD -> ParticleTypes.END_ROD;
			case CAMPFIRE -> ParticleTypes.CAMPFIRE_COSY_SMOKE;
			case SOUL -> ParticleTypes.SOUL_FIRE_FLAME;
			case NOTE -> ParticleTypes.NOTE;
		};
	}
}
