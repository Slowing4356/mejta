package com.mejta.mejtasmp.world;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RestartCountdownTest {
	@Test
	void formatsDurationsAndTitles() {
		assertEquals("00:00", RestartCountdown.formatDuration(0));
		assertEquals("00:00", RestartCountdown.formatDuration(-5));
		assertEquals("00:05", RestartCountdown.formatDuration(5));
		assertEquals("01:30", RestartCountdown.formatDuration(90));
		assertEquals("01:01:01", RestartCountdown.formatDuration(3661));

		assertEquals("Server restarting in 01:30 \u2014 Applying updates",
				RestartCountdown.formatTitle(90, "Applying updates"));
		assertEquals("Server restarting in 01:30 \u2014 Applying updates",
				RestartCountdown.formatTitle(90, "  Applying updates  "));
		assertEquals("Server restarting in 00:45",
				RestartCountdown.formatTitle(45, ""));
		assertEquals("Server restarting in 00:45",
				RestartCountdown.formatTitle(45, null));
	}

	@Test
	void clampsBossBarProgress() {
		assertEquals(1.0f, RestartCountdown.progress(90, 90), 1e-6f);
		assertEquals(0.5f, RestartCountdown.progress(45, 90), 1e-6f);
		assertEquals(0.0f, RestartCountdown.progress(0, 90), 1e-6f);
		assertEquals(1.0f, RestartCountdown.progress(120, 90), 1e-6f);
		assertEquals(0.0f, RestartCountdown.progress(10, 0), 1e-6f);
	}
}
