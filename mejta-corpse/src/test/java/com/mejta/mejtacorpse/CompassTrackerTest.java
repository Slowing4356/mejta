package com.mejta.mejtacorpse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import com.mejta.mejtacorpse.data.CorpseRecord;

class CompassTrackerTest {
	private static final UUID OWNER = UUID.fromString("00000000-0000-4000-8000-000000000099");

	private static CorpseRecord corpse(String id, String dim, double x, double y, double z, long created, CorpseRecord.State state) {
		return CorpseRecord.pending(id, OWNER, "Steve", created, dim, x, y, z, 0f, false, Map.of(), null).withState(state);
	}

	@Test
	void cardinalDirectionsMatchMinecraftAxes() {
		assertEquals("N", CompassTracker.cardinalDirection(0, 0, 0, -50));
		assertEquals("NE", CompassTracker.cardinalDirection(0, 0, 50, -50));
		assertEquals("E", CompassTracker.cardinalDirection(0, 0, 50, 0));
		assertEquals("SE", CompassTracker.cardinalDirection(0, 0, 50, 50));
		assertEquals("S", CompassTracker.cardinalDirection(0, 0, 0, 50));
		assertEquals("SW", CompassTracker.cardinalDirection(0, 0, -50, 50));
		assertEquals("W", CompassTracker.cardinalDirection(0, 0, -50, 0));
		assertEquals("NW", CompassTracker.cardinalDirection(0, 0, -50, -50));
		assertEquals("HERE", CompassTracker.cardinalDirection(10, -20, 10, -20));
	}

	@Test
	void distanceBlocksComputesRoundedEuclideanDistance() {
		assertEquals(0, CompassTracker.distanceBlocks(10, 64, -5, 10, 64, -5));
		assertEquals(5, CompassTracker.distanceBlocks(0, 0, 0, 3, 4, 0));
		assertEquals(141, CompassTracker.distanceBlocks(0, 64, 0, 100, 64, -100));
	}

	@Test
	void findNearestActivePrefersSameDimensionAndIgnoresPending() {
		CorpseRecord pendingCloser = corpse("a", "minecraft:overworld", 5, 64, 5, 300, CorpseRecord.State.PENDING);
		CorpseRecord far = corpse("b", "minecraft:overworld", 100, 64, 0, 200, CorpseRecord.State.ACTIVE);
		CorpseRecord near = corpse("c", "minecraft:overworld", 20, 64, 0, 100, CorpseRecord.State.ACTIVE);
		CorpseRecord nether = corpse("d", "minecraft:the_nether", 1, 64, 1, 400, CorpseRecord.State.ACTIVE);

		Optional<CorpseRecord> picked = CompassTracker.findNearestActive(
				List.of(pendingCloser, far, near, nether), "minecraft:overworld", 0, 64, 0);
		assertTrue(picked.isPresent());
		assertEquals("c", picked.get().id());

		// When player is in the End (no corpse there), falls back to the newest active corpse elsewhere
		Optional<CorpseRecord> fallback = CompassTracker.findNearestActive(
				List.of(pendingCloser, far, near, nether), "minecraft:the_end", 0, 64, 0);
		assertTrue(fallback.isPresent());
		assertEquals("d", fallback.get().id());
	}

	@Test
	void formatHudShowsDistanceAndDirectionOrDimension() {
		CorpseRecord c = corpse("abc", "minecraft:overworld", 120.7, 64.2, -45.3, 1000, CorpseRecord.State.ACTIVE);
		Component sameDim = CompassTracker.formatHud(c, "minecraft:overworld", 20.0, 64.0, 55.0);
		assertEquals("Corpse: 142m NE (X: 120, Y: 64, Z: -46)", sameDim.getString());

		Component otherDim = CompassTracker.formatHud(c, "minecraft:the_nether", 0, 64, 0);
		assertEquals("Corpse in overworld (X: 120, Y: 64, Z: -46)", otherDim.getString());
	}

	@Test
	void clickableCoordsAttachCopyToClipboardAndHoverTooltip() {
		CorpseRecord c = corpse("dead1234", "minecraft:overworld", 120.4, 64.9, -45.1, 1000, CorpseRecord.State.ACTIVE);
		assertEquals("120 64 -46", CompassTracker.copyableCoords(c));

		MutableComponent plain = CompassTracker.formatCoords(c, false);
		assertNull(plain.getStyle().getClickEvent());
		assertNull(plain.getStyle().getHoverEvent());

		MutableComponent clickable = CompassTracker.formatCoords(c, true);
		ClickEvent.CopyToClipboard copy = assertInstanceOf(ClickEvent.CopyToClipboard.class, clickable.getStyle().getClickEvent());
		assertEquals("120 64 -46", copy.value());
		HoverEvent.ShowText hover = assertInstanceOf(HoverEvent.ShowText.class, clickable.getStyle().getHoverEvent());
		assertEquals("Click to copy coordinates", hover.value().getString());

		// Describe with clickable coords + open + tp buttons includes all buttons cleanly
		MutableComponent full = CorpseManager.describe(c, true, true, true, true);
		String rendered = full.getString();
		assertTrue(rendered.contains("[Coords]"), rendered);
		assertTrue(rendered.contains("[Open]"), rendered);
		assertTrue(rendered.contains("[TP]"), rendered);

		// Describe without clickable coords has no [Coords] button
		MutableComponent standard = CorpseManager.describe(c, true, false, false, false);
		assertTrue(!standard.getString().contains("[Coords]"), standard.getString());
	}
}
