package com.mejta.mejtasmp.afk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.network.chat.Component;

class AfkProtectionTest {
	@Test
	void formatsTabListNameAndDeduplicatesExistingAfkSuffix() {
		Component base = Component.literal("[Plus] Steve");
		Component tagged = AfkProtection.formatTabListName(base, true, true);
		assertNotNull(tagged);
		assertEquals("[Plus] Steve [AFK]", tagged.getString());

		// Already tagged (e.g. by MejtaQoL's AfkTabListMixin): do not double-tag.
		assertNull(AfkProtection.formatTabListName(tagged, true, true));

		// Disabled or not AFK: leave unchanged.
		assertNull(AfkProtection.formatTabListName(base, false, true));
		assertNull(AfkProtection.formatTabListName(base, true, false));
		assertNull(AfkProtection.formatTabListName(null, true, true));
	}

	@Test
	void autoPoseRespectsRidingSwimmingFlyingAndSleeping() {
		assertTrue(AfkProtection.canAutoPose(false, false, false, false, false, false));
		assertFalse(AfkProtection.canAutoPose(true, false, false, false, false, false));
		assertFalse(AfkProtection.canAutoPose(false, true, false, false, false, false));
		assertFalse(AfkProtection.canAutoPose(false, false, true, false, false, false));
		assertFalse(AfkProtection.canAutoPose(false, false, false, true, false, false));
		assertFalse(AfkProtection.canAutoPose(false, false, false, false, true, false));
		assertFalse(AfkProtection.canAutoPose(false, false, false, false, false, true));
	}
}
