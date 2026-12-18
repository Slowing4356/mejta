package com.mejta.mejtacore.bossbar;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.network.chat.Component;
import net.minecraft.world.BossEvent;

import org.junit.jupiter.api.Test;

class BossBarsTest {
	@Test
	void managesLifecycleWithoutServer() {
		BossBars bars = BossBars.get();
		bars.removeAll();
		assertFalse(bars.isActive("test:bar"));
		bars.show(null, "test:bar", Component.literal("Event 30s"), 0.5f, BossEvent.BossBarColor.GREEN);
		assertTrue(bars.isActive("test:bar"));
		bars.remove("test:bar");
		assertFalse(bars.isActive("test:bar"));
	}
}
