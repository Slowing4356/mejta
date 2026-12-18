package com.mejta.mejtacosmetics;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.mejta.mejtacosmetics.data.ParticleStyle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParticleStyleTest {
	@Test
	void parsesArrowElytraAndDeathStylesStrictlyByCategory() {
		assertEquals(ParticleStyle.FLAME, ParticleStyle.parseArrowTrail(" flame ").orElseThrow());
		assertEquals(ParticleStyle.HEART, ParticleStyle.parseArrowTrail("HEART").orElseThrow());
		assertEquals(ParticleStyle.SPARK, ParticleStyle.parseArrowTrail("spark").orElseThrow());
		assertEquals(ParticleStyle.CHERRY, ParticleStyle.parseArrowTrail("cherry").orElseThrow());
		assertTrue(ParticleStyle.parseArrowTrail("campfire").isEmpty());
		assertTrue(ParticleStyle.parseArrowTrail("end_rod").isEmpty());
		assertTrue(ParticleStyle.parseArrowTrail("unknown").isEmpty());

		assertEquals(ParticleStyle.END_ROD, ParticleStyle.parseElytraTrail("end_rod").orElseThrow());
		assertEquals(ParticleStyle.CHERRY, ParticleStyle.parseElytraTrail("cherry").orElseThrow());
		assertTrue(ParticleStyle.parseElytraTrail("soul").isEmpty());

		assertEquals(ParticleStyle.CAMPFIRE, ParticleStyle.parseDeathBurst("campfire").orElseThrow());
		assertEquals(ParticleStyle.CHERRY, ParticleStyle.parseDeathBurst("cherry").orElseThrow());
		assertEquals(ParticleStyle.SOUL, ParticleStyle.parseDeathBurst("soul").orElseThrow());
		assertEquals(ParticleStyle.NOTE, ParticleStyle.parseDeathBurst("note").orElseThrow());
		assertTrue(ParticleStyle.parseDeathBurst("flame").isEmpty());
	}

	@Test
	void cyclesStylesAndWrapsBackToOff() {
		List<ParticleStyle> death = ParticleStyle.deathStyles();
		assertEquals(List.of(ParticleStyle.CHERRY, ParticleStyle.CAMPFIRE, ParticleStyle.SOUL, ParticleStyle.NOTE), death);

		String current = "";
		current = ParticleStyle.cycle(current, death);
		assertEquals("cherry", current);
		current = ParticleStyle.cycle(current, death);
		assertEquals("campfire", current);
		current = ParticleStyle.cycle(current, death);
		assertEquals("soul", current);
		current = ParticleStyle.cycle(current, death);
		assertEquals("note", current);
		current = ParticleStyle.cycle(current, death);
		assertEquals("", current);
	}
}
