package com.mejta.mejtacrates.world;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.server.Scheduler;
import com.mejta.mejtacrates.CrateSettings;
import com.mejta.mejtacrates.CrateTexts;
import com.mejta.mejtacrates.data.Crate;
import com.mejta.mejtacrates.data.CrateStore;

/**
 * Manages floating {@link Display.TextDisplay} holograms above placed crate blocks, subtle ambient
 * particle rings around active crates, and harmless cosmetic firework bursts on crate wins.
 */
public final class CrateHolograms {
	public static final String HOLOGRAM_TAG = "mejtacrates_hologram";
	public static final String CRATE_TAG_PREFIX = "mejtacrates_hologram.";
	public static final int PARTICLE_INTERVAL_TICKS = 10;
	public static final double PLAYER_RANGE_BLOCKS = 24.0;
	public static final double HOLOGRAM_Y_OFFSET = 1.35;
	public static final double RING_RADIUS = 0.85;
	public static final double RING_Y_OFFSET = 0.75;
	public static final int RING_POINTS = 6;

	private final CrateStore store;
	private final ConfigHandle config;
	private final Logger log;
	private final Map<String, UUID> spawned = new ConcurrentHashMap<>();

	private MinecraftServer server;
	private Scheduler.Task task;
	private long pulseStep;

	public CrateHolograms(CrateStore store, ConfigHandle config, Logger log) {
		this.store = store;
		this.config = config;
		this.log = log;
	}

	public void start(MinecraftServer server) {
		this.server = server;
		respawnAll();
		if (task != null) {
			task.cancel();
		}
		task = MejtaCoreAPI.scheduler().runEvery(PARTICLE_INTERVAL_TICKS, this::tick);
	}

	public void stop() {
		if (task != null) {
			task.cancel();
			task = null;
		}
		removeAll();
		spawned.clear();
		server = null;
	}

	public void respawnAll() {
		if (server == null) {
			return;
		}
		removeAll();
		if (!config.get(CrateSettings.HOLOGRAM_ENABLED)) {
			return;
		}
		for (CrateStore.CrateBlock block : store.blocks()) {
			spawnForBlock(block);
		}
	}

	public void refreshCrate(String crateId) {
		if (server == null || crateId == null) {
			return;
		}
		removeByCrate(crateId);
		if (!config.get(CrateSettings.HOLOGRAM_ENABLED)) {
			return;
		}
		for (CrateStore.CrateBlock block : store.blocks()) {
			if (block.crate().equals(crateId)) {
				spawnForBlock(block);
			}
		}
	}

	public void onBlockSet(CrateStore.CrateBlock block) {
		if (server == null || block == null) {
			return;
		}
		removeAt(block.dimension(), block.x(), block.y(), block.z());
		if (config.get(CrateSettings.HOLOGRAM_ENABLED)) {
			spawnForBlock(block);
		}
	}

	public void onBlockRemoved(String dimension, int x, int y, int z) {
		if (server == null) {
			return;
		}
		removeAt(dimension, x, y, z);
	}

	public boolean hasTrackedHologram(String dimension, int x, int y, int z) {
		return spawned.containsKey(positionKey(dimension, x, y, z));
	}

	private void tick() {
		if (server == null) {
			return;
		}
		pulseStep++;
		boolean holoEnabled = config.get(CrateSettings.HOLOGRAM_ENABLED);
		boolean particlesEnabled = config.get(CrateSettings.HOLOGRAM_PARTICLES);
		for (CrateStore.CrateBlock block : store.blocks()) {
			Optional<Crate> crateOpt = store.crate(block.crate());
			if (crateOpt.isEmpty()) {
				continue;
			}
			ServerLevel level = resolveLevel(server, block.dimension());
			if (level == null) {
				continue;
			}
			BlockPos pos = new BlockPos(block.x(), block.y(), block.z());
			if (!level.isLoaded(pos)) {
				continue;
			}
			if (holoEnabled) {
				UUID id = spawned.get(block.position());
				Entity existing = id != null ? level.getEntity(id) : null;
				if (existing == null || !existing.isAlive() || !shouldKeepExistingHologram(existing.entityTags(), block.crate(), true)) {
					spawnForBlock(block);
				}
			} else if (spawned.containsKey(block.position())) {
				removeAt(block.dimension(), block.x(), block.y(), block.z());
			}
			if (particlesEnabled && anyPlayerNear(level, block)) {
				spawnRing(level, block, ringPhase(pulseStep));
			}
		}
	}

