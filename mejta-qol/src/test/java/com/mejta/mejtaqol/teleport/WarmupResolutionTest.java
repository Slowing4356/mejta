package com.mejta.mejtaqol.teleport;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.OptionalDouble;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;

class WarmupResolutionTest {
	@Test
	void bypassOrDisabledDefaultAlwaysInstant() {
		assertEquals(0, Teleports.resolveWarmup(true, 3, 1, false, OptionalInt.of(5)));
		assertEquals(0, Teleports.resolveWarmup(false, 0, 1, false, OptionalInt.of(3)));
		assertEquals(0, Teleports.resolveWarmup(false, 0, 1, true, OptionalInt.empty()));
		assertEquals(0.0, Teleports.resolveWarmupSeconds(true, 3.0, 1.0, false, OptionalDouble.of(0.75)));
		assertEquals(0.0, Teleports.resolveWarmupSeconds(false, 0.0, 0.5, true, OptionalDouble.of(0.75)));
	}

	@Test
	void explicitNumericNodeOverridesShortAndDefault() {
		assertEquals(0, Teleports.resolveWarmup(false, 3, 1, true, OptionalInt.of(0)));
		assertEquals(2, Teleports.resolveWarmup(false, 5, 1, true, OptionalInt.of(2)));
		assertEquals(60, Teleports.resolveWarmup(false, 3, 1, false, OptionalInt.of(999)));
		assertEquals(0, Teleports.resolveWarmup(false, 3, 1, false, OptionalInt.of(-5)));
	}

	@Test
	void decimalSubSecondWarmupResolvesToExactTicks() {
		double resolved = Teleports.resolveWarmupSeconds(false, 3.0, 1.0, true, OptionalDouble.of(0.75));
		assertEquals(0.75, resolved, 1e-9);
		assertEquals(15, Teleports.secondsToTicks(resolved));

		assertEquals(30, Teleports.secondsToTicks(1.5));
		assertEquals(10, Teleports.secondsToTicks(0.5));
		assertEquals(0, Teleports.secondsToTicks(0.0));
		assertEquals(0, Teleports.secondsToTicks(-1.0));
	}

	@Test
	void shortPermUsedWhenNoExplicitNumericNode() {
		assertEquals(1, Teleports.resolveWarmup(false, 3, 1, true, OptionalInt.empty()));
		assertEquals(2, Teleports.resolveWarmup(false, 5, 2, true, OptionalInt.empty()));
		assertEquals(0.75, Teleports.resolveWarmupSeconds(false, 3.0, 0.75, true, OptionalDouble.empty()), 1e-9);
	}

	@Test
	void fallsBackToDefaultWarmup() {
		assertEquals(3, Teleports.resolveWarmup(false, 3, 1, false, OptionalInt.empty()));
		assertEquals(5, Teleports.resolveWarmup(false, 5, 1, false, OptionalInt.empty()));
	}

	@Test
	void formatsWarmupCountdownCleanly() {
		assertEquals("3s", Teleports.formatWarmupSeconds(3.0));
		assertEquals("1s", Teleports.formatWarmupSeconds(1.0));
		assertEquals("0.75s", Teleports.formatWarmupSeconds(0.75));
		assertEquals("1.5s", Teleports.formatWarmupSeconds(1.5));
		assertEquals("0.25s", Teleports.formatWarmupSeconds(0.25));
	}
}
