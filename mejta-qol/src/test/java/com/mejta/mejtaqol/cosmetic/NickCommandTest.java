package com.mejta.mejtaqol.cosmetic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NickCommandTest {
	@Test
	void acceptsPlainAndPermittedFormattedNames() {
		assertTrue(NickCommand.validate("MejtaPlayer", 24, false, false, false).isEmpty());
		assertTrue(NickCommand.validate("Sir_Bob-99", 24, false, false, false).isEmpty());
		assertTrue(NickCommand.validate("&aGreen_Name", 24, true, false, false).isEmpty());
		assertTrue(NickCommand.validate("&#55FFFFAquaHero", 24, true, true, false).isEmpty());
		assertTrue(NickCommand.validate("<gradient:#FF73FA:#FFD700>NitroStar</gradient>", 24, true, true, true).isEmpty());
	}

	@Test
	void rejectsUnauthorizedFormatting() {
		assertTrue(NickCommand.validate("&aGreen", 24, false, false, false).isPresent());
		assertTrue(NickCommand.validate("&#55FFFFAqua", 24, true, false, false).isPresent());
		assertTrue(NickCommand.validate("<#55FFFF>Aqua", 24, true, false, false).isPresent());
		assertTrue(NickCommand.validate("<gradient:#FF0000:#00FF00>Grad</gradient>", 24, true, true, false).isPresent());
	}

	@Test
	void validatesStrippedLengthAndForbiddenCharacters() {
		// Formatting tags don't count toward visible length
		assertTrue(NickCommand.validate("<gradient:#FF0000:#00FF00>12345</gradient>", 5, true, true, true).isEmpty());
		assertTrue(NickCommand.validate("<gradient:#FF0000:#00FF00>123456</gradient>", 5, true, true, true).isPresent());

		// Empty / control / section sign / invisible formatting-only
		assertTrue(NickCommand.validate("", 24, true, true, true).isPresent());
		assertTrue(NickCommand.validate("   ", 24, true, true, true).isPresent());
		assertTrue(NickCommand.validate("&a&l", 24, true, true, true).isPresent());
		assertTrue(NickCommand.validate("Line1\nLine2", 24, true, true, true).isPresent());
		assertTrue(NickCommand.validate("\u00A7cFake", 24, true, true, true).isPresent());
		assertTrue(NickCommand.validate("<script>", 24, true, true, true).isPresent());
	}

	@Test
	void stripFormattingRemovesTagsAndCodes() {
		assertEquals("Hero", NickCommand.stripFormatting("&a&lHero"));
		assertEquals("Spark", NickCommand.stripFormatting("<gradient:#FF0000:#00FF00>Spark</gradient>"));
		assertEquals("Ice", NickCommand.stripFormatting("&#55FFFFIce"));
		assertEquals("Fire", NickCommand.stripFormatting("<#FF5500>Fire"));
	}
}