	private void spawnForBlock(CrateStore.CrateBlock block) {
		Optional<Crate> crateOpt = store.crate(block.crate());
		if (!shouldShowHologram(config.get(CrateSettings.HOLOGRAM_ENABLED), block, crateOpt)) {
			return;
		}
		ServerLevel level = resolveLevel(server, block.dimension());
		if (level == null) {
			return;
		}
		BlockPos pos = new BlockPos(block.x(), block.y(), block.z());
		if (!level.isLoaded(pos)) {
			return;
		}
		removeAt(block.dimension(), block.x(), block.y(), block.z());

		Crate crate = crateOpt.get();
		Display.TextDisplay display = new Display.TextDisplay(EntityType.TEXT_DISPLAY, level);
		double[] coords = hologramPosition(block.x(), block.y(), block.z());
		display.setPos(coords[0], coords[1], coords[2]);
		display.setText(buildHologramText(crate));
		display.setBillboardConstraints(Display.BillboardConstraints.CENTER);
		display.setFlags((byte) (display.getFlags() | Display.TextDisplay.FLAG_SHADOW));
		display.setLineWidth(300);
		display.addTag(HOLOGRAM_TAG);
		display.addTag(crateTag(crate.id()));
		if (level.addFreshEntity(display)) {
			spawned.put(block.position(), display.getUUID());
		} else {
			log.debug("Could not spawn crate hologram for {} at {}", crate.id(), block.position());
		}
	}

	private void removeAll() {
		if (server == null) {
			return;
		}
		for (ServerLevel level : server.getAllLevels()) {
			List<? extends Display.TextDisplay> entities = level.getEntities(EntityType.TEXT_DISPLAY,
					e -> shouldCleanup(e.entityTags(), null));
			for (Display.TextDisplay entity : entities) {
				entity.discard();
			}
		}
		spawned.clear();
	}

	private void removeByCrate(String crateId) {
		if (server == null) {
			return;
		}
		for (ServerLevel level : server.getAllLevels()) {
			List<? extends Display.TextDisplay> entities = level.getEntities(EntityType.TEXT_DISPLAY,
					e -> shouldCleanup(e.entityTags(), crateId));
			for (Display.TextDisplay entity : entities) {
				entity.discard();
			}
		}
		for (CrateStore.CrateBlock block : store.blocks()) {
			if (block.crate().equals(crateId)) {
				spawned.remove(block.position());
			}
		}
	}

	private void removeAt(String dimension, int x, int y, int z) {
		UUID tracked = spawned.remove(positionKey(dimension, x, y, z));
		ServerLevel level = resolveLevel(server, dimension);
		if (level == null) {
			return;
		}
		if (tracked != null) {
			Entity entity = level.getEntity(tracked);
			if (entity != null) {
				entity.discard();
			}
		}
		BlockPos pos = new BlockPos(x, y, z);
		if (level.isLoaded(pos)) {
			AABB box = hologramSearchBox(x, y, z);
			for (Display.TextDisplay entity : level.getEntitiesOfClass(Display.TextDisplay.class, box,
					e -> shouldCleanup(e.entityTags(), null))) {
				entity.discard();
			}
		}
	}

	private static boolean anyPlayerNear(ServerLevel level, CrateStore.CrateBlock block) {
		for (ServerPlayer player : level.players()) {
			if (!player.isSpectator() && isWithinRange(player.getX(), player.getY(), player.getZ(),
					block.x(), block.y(), block.z(), PLAYER_RANGE_BLOCKS)) {
				return true;
			}
		}
		return false;
	}

	private static void spawnRing(ServerLevel level, CrateStore.CrateBlock block, double phase) {
		for (int i = 0; i < RING_POINTS; i++) {
			double[] pt = ringPoint(block.x(), block.y(), block.z(), i, RING_POINTS, RING_RADIUS, phase);
			level.sendParticles(ParticleTypes.END_ROD, pt[0], pt[1], pt[2], 1, 0.0, 0.0, 0.0, 0.0);
		}
	}

