package com.mejta.mejtasmp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.mejta.mejtacore.api.config.Setting;

class SmpSettingsTest {
	@Test
	void defaultsAreValidAndKeysUnique() {
		Set<String> keys = new HashSet<>();
		for (Setting<?> s : SmpSettings.SPEC.settings()) {
			assertTrue(s.isValid(s.defaultValue()), s.key());
			assertTrue(keys.add(s.key()), "duplicate " + s.key());
			assertFalse(s.description().isBlank(), s.key());
			assertTrue(s.key().contains("."), "every key has a group prefix for the settings menu: " + s.key());
		}
		assertEquals(32, keys.size(), "a setting was added or removed: update the README's settings table");
		assertTrue(SmpSettings.DROPS_STACK.isExperimental(), "piles bigger than a stack are experimental");
		assertEquals(false, SmpSettings.TAB_HEADER_FOOTER_ENABLED.defaultValue());
		assertEquals("&6&lMEJTA SMP\\n&7Online: &f{online}/{max} &8| &7TPS: &a{tps}", SmpSettings.TAB_HEADER.defaultValue());
		assertEquals("&7Ping: &b{ping}ms &8| &7Rank: {rank}", SmpSettings.TAB_FOOTER.defaultValue());
		assertTrue(SmpSettings.TAB_HEADER.isValid(""));
		assertFalse(SmpSettings.TAB_HEADER.isValid("x".repeat(257)));
		assertFalse(SmpSettings.TAB_FOOTER.isValid("\u00a7aNo section sign"));
		assertEquals(true, SmpSettings.XAERO_ENABLED.defaultValue());
		assertEquals(true, SmpSettings.XAERO_DEFAULT_FAIRPLAY.defaultValue());
		assertEquals(true, SmpSettings.XP_RESPECT_OTHER_CLUMP_MODS.defaultValue());
		assertEquals(2500, SmpSettings.XP_MAX_ORB_VALUE.defaultValue());
		assertTrue(SmpSettings.XP_MAX_ORB_VALUE.isValid(1));
		assertTrue(SmpSettings.XP_MAX_ORB_VALUE.isValid(32_767));
		assertFalse(SmpSettings.XP_MAX_ORB_VALUE.isValid(0));
		assertFalse(SmpSettings.XP_MAX_ORB_VALUE.isValid(32_768));
	}
}
