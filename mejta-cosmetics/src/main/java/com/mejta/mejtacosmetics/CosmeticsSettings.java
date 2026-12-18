package com.mejta.mejtacosmetics;

import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtacosmetics.data.ChatTagDefinition;

/**
 * MejtaCosmetics settings in {@code config/mejta/mejtacosmetics.json}.
 * Configurable chat tags live in the {@code "tags"} raw JSON section.
 */
public final class CosmeticsSettings {
	public static final String TAGS_SECTION = "tags";

	public static final Setting<Boolean> ENABLED = Setting.bool("enabled", true)
			.describedAs("Enable cosmetic chat tags and visual particle effects");
	public static final Setting<Boolean> JOIN_FIREWORK_SOUND = Setting.bool("effects.join_firework.sound", true)
			.describedAs("Play a subtle firework launch/twinkle sound on join firework bursts");
	public static final Setting<Integer> TRAIL_INTERVAL_TICKS = Setting.integer("effects.trail_interval_ticks", 2, 1, 20)
			.describedAs("Ticks between visual particle spawns for arrow and elytra trails");

	public static final ConfigSpec SPEC = ConfigSpec.builder(1)
			.add(ENABLED, JOIN_FIREWORK_SOUND, TRAIL_INTERVAL_TICKS)
			.rawSection(TAGS_SECTION, ChatTagDefinition::defaultTagsJson)
			.build();

	private CosmeticsSettings() {
	}
}
