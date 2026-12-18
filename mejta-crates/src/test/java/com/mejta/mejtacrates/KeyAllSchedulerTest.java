package com.mejta.mejtacrates;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.mejta.mejtacore.api.config.Setting;

class KeyAllSchedulerTest {
	@Test
	void milestonesForStandardFiveMinuteCountdown() {
		assertEquals(List.of(300, 60, 30, 10, 5, 4, 3, 2, 1), KeyAllScheduler.milestonesForWindow(300));
		assertEquals(List.of(60, 30, 10, 5, 4, 3, 2, 1), KeyAllScheduler.milestonesForWindow(60));
		assertEquals(List.of(15, 10, 5, 4, 3, 2, 1), KeyAllScheduler.milestonesForWindow(15));
		assertEquals(List.of(3, 2, 1), KeyAllScheduler.milestonesForWindow(3));
		assertTrue(KeyAllScheduler.milestonesForWindow(0).isEmpty());
	}

	@Test
	void countdownAnnouncesEachMilestoneOnceInOrder() {
		int window = 300;
		int last = Integer.MAX_VALUE;
		List<Integer> announced = new ArrayList<>();
		for (int remaining = 310; remaining >= 0; remaining--) {
			OptionalInt next = KeyAllScheduler.nextMilestoneToAnnounce(remaining, window, last);
			if (next.isPresent()) {
				announced.add(next.getAsInt());
				last = next.getAsInt();
			}
		}
		assertEquals(List.of(300, 60, 30, 10, 5, 4, 3, 2, 1), announced);
	}

	@Test
	void lagSpikeStillAnnouncesCrossedMilestoneOnce() {
		int window = 300;
		int last = 300;
		// Jumped from 62s straight to 58s
		assertEquals(OptionalInt.of(60), KeyAllScheduler.nextMilestoneToAnnounce(58, window, last));
		// Once announced at 60, 57s does not re-announce
		assertEquals(OptionalInt.empty(), KeyAllScheduler.nextMilestoneToAnnounce(57, window, 60));
	}

	@Test
	void formatCountdownAndBroadcast() {
		assertEquals("5m", KeyAllScheduler.formatCountdown(300));
		assertEquals("1m", KeyAllScheduler.formatCountdown(60));
		assertEquals("1m 30s", KeyAllScheduler.formatCountdown(90));
		assertEquals("30s", KeyAllScheduler.formatCountdown(30));
		assertEquals("5s", KeyAllScheduler.formatCountdown(5));
		assertEquals("Key-all in 5m!", KeyAllScheduler.formatBroadcast("Key-all in {time}!", 300));
		assertEquals("Key-all in 10s!", KeyAllScheduler.formatBroadcast("", 10));
	}

	@Test
	void settingsAndPermissionsAreValid() {
		Set<String> keys = new HashSet<>();
		for (Setting<?> s : CrateSettings.SPEC.settings()) {
			assertTrue(s.isValid(s.defaultValue()), s.key());
			assertTrue(keys.add(s.key()), "duplicate " + s.key());
			assertFalse(s.description().isBlank(), s.key());
		}
		assertEquals(2, CrateSettings.SPEC.version());
		assertTrue(CrateSettings.SPEC.rawSections().containsKey(CrateSettings.CLAIMS_SECTION));
		assertTrue(CrateSettings.SPEC.migrationFrom(1).isPresent());
		assertEquals("mejtacrates.claim", CratePermissions.CLAIM.node());
		assertEquals(3, CrateSettings.claims(null).size());
		assertTrue(CrateSettings.HOLOGRAM_ENABLED.defaultValue());
		assertTrue(CrateSettings.HOLOGRAM_PARTICLES.defaultValue());
		assertTrue(CrateSettings.HOLOGRAM_FIREWORKS.defaultValue());
	}

	@Test
	void bossBarProgressAndActiveWindow() {
		assertEquals(1.0f, KeyAllScheduler.bossBarProgress(300, 300), 1e-6f);
		assertEquals(0.5f, KeyAllScheduler.bossBarProgress(150, 300), 1e-6f);
		assertEquals(1.0f / 300.0f, KeyAllScheduler.bossBarProgress(1, 300), 1e-6f);
		assertEquals(0.0f, KeyAllScheduler.bossBarProgress(0, 300), 1e-6f);
		assertEquals(0.0f, KeyAllScheduler.bossBarProgress(-5, 300), 1e-6f);
		assertEquals(0.0f, KeyAllScheduler.bossBarProgress(10, 0), 1e-6f);
		assertEquals(1.0f, KeyAllScheduler.bossBarProgress(400, 300), 1e-6f);

		assertTrue(KeyAllScheduler.isCountdownActive(300, 300));
		assertTrue(KeyAllScheduler.isCountdownActive(1, 300));
		assertFalse(KeyAllScheduler.isCountdownActive(301, 300));
		assertFalse(KeyAllScheduler.isCountdownActive(0, 300));
		assertFalse(KeyAllScheduler.isCountdownActive(10, 0));
	}
}
