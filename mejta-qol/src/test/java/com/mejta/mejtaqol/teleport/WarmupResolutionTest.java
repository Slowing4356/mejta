package com.mejta.mejtaqol.teleport;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.OptionalInt;

import org.junit.jupiter.api.Test;

class WarmupResolutionTest {
	@Test
	void bypassOrDisabledDefaultAlwaysInstant() {
		assertEquals(0, Teleports.resolveWarmup(true, 3, 1, false, OptionalInt.of(5)));
		assertEquals(0, Teleports.resolveWarmup(false, 0, 1, false, OptionalInt.of(3)));
		assertEquals(0, Teleports.resolveWarmup(false, 0, 1, true, OptionalInt.empty()));
	}

	@Test
	void explicitNumericNodeOverridesShortAndDefault() {
		assertEquals(0, Teleports.resolveWarmup(false, 3, 1, true, OptionalInt.of(0)));
		assertEquals(2, Teleports.resolveWarmup(false, 5, 1, true, OptionalInt.of(2)));
		assertEquals(60, Teleports.resolveWarmup(false, 3, 1, false, OptionalInt.of(999)));
		assertEquals(0, Teleports.resolveWarmup(false, 3, 1, false, OptionalInt.of(-5)));
	}

	@Test
	void shortPermUsedWhenNoExplicitNumericNode() {
		assertEquals(1, Teleports.resolveWarmup(false, 3, 1, true, OptionalInt.empty()));
		assertEquals(2, Teleports.resolveWarmup(false, 5, 2, true, OptionalInt.empty()));
	}

	@Test
	void fallsBackToDefaultWarmup() {
		assertEquals(3, Teleports.resolveWarmup(false, 3, 1, false, OptionalInt.empty()));
		assertEquals(5, Teleports.resolveWarmup(false, 5, 1, false, OptionalInt.empty()));
	}
}
