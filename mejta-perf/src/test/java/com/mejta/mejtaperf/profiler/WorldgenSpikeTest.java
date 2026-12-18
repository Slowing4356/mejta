package com.mejta.mejtaperf.profiler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.mejta.mejtaperf.PerfSettings;

class WorldgenSpikeTest {
	private static final String[] TICK_BASE = {
			StackSampler.IN_TICK,
			"java.lang.Thread.run",
			"net.minecraft.server.MinecraftServer.runServer",
			"net.minecraft.server.MinecraftServer.tickServer"
	};

	private static String[] concat(String[] base, String... more) {
		String[] all = new String[base.length + more.length];
		System.arraycopy(base, 0, all, 0, base.length);
		System.arraycopy(more, 0, all, base.length, more.length);
		return all;
	}

	@Test
	void attributionRecognizesChunksmithAndUnloadedActivityPackagesAndMixins() {
		Attribution attribution = new Attribution(cls -> cls.startsWith("net.minecraft.") ? "minecraft" : null, Set.of("minecraft"));

		assertEquals("chunksmith", attribution.ownerOfFrame("com.chunksmith.worldgen.PreGenerator.step"));
		assertEquals("chunksmith", attribution.ownerOfFrame("net.example.chunksmith.Task.run"));
		assertEquals("chunksmith", attribution.ownerOfFrame("net.minecraft.server.level.ServerLevel.handler$abc123$chunksmith$onTick"));

		assertEquals("unloadedactivity", attribution.ownerOfFrame("com.unloadedactivity.ChunkSimulator.simulate"));
		assertEquals("unloadedactivity", attribution.ownerOfFrame("io.github.unloaded_activity.TickCatchup.run"));
		assertEquals("unloadedactivity", attribution.ownerOfFrame("net.minecraft.world.level.chunk.LevelChunk.handler$xyz000$unloadedactivity$onLoad"));

		Attribution aliased = new Attribution(cls -> cls.startsWith("org.ua.") ? "unloaded-activity" : null, Set.of());
		assertEquals("unloadedactivity", aliased.ownerOfFrame("org.ua.Sim.tick"));
	}

	@Test
	void detectsChunksmithSpikeAtTwentyFivePercentThreshold() {
		assertTrue(Attribution.detectWorldgenSpike(Map.of("minecraft", 76L, "chunksmith", 24L), 100L).isEmpty(),
				"24% is below the 25% threshold");

		Optional<Attribution.WorldgenSpike> atThreshold = Attribution.detectWorldgenSpike(Map.of("minecraft", 75L, "chunksmith", 25L), 100L);
		assertTrue(atThreshold.isPresent(), "25% triggers spike warning");
		assertEquals(25L, atThreshold.get().chunksmithSamples());
		assertEquals(0.25, atThreshold.get().chunksmithShare(), 1e-9);
		assertTrue(atThreshold.get().message().contains("chunksmith 25.0%"));
		assertTrue(atThreshold.get().message().contains("Pause or throttle"));
	}

	@Test
	void detectsUnloadedActivitySpikeInProfileReportIgnoringIdleSamples() {
		CallTree tree = new CallTree();
		for (int i = 0; i < 60; i++) {
			tree.add(concat(TICK_BASE, "net.minecraft.world.entity.Entity.tick"));
		}
		for (int i = 0; i < 40; i++) {
			tree.add(concat(TICK_BASE, "com.unloadedactivity.ChunkCatchup.tickChunk", "net.minecraft.world.level.Level.tickBlockEntities"));
		}
		for (int i = 0; i < 200; i++) {
			tree.add(new String[] {
					StackSampler.BETWEEN_TICKS,
					"java.lang.Thread.run",
					"net.minecraft.server.MinecraftServer.waitUntilNextTick",
					"net.minecraft.util.thread.BlockableEventLoop.managedBlock",
					"net.minecraft.server.MinecraftServer.waitForTasks",
					"java.util.concurrent.locks.LockSupport.parkNanos"
			});
		}

		Attribution attribution = new Attribution(cls -> cls.startsWith("net.minecraft.") ? "minecraft" : null, Set.of("minecraft"));
		ProfileReport report = new ProfileReport(tree, attribution);
		assertEquals(100L, report.summary().busy());
		assertEquals(40L, report.summary().byMod().get("unloadedactivity"));

		Optional<Attribution.WorldgenSpike> spike = Attribution.detectWorldgenSpike(report.summary());
		assertTrue(spike.isPresent());
		assertEquals(0.40, spike.get().unloadedActivityShare(), 1e-9);
		assertTrue(spike.get().message().contains("unloadedactivity 40.0%"));

		String rendered = report.render(new ProfileReport.Info("2026-12-18T19:00:00Z (lag alert)", "time limit reached", 30.0, 10, "600 ticks", ""));
		assertTrue(rendered.contains("Warning:   " + spike.get().message()));
	}

	@Test
	void alwaysOnWatchdogDefaultsAreConfiguredOutOfTheBox() {
		assertEquals(45, PerfSettings.ALERT_MSPT.defaultValue());
		assertEquals(15, PerfSettings.ALERT_SUSTAIN.defaultValue());
		assertTrue(PerfSettings.ALERT_PROFILE.defaultValue());
		assertFalse(PerfSettings.ALERT_PROFILE.isExperimental());
		assertTrue(PerfSettings.WATCHDOG_WARN_WORLDGEN_SPIKES.defaultValue());
		assertEquals(5, PerfSettings.WATCHDOG_CHUNK_TOP_LIMIT.defaultValue());
		assertEquals(1, PerfSettings.WATCHDOG_CHUNK_TOP_LIMIT.min().intValue());
		assertEquals(15, PerfSettings.WATCHDOG_CHUNK_TOP_LIMIT.max().intValue());
	}
}
