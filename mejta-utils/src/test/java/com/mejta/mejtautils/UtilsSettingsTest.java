package com.mejta.mejtautils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UtilsSettingsTest {
	@Test
	void invseeEditSettingsRegisteredWithDefaults() {
		assertEquals("invsee.default_edit", UtilsSettings.INVSEE_DEFAULT_EDIT.key());
		assertEquals(Boolean.TRUE, UtilsSettings.INVSEE_DEFAULT_EDIT.defaultValue());
		assertTrue(UtilsSettings.SPEC.setting("invsee.default_edit").isPresent());

		assertEquals("invsee.edit_in_staffmode", UtilsSettings.INVSEE_EDIT_IN_STAFFMODE.key());
		assertEquals(Boolean.TRUE, UtilsSettings.INVSEE_EDIT_IN_STAFFMODE.defaultValue());
		assertTrue(UtilsSettings.SPEC.setting("invsee.edit_in_staffmode").isPresent());
	}
}
