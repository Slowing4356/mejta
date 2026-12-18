package com.mejta.mejtaqol.cosmetic;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;

/**
 * Builder QoL utilities:
 * <ul>
 *   <li>{@code /light}: toggles infinite-duration, hidden-particle {@link MobEffects#NIGHT_VISION}
 *       for permitted builders (removed cleanly on toggle, permission loss, config disable, or disconnect).</li>
 *   <li>Campfire Rest: every 40 ticks, players sitting or standing within 4 blocks of a lit
 *       {@link CampfireBlock} receive cozy ambient particles and gentle non-combat hunger/saturation relief.</li>
 * </ul>
 */
public final class BuilderQol {
	public static final double CAMPFIRE_RADIUS = 4.0;
	private static final double CAMPFIRE_RADIUS_SQ = CAMPFIRE_RADIUS * CAMPFIRE_RADIUS;
	private static final int COMFORT_MAX_FOOD = 18;
	private static final float COMFORT_MAX_SATURATION = 4.0f;

	private final Set<UUID> lightEnabled = ConcurrentHashMap.newKeySet();

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "light", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.LIGHT_ENABLED, QolPermissions.LIGHT))
				.executes(c -> MejtaQoL.builderQol().toggleLight(c.getSource().getPlayerOrException())));
	}

	public static MobEffectInstance createNightVisionEffect() {
		return new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, true, false, false);
	}

	public static boolean isLitCampfire(BlockState state) {
		return state != null
				&& state.getBlock() instanceof CampfireBlock
				&& state.hasProperty(CampfireBlock.LIT)
				&& state.getValue(CampfireBlock.LIT);
	}

	/**
	 * Applies gentle non-combat rest relief to {@code food}: restores up to 1 food point (capped at 18)
	 * and a small amount of saturation (capped at 4.0). Returns {@code true} if anything changed.
	 */
	public static boolean applyCampfireComfort(FoodData food) {
		if (food == null) {
			return false;
		}
		boolean changed = false;
		int level = food.getFoodLevel();
		if (level < COMFORT_MAX_FOOD) {
			level = level + 1;
			food.setFoodLevel(level);
			changed = true;
		}
		float sat = food.getSaturationLevel();
		float cap = Math.min((float) level, COMFORT_MAX_SATURATION);
		if (sat < cap) {
			food.setSaturation(Math.min(cap, sat + 0.5f));
			changed = true;
		}
		return changed;
	}

	public int toggleLight(ServerPlayer player) {
		if (MejtaQoL.config() == null
				|| !MejtaQoL.config().get(QolSettings.LIGHT_ENABLED)
				|| !MejtaCoreAPI.hasPermission(player, QolPermissions.LIGHT)) {
			player.sendSystemMessage(Msg.error("You cannot use /light right now."));
			return 0;
		}
		UUID id = player.getUUID();
		if (lightEnabled.remove(id)) {
			player.removeEffect(MobEffects.NIGHT_VISION);
			player.sendSystemMessage(Msg.info("Builder night vision disabled."));
			return 1;
		}
		lightEnabled.add(id);
		player.addEffect(createNightVisionEffect());
		player.sendSystemMessage(Msg.success("Builder night vision enabled."));
		return 1;
	}

	public boolean isLightEnabled(UUID playerId) {
		return lightEnabled.contains(playerId);
	}

	/** Ensures /light night vision is removed immediately if permission is lost or config is disabled. */
	public void syncLight(ServerPlayer player) {
		UUID id = player.getUUID();
		if (!lightEnabled.contains(id)) {
			return;
		}
		boolean allowed = MejtaQoL.config() != null
				&& MejtaQoL.config().get(QolSettings.LIGHT_ENABLED)
				&& MejtaCoreAPI.hasPermission(player, QolPermissions.LIGHT);
		if (!allowed) {
			lightEnabled.remove(id);
			player.removeEffect(MobEffects.NIGHT_VISION);
			return;
		}
		if (!player.hasEffect(MobEffects.NIGHT_VISION)) {
			player.addEffect(createNightVisionEffect());
		}
	}

	public void tickLight(MinecraftServer server) {
		if (server == null || lightEnabled.isEmpty()) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			syncLight(player);
		}
	}

	/** Runs every 40 server ticks to reward resting near a lit campfire outside combat. */
	public void tickCampfireRest(MinecraftServer server) {
		if (server == null || MejtaQoL.config() == null || !MejtaQoL.config().get(QolSettings.CAMPFIRE_REST_ENABLED)) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			processCampfireRest(player);
		}
	}

	/** Processes campfire rest for a single player (also used by server game tests). */
	public boolean processCampfireRest(ServerPlayer player) {
		if (MejtaQoL.config() == null || !MejtaQoL.config().get(QolSettings.CAMPFIRE_REST_ENABLED)) {
			return false;
		}
		if (!player.isAlive() || player.isSpectator()) {
			return false;
		}
		if (MejtaCoreAPI.status().inCombat(player.getUUID())) {
			return false;
		}
		boolean sittingOrStanding = SitManager.isSeat(player.getVehicle()) || player.onGround();
		if (!sittingOrStanding) {
			return false;
		}
		ServerLevel level = player.level();
		Optional<BlockPos> campfire = findNearestLitCampfire(level, player.position());
		if (campfire.isEmpty()) {
			return false;
		}
		if (!MejtaCoreAPI.presence().isHidden(player.getUUID())) {
			BlockPos cPos = campfire.get();
			level.sendParticles(ParticleTypes.HEART,
					cPos.getX() + 0.5, cPos.getY() + 0.9, cPos.getZ() + 0.5,
					1, 0.25, 0.15, 0.25, 0.01);
			level.sendParticles(ParticleTypes.SMOKE,
					cPos.getX() + 0.5, cPos.getY() + 0.7, cPos.getZ() + 0.5,
					1, 0.15, 0.1, 0.15, 0.01);
		}
		applyCampfireComfort(player.getFoodData());
		return true;
	}

	public static Optional<BlockPos> findNearestLitCampfire(ServerLevel level, Vec3 pos) {
		int minX = (int) Math.floor(pos.x - CAMPFIRE_RADIUS);
		int maxX = (int) Math.floor(pos.x + CAMPFIRE_RADIUS);
		int minY = (int) Math.floor(pos.y - CAMPFIRE_RADIUS);
		int maxY = (int) Math.floor(pos.y + CAMPFIRE_RADIUS);
		int minZ = (int) Math.floor(pos.z - CAMPFIRE_RADIUS);
		int maxZ = (int) Math.floor(pos.z + CAMPFIRE_RADIUS);

		BlockPos best = null;
		double bestDistSq = Double.MAX_VALUE;
		for (BlockPos p : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
			if (!level.isLoaded(p)) {
				continue;
			}
			if (!isLitCampfire(level.getBlockState(p))) {
				continue;
			}
			double dx = (p.getX() + 0.5) - pos.x;
			double dy = (p.getY() + 0.5) - pos.y;
			double dz = (p.getZ() + 0.5) - pos.z;
			double distSq = dx * dx + dy * dy + dz * dz;
			if (distSq <= CAMPFIRE_RADIUS_SQ && distSq < bestDistSq) {
				bestDistSq = distSq;
				best = p.immutable();
			}
		}
		return Optional.ofNullable(best);
	}

	public void onLeave(ServerPlayer player) {
		if (lightEnabled.remove(player.getUUID())) {
			player.removeEffect(MobEffects.NIGHT_VISION);
		}
	}

	public void clear() {
		lightEnabled.clear();
	}
}
