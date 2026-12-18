package com.mejta.mejtaqol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.mejta.mejtacore.api.config.Setting;

class QolSettingsTest {
	@Test
	void everyDefaultIsValidAndKeysAreUnique() {
		Set<String> keys = new HashSet<>();
		for (Setting<?> s : QolSettings.SPEC.settings()) {
			assertTrue(s.isValid(s.defaultValue()), s.key());
			assertTrue(keys.add(s.key()), "duplicate " + s.key());
			assertFalse(s.description().isBlank(), s.key());
			assertFalse(s.isSecret(), s.key());
		}
		assertEquals(70, keys.size(), "a setting was added or removed: update the README's settings table");
		assertTrue(QolSettings.SPEC.rawSections().containsKey(QolSettings.PLAYTIME_MILESTONES_SECTION));
		assertTrue(QolSettings.SPEC.rawSections().get(QolSettings.PLAYTIME_MILESTONES_SECTION).get() instanceof JsonArray arr && arr.size() == 5);
	}

	@Test
	void validatorsRejectBadValues() {
		assertFalse(QolSettings.RTP_CENTER.isValid("middle"));
		assertTrue(QolSettings.RTP_CENTER.isValid("0,0"));
		assertFalse(QolSettings.RTP_DIMENSIONS.isValid("not a dimension"));
		assertTrue(QolSettings.HOMES_BLOCKED_DIMENSIONS.isValid("the_end, minecraft:the_nether"));
		assertFalse(QolSettings.MOTD_TEXT.isValid(""));
		assertTrue(QolSettings.FIRST_JOIN_TEXT.isValid(""));
		assertFalse(QolSettings.FIRST_JOIN_TEXT.isValid("   "));
		assertFalse(QolSettings.FIRST_JOIN_TEXT.isValid("line1\nline2"));
		assertFalse(QolSettings.AFK_KICK_MESSAGE.isValid("x".repeat(201)));
		assertTrue(QolSettings.RTP_ENABLED.isExperimental());
		assertTrue(QolSettings.WARMUP_SHORT_SECONDS.isValid(1));
		assertFalse(QolSettings.WARMUP_SHORT_SECONDS.isValid(-1));
		assertFalse(QolSettings.WARMUP_SHORT_SECONDS.isValid(61));
		assertTrue(QolSettings.WARMUP_SHORT_MILLIS.isValid(750));
		assertTrue(QolSettings.WARMUP_SHORT_MILLIS.isValid(0));
		assertFalse(QolSettings.WARMUP_SHORT_MILLIS.isValid(-1));
		assertFalse(QolSettings.WARMUP_SHORT_MILLIS.isValid(60_001));
		assertTrue(QolSettings.NICK_MAX_LENGTH.isValid(24));
		assertFalse(QolSettings.NICK_MAX_LENGTH.isValid(2));
		assertFalse(QolSettings.NICK_MAX_LENGTH.isValid(65));
		assertEquals(3, QolSettings.SPEC.version());
	}
}
