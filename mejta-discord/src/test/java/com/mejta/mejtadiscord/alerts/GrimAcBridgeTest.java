package com.mejta.mejtadiscord.alerts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

class GrimAcBridgeTest {
	private static final Logger LOG = LoggerFactory.getLogger("GrimAcBridgeTest");

	record Sent(String webhook, JsonObject payload, boolean important) {
	}

	@Test
	void filtersMinVlEnforcesCooldownAndBuildsEmbed() {
		AtomicLong now = new AtomicLong(100_000L);
		AtomicReference<GrimAcBridge.Config> cfg = new AtomicReference<>(
				new GrimAcBridge.Config(true, "alerts", 3, 5, "Mejta", ""));
		List<Sent> sent = new CopyOnWriteArrayList<>();
		GrimAcBridge bridge = new GrimAcBridge(cfg::get, (wh, payload, imp) -> {
			sent.add(new Sent(wh, payload, imp));
			return true;
		}, null, now::get, LOG, null);

		UUID uuid = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

		// Below min_vl (3) -> filtered
		assertFalse(bridge.onViolation(uuid, "Cheater", "Simulation", 2.0, 40, 19.9, "offset=0.05"));
		assertEquals(0, sent.size());

		// Meets min_vl -> sent
		assertTrue(bridge.onViolation(uuid, "Cheater", "Simulation", 4.0, 42, 19.8, "offset=0.14"));
		assertEquals(1, sent.size());
		Sent first = sent.get(0);
		assertEquals("alerts", first.webhook());
		assertFalse(first.important());
		JsonObject embed = first.payload().getAsJsonArray("embeds").get(0).getAsJsonObject();
		assertEquals("https://mc-heads.net/avatar/" + uuid + "/64",
				embed.getAsJsonObject("thumbnail").get("url").getAsString());
		JsonArray fields = embed.getAsJsonArray("fields");
		assertEquals(6, fields.size());
		assertEquals("Cheater", fields.get(0).getAsJsonObject().get("value").getAsString());
		assertEquals("Simulation", fields.get(1).getAsJsonObject().get("value").getAsString());
		assertEquals("4", fields.get(2).getAsJsonObject().get("value").getAsString());
		assertEquals("42 ms", fields.get(3).getAsJsonObject().get("value").getAsString());
		assertEquals("19.8", fields.get(4).getAsJsonObject().get("value").getAsString());

		// Same player + same check within 5s cooldown -> suppressed
		now.addAndGet(3_000L);
		assertFalse(bridge.onViolation(uuid, "Cheater", "Simulation", 6.0, 42, 19.8, "offset=0.2"));

		// Different check on same player -> allowed immediately
		assertTrue(bridge.onViolation(uuid, "Cheater", "Reach", 12.0, 42, 19.8, "dist=3.4"));
		assertEquals(2, sent.size());
		assertTrue(sent.get(1).important(), "VL >= 10 marked important");

		// After cooldown expires -> original check allowed again
		now.addAndGet(3_000L);
		assertTrue(bridge.onViolation(uuid, "Cheater", "Simulation", 8.0, 42, 19.7, ""));
		assertEquals(3, sent.size());

		// Disabled config -> ignored
		cfg.set(new GrimAcBridge.Config(false, "alerts", 1, 0, "Mejta", ""));
		assertFalse(bridge.onViolation(uuid, "Cheater", "Reach", 20.0, 42, 19.7, ""));
	}

	@Test
	void tryHookIsSafeWhenGrimAcIsAbsent() {
		GrimAcBridge bridge = new GrimAcBridge(
				() -> new GrimAcBridge.Config(true, "alerts", 1, 3, "Mejta", ""),
				(wh, p, imp) -> true, null, System::currentTimeMillis, LOG, null);
		assertFalse(bridge.tryHook());
		assertFalse(bridge.isHooked());
	}
}