	/** Spawns a 100% damage-free cosmetic firework particle burst and sound at {@code player}. */
	public static void spawnWinFirework(ServerPlayer player) {
		ServerLevel level = player.level();
		double x = player.getX();
		double y = player.getY() + 1.2;
		double z = player.getZ();
		level.sendParticles(ParticleTypes.FIREWORK, x, y, z, 28, 0.35, 0.35, 0.35, 0.12);
		level.sendParticles(ParticleTypes.END_ROD, x, y, z, 14, 0.25, 0.25, 0.25, 0.08);
		level.playSound(null, x, y, z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.PLAYERS, 0.8F, 1.0F);
		level.playSound(null, x, y, z, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.PLAYERS, 0.6F, 1.1F);
	}

	public static Component buildHologramText(Crate crate) {
		return CrateTexts.name(crate)
				.append(Component.literal("\nRight-click to open | Left-click to preview").withStyle(ChatFormatting.GRAY));
	}

	private static ServerLevel resolveLevel(MinecraftServer server, String dimension) {
		if (server == null || dimension == null || dimension.isBlank()) {
			return null;
		}
		Identifier id = Identifier.tryParse(dimension);
		if (id == null) {
			return null;
		}
		ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
		return server.getLevel(key);
	}

	// ---------------------------------------------------------------- pure math & cleanup rules

	public static String positionKey(String dimension, int x, int y, int z) {
		return dimension + " " + x + " " + y + " " + z;
	}

	public static String crateTag(String crateId) {
		return CRATE_TAG_PREFIX + crateId;
	}

	public static boolean isOurHologram(Collection<String> entityTags) {
		return entityTags != null && entityTags.contains(HOLOGRAM_TAG);
	}

	/**
	 * Whether an entity with {@code entityTags} should be removed during cleanup.
	 * When {@code crateIdFilter} is {@code null}, any MejtaCrates hologram matches; otherwise only
	 * holograms belonging to that crate ID match.
	 */
	public static boolean shouldCleanup(Collection<String> entityTags, String crateIdFilter) {
		if (!isOurHologram(entityTags)) {
			return false;
		}
		return crateIdFilter == null || entityTags.contains(crateTag(crateIdFilter));
	}

	public static boolean shouldShowHologram(boolean hologramEnabled, CrateStore.CrateBlock block, Optional<Crate> crate) {
		return hologramEnabled && block != null && crate != null && crate.isPresent();
	}

	public static boolean shouldKeepExistingHologram(Collection<String> entityTags, String expectedCrateId, boolean hologramEnabled) {
		return hologramEnabled && expectedCrateId != null && isOurHologram(entityTags) && entityTags.contains(crateTag(expectedCrateId));
	}

	public static double[] hologramPosition(int blockX, int blockY, int blockZ) {
		return new double[]{blockX + 0.5, blockY + HOLOGRAM_Y_OFFSET, blockZ + 0.5};
	}

	public static AABB hologramSearchBox(int blockX, int blockY, int blockZ) {
		return new AABB(blockX, blockY, blockZ, blockX + 1.0, blockY + 3.0, blockZ + 1.0);
	}

	public static double ringPhase(long tickStep) {
		return Math.floorMod(tickStep, 24L) * (Math.PI / 12.0);
	}

	public static double[] ringPoint(int blockX, int blockY, int blockZ, int pointIndex, int totalPoints, double radius, double phaseRadians) {
		if (totalPoints <= 0) {
			throw new IllegalArgumentException("totalPoints must be positive");
		}
		double angle = phaseRadians + (2.0 * Math.PI * pointIndex) / totalPoints;
		double x = blockX + 0.5 + radius * Math.cos(angle);
		double y = blockY + RING_Y_OFFSET + 0.12 * Math.sin(angle * 2.0 + phaseRadians);
		double z = blockZ + 0.5 + radius * Math.sin(angle);
		return new double[]{x, y, z};
	}

	public static boolean isWithinRange(double playerX, double playerY, double playerZ, int blockX, int blockY, int blockZ, double maxDistance) {
		if (maxDistance < 0) {
			return false;
		}
		double dx = playerX - (blockX + 0.5);
		double dy = playerY - (blockY + 0.5);
		double dz = playerZ - (blockZ + 0.5);
		return dx * dx + dy * dy + dz * dz <= maxDistance * maxDistance;
	}
}
