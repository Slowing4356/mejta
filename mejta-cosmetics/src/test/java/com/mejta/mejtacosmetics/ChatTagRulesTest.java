package com.mejta.mejtacosmetics;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;

import com.mejta.mejtacosmetics.data.ChatTagDefinition;
import com.mejta.mejtacosmetics.data.PlayerCosmeticsData;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatTagRulesTest {
	@Test
	void defaultTagsIncludeAllFourExpectedTags() {
		List<ChatTagDefinition> defaults = ChatTagDefinition.defaultTags();
		assertEquals(4, defaults.size());
		assertEquals(new ChatTagDefinition("builder", "&#55FF55[Builder]", "mejtacosmetics.tag.builder",
				"Awarded to talented server builders"), defaults.get(0));
		assertEquals("&#FFAA00[Chef]", defaults.get(1).label());
		assertEquals("&#55FFFF[Explorer]", defaults.get(2).label());
		assertEquals("<gradient:#FF5555:#55FF55>[Holiday]</gradient>", defaults.get(3).label());
	}

	@Test
	void parseTagsSupportsCustomDefinitionsAndFallsBackWhenInvalid() {
		String raw = """
				[
				  {"id": " Builder ", "label": "&#55FF55[Builder]", "permission": "mejtacosmetics.tag.builder", "description": "Build"},
				  {"id": "", "label": "[Broken]"},
				  {"id": "custom", "label": "&#FF00FF[Custom]", "permission": "", "description": "Open to all"}
				]
				""";
		List<ChatTagDefinition> parsed = ChatTagDefinition.parseTags(JsonParser.parseString(raw));
		assertEquals(2, parsed.size());
		assertEquals("builder", parsed.get(0).id());
		assertEquals("custom", parsed.get(1).id());

		assertEquals(ChatTagDefinition.defaultTags(), ChatTagDefinition.parseTags(null));
		assertEquals(ChatTagDefinition.defaultTags(), ChatTagDefinition.parseTags(JsonParser.parseString("[]")));
	}

	@Test
	void tagUnlockSelectionAndJoinValidationEnforcePermissions() {
		List<ChatTagDefinition> tags = ChatTagDefinition.defaultTags();
		Set<String> perms = Set.of("mejtacosmetics.tag.builder", "mejtacosmetics.tag.holiday");

		// Locked tag cannot be equipped
		CosmeticsService.TagSelectionResult locked = CosmeticsService.applyTagSelection(
				PlayerCosmeticsData.EMPTY, "chef", tags, perms::contains);
		assertFalse(locked.ok());
		assertEquals("", locked.data().chatTagId());

		// Unlocked tag equips cleanly
		CosmeticsService.TagSelectionResult unlocked = CosmeticsService.applyTagSelection(
				PlayerCosmeticsData.EMPTY, "Builder", tags, perms::contains);
		assertTrue(unlocked.ok());
		assertEquals("builder", unlocked.data().chatTagId());
		assertEquals("&#55FF55[Builder]", unlocked.tag().label());

		// Join validation retains tag while permission exists, clears when lost
		assertTrue(CosmeticsService.resolveValidTag("builder", tags, perms::contains).isPresent());
		assertTrue(CosmeticsService.resolveValidTag("builder", tags, p -> false).isEmpty());
		assertTrue(CosmeticsService.resolveValidTag("missing", tags, perms::contains).isEmpty());

		// Blank clears active tag
		CosmeticsService.TagSelectionResult cleared = CosmeticsService.applyTagSelection(
				unlocked.data(), "", tags, perms::contains);
		assertTrue(cleared.ok());
		assertEquals("", cleared.data().chatTagId());

		// Tag without a permission node is unlocked for everyone
		ChatTagDefinition publicTag = new ChatTagDefinition("free", "[Free]", "", "Free tag");
		assertTrue(CosmeticsService.isTagUnlocked(publicTag, p -> false));
	}
}
