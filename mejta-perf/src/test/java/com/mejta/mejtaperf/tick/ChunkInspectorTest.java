package com.mejta.mejtaperf.tick;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class ChunkInspectorTest {
	@Test
	void topChunksRanksDescendingAndFormatsExactTpCoordinates() {
		List<ChunkInspector.ChunkEntities> chunks = List.of(
				new ChunkInspector.ChunkEntities("minecraft:the_nether", 1, 2, 24, 70, 40, 45, "30 zombified_piglin"),
				new ChunkInspector.ChunkEntities("minecraft:overworld", 10, -20, 160, 64, -320, 184, "92 chicken"),
				new ChunkInspector.ChunkEntities("minecraft:overworld", -3, 5, -40, 12, 88, 120, "80 zombie"),
				new ChunkInspector.ChunkEntities("minecraft:the_end", 0, 0, 4, 60, 4, 1, "1 enderman"));

		List<String> top = ChunkInspector.topChunks(chunks, 3);
		assertEquals(3, top.size());
		assertEquals("minecraft:overworld 160, 64, -320 \u2014 184 entities (top: 92 chicken)", top.get(0));
		assertEquals("minecraft:overworld -40, 12, 88 \u2014 120 entities (top: 80 zombie)", top.get(1));
		assertEquals("minecraft:the_nether 24, 70, 40 \u2014 45 entities (top: 30 zombified_piglin)", top.get(2));
	}

	@Test
	void topChunksBreaksTiesDeterministicallyAndHandlesLimits() {
		List<ChunkInspector.ChunkEntities> chunks = List.of(
				new ChunkInspector.ChunkEntities("minecraft:overworld", 2, 0, 32, 64, 0, 50, "25 cow"),
				new ChunkInspector.ChunkEntities("minecraft:overworld", 1, 0, 16, 64, 0, 50, "30 sheep"),
				new ChunkInspector.ChunkEntities("minecraft:the_end", 0, 0, 0, 64, 0, 1, "1 shulker"));

		assertTrue(ChunkInspector.topChunks(List.of(), 5).isEmpty());
		assertTrue(ChunkInspector.topChunks(null, 5).isEmpty());
		assertTrue(ChunkInspector.topChunks(chunks, 0).isEmpty());
		assertTrue(ChunkInspector.topChunks(chunks, -2).isEmpty());

		List<String> all = ChunkInspector.topChunks(chunks, 10);
		assertEquals(3, all.size());
		assertEquals("minecraft:overworld 16, 64, 0 \u2014 50 entities (top: 30 sheep)", all.get(0));
		assertEquals("minecraft:overworld 32, 64, 0 \u2014 50 entities (top: 25 cow)", all.get(1));
		assertEquals("minecraft:the_end 0, 64, 0 \u2014 1 entity (top: 1 shulker)", all.get(2));
	}

	@Test
	void formatHandlesBlankTopTypeAndShortType() {
		ChunkInspector.ChunkEntities blankTop = new ChunkInspector.ChunkEntities("minecraft:overworld", 0, 0, 8, 64, 8, 12, "");
		assertEquals("minecraft:overworld 8, 64, 8 \u2014 12 entities", ChunkInspector.format(blankTop));

		assertEquals("chicken", ChunkInspector.shortType("minecraft:chicken"));
		assertEquals("custommod:mob", ChunkInspector.shortType("custommod:mob"));
		assertEquals("unknown", ChunkInspector.shortType(null));
	}
}
