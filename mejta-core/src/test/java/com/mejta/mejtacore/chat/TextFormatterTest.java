package com.mejta.mejtacore.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import org.junit.jupiter.api.Test;

import com.mejta.mejtacore.api.chat.TextFormatter;

class TextFormatterTest {
	@Test
	void legacyHexAndGradientRespectPermissionFlags() {
		String raw = "&aHi &#FF00AAHex <gradient:#FF0000:#0000FF>Grad</gradient>";

		// None allowed: stays literal
		assertEquals(raw, TextFormatter.format(raw, false, false, false).getString());

		// Full formatting: tags stripped, visible text preserved
		MutableComponent full = TextFormatter.format(raw, true, true, true);
		assertEquals("Hi Hex Grad", full.getString());
		assertEquals(2, full.getSiblings().size());
		assertEquals(4, full.getSiblings().get(1).getSiblings().size());

		// Color only: hex and gradient stay literal
		String colorOnly = TextFormatter.format("&aHi &#FF00AAHex", true, false, false).getString();
		assertEquals("Hi &#FF00AAHex", colorOnly);
	}

	@Test
	void hexParserAndPlaytimeFormatter() {
		assertEquals(0xFF73FA, TextFormatter.parseHexColor("#FF73FA"));
		assertEquals(0x00FF00, TextFormatter.parseHexColor("00ff00"));
		assertEquals(-1, TextFormatter.parseHexColor("nothex"));

		assertEquals("0m", TextFormatter.formatPlaytime(0));
		assertEquals("45m", TextFormatter.formatPlaytime(45 * 60 * 20L));
		assertEquals("2h 5m", TextFormatter.formatPlaytime((2 * 60 + 5) * 60 * 20L));
	}

	@Test
	void templateRendersPlaceholdersOnce() {
		MutableComponent rendered = ChatManager.renderTemplate(
				"{prefix}{name}&7: &f{message}",
				Component.literal("[Nitro] "),
				Component.literal("Steve"),
				Component.literal("{prefix} literal"));
		assertEquals("[Nitro] Steve: {prefix} literal", rendered.getString());

		MutableComponent withExplicitTag = ChatManager.renderTemplate(
				"{prefix}{tag}{name}&7: &f{message}",
				Component.literal("[VIP] "),
				Component.literal("[Builder] "),
				Component.literal("Alex"),
				Component.literal("hi"));
		assertEquals("[VIP] [Builder] Alex: hi", withExplicitTag.getString());

		// Existing templates without {tag} still display the tag automatically before {name}
		MutableComponent legacyTemplate = ChatManager.renderTemplate(
				"{prefix}{name}&7: &f{message}",
				Component.literal("[VIP] "),
				Component.literal("[Chef] "),
				Component.literal("Alex"),
				Component.literal("hi"));
		assertEquals("[VIP] [Chef] Alex: hi", legacyTemplate.getString());
	}
}
