package com.mejta.mejtaperf.tick;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

/**
 * Scans loaded entities across every dimension grouped by {@link ChunkPos} and formats the most
 * entity-heavy chunks with exact {@code /tp} coordinates for lag alerts, logs and {@code /mperf chunks}.
 */
public final class ChunkInspector {
	/** Loaded entity summary for a single chunk, including representative {@code /tp} block coordinates. */
	public record ChunkEntities(String dim, int chunkX, int chunkZ, int tpX, int tpY, int tpZ, int count, String topType) {
	}

	private static final Comparator<ChunkEntities> BY_COUNT_DESC = Comparator
			.comparingInt(ChunkEntities::count).reversed()
			.thenComparing(ChunkEntities::dim)
			.thenComparingInt(ChunkEntities::chunkX)
			.thenComparingInt(ChunkEntities::chunkZ);

	private static final class Accumulator {
		int total;
		final Map<String, Integer> types = new HashMap<>();
		final Map<String, int[]> firstPosByType = new HashMap<>();
		int[] fallbackPos;

		void add(String type, int x, int y, int z) {
			total++;
			types.merge(type, 1, Integer::sum);
			if (fallbackPos == null) {
				fallbackPos = new int[] {x, y, z};
			}
			firstPosByType.computeIfAbsent(type, k -> new int[] {x, y, z});
		}

		ChunkEntities build(String dim, ChunkPos pos) {
			Map.Entry<String, Integer> top = types.entrySet().stream()
					.max(Map.Entry.<String, Integer>comparingByValue()
							.thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
					.orElse(null);
			int[] tp = top != null ? firstPosByType.getOrDefault(top.getKey(), fallbackPos) : fallbackPos;
			if (tp == null) {
				tp = new int[] {pos.getMiddleBlockX(), 64, pos.getMiddleBlockZ()};
			}
			String topSummary = top == null ? "none" : top.getValue() + " " + shortType(top.getKey());
			return new ChunkEntities(dim, pos.x(), pos.z(), tp[0], tp[1], tp[2], total, topSummary);
		}
	}

	private ChunkInspector() {
	}

	/** Scans every loaded entity across all dimensions on the server thread. */
	public static List<ChunkEntities> scan(MinecraftServer server) {
		if (server == null) {
			return List.of();
		}
		List<ChunkEntities> result = new ArrayList<>();
		for (ServerLevel level : server.getAllLevels()) {
			String dim = level.dimension().identifier().toString();
			Map<ChunkPos, Accumulator> byChunk = new HashMap<>();
			for (Entity entity : level.getAllEntities()) {
				ChunkPos pos = entity.chunkPosition();
				String type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
				byChunk.computeIfAbsent(pos, k -> new Accumulator())
						.add(type, entity.getBlockX(), entity.getBlockY(), entity.getBlockZ());
			}
			byChunk.forEach((pos, acc) -> result.add(acc.build(dim, pos)));
		}
		result.sort(BY_COUNT_DESC);
		return List.copyOf(result);
	}

	/**
	 * Pure sorting and formatting helper returning the top {@code limit} entity-heavy chunks with exact
	 * {@code /tp} coordinates, e.g. {@code minecraft:overworld 160, 64, -320 — 184 entities (top: 92 chicken)}.
	 */
	public static List<String> topChunks(List<ChunkEntities> chunks, int limit) {
		if (chunks == null || chunks.isEmpty() || limit <= 0) {
			return List.of();
		}
		return chunks.stream()
				.sorted(BY_COUNT_DESC)
				.limit(limit)
				.map(ChunkInspector::format)
				.toList();
	}

	/** Formats a single {@link ChunkEntities} entry. */
	public static String format(ChunkEntities chunk) {
		String noun = chunk.count() == 1 ? "entity" : "entities";
		if (chunk.topType() == null || chunk.topType().isBlank()) {
			return String.format(Locale.ROOT, "%s %d, %d, %d \u2014 %d %s",
					chunk.dim(), chunk.tpX(), chunk.tpY(), chunk.tpZ(), chunk.count(), noun);
		}
		return String.format(Locale.ROOT, "%s %d, %d, %d \u2014 %d %s (top: %s)",
				chunk.dim(), chunk.tpX(), chunk.tpY(), chunk.tpZ(), chunk.count(), noun, chunk.topType());
	}

	/** Strips the {@code minecraft:} namespace from vanilla entity IDs while preserving modded namespaces. */
	public static String shortType(String typeId) {
		if (typeId == null) {
			return "unknown";
		}
		return typeId.startsWith("minecraft:") ? typeId.substring("minecraft:".length()) : typeId;
	}
}
