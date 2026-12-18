package com.mejta.mejtacrates;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtacrates.data.ClaimTier;

/**
 * MejtaCrates' settings, in {@code config/mejta/mejtacrates.json} and MejtaCore's settings editor. Keys are
 * stable. The crates themselves are not settings: they are edited with {@code /crates admin} (see the README).
 */
public final class CrateSettings {
	public static final String CLAIMS_SECTION = "claims";

	public static final Setting<Boolean> ANIMATION = Setting.bool("open.animation", true)
			.describedAs("Opening a crate spins its rewards in a menu before showing the prize. Off: the prize is given at once");
	public static final Setting<Integer> ANIMATION_TICKS = Setting.integer("open.animation_ticks", 80, 20, 200)
			.describedAs("How long the spin lasts, in ticks (20 = one second)");
	public static final Setting<Boolean> SOUNDS = Setting.bool("open.sounds", true)
			.describedAs("Play sounds while the rewards spin and when the prize is shown");
	public static final Setting<Boolean> OPEN_FROM_MENU = Setting.bool("open.from_menu", true)
			.describedAs("Players may open crates with their virtual keys from /crates. Off: only at a crate block");
	public static final Setting<Boolean> PHYSICAL_OPEN_ANYWHERE = Setting.bool("keys.physical_open_anywhere", true)
			.describedAs("Right-clicking a physical key opens its crate anywhere. Off: only at one of the crate's blocks");
	public static final Setting<Boolean> NOTIFY_KEYS = Setting.bool("keys.notify", true)
			.describedAs("Tell players when they receive keys");
	public static final Setting<Double> BROADCAST_CHANCE = Setting.decimal("broadcast.chance_percent", 5.0, 0.0, 100.0)
			.describedAs("Announce to everyone when a player wins a reward with this chance (in percent) or less. 0 = only rewards marked to broadcast");
	public static final Setting<Boolean> AUDIT_OPENINGS = Setting.bool("audit.openings", true)
			.describedAs("Record every opening and its prize in MejtaCore's audit log (giving and taking keys is always recorded)");

	public static final Setting<String> LIST_SORT = Setting.choice("list.sort", "tier",
			List.of("tier", "name", "alphabetical", "custom"))
			.describedAs("Order of crates in /crates and /crates admin list: tier (common, adventurer, explorer, heroic, mythic first), name, alphabetical by ID, or custom (see list.order)");
	public static final Setting<String> LIST_ORDER = Setting.string("list.order", "common,adventurer,explorer,heroic,mythic")
			.describedAs("Comma-separated crate IDs used when list.sort is custom; crates not listed follow alphabetically");

	public static final Setting<Boolean> CLAIM_ENABLED = Setting.bool("claim.enabled", true)
			.describedAs("Allow players with matching ranks or claim permissions to claim recurring crate keys with /crates claim");
	public static final Setting<Boolean> CLAIM_PHYSICAL = Setting.bool("claim.physical", false)
			.describedAs("Default delivery mode for /crates claim: give physical key items instead of virtual keys (can be overridden per claim entry)");

	public static final Setting<Boolean> KEYALL_ENABLED = Setting.bool("keyall.enabled", false)
			.describedAs("Automatically run scheduled key-all events for all online players");
	public static final Setting<Integer> KEYALL_INTERVAL_MINUTES = Setting.integer("keyall.interval_minutes", 120, 1, 10080)
			.describedAs("Minutes between automatic scheduled key-all events");
	public static final Setting<Integer> KEYALL_COUNTDOWN_MINUTES = Setting.integer("keyall.countdown_minutes", 5, 0, 60)
			.describedAs("Minutes of countdown broadcasts before a scheduled key-all triggers (0 = no countdown)");
	public static final Setting<String> KEYALL_CRATE = Setting.string("keyall.crate", "explorer")
			.describedAs("Crate ID granted during scheduled key-all events");
	public static final Setting<Integer> KEYALL_AMOUNT = Setting.integer("keyall.amount", 1, 1, 64)
			.describedAs("Number of keys granted to each online player during a scheduled key-all");
	public static final Setting<Boolean> KEYALL_PHYSICAL = Setting.bool("keyall.physical", false)
			.describedAs("Give physical key items during scheduled key-all events instead of virtual keys");
	public static final Setting<String> KEYALL_BROADCAST_MESSAGE = Setting.string("keyall.broadcast_message", "Key-all in {time}!")
			.describedAs("Broadcast format for key-all countdown reminders ({time} is replaced with the remaining time)");

	public static final Setting<Boolean> HOLOGRAM_ENABLED = Setting.bool("hologram.enabled", true)
			.describedAs("Show a floating hologram label above placed crate blocks");
	public static final Setting<Boolean> HOLOGRAM_PARTICLES = Setting.bool("hologram.particles", true)
			.describedAs("Spawn subtle floating particle rings around active crate blocks when players are nearby");
	public static final Setting<Boolean> HOLOGRAM_FIREWORKS = Setting.bool("hologram.fireworks", true)
			.describedAs("Spawn a harmless cosmetic firework burst when a player wins a crate reward");

	public static final ConfigSpec SPEC = ConfigSpec.builder(2)
			.add(ANIMATION, ANIMATION_TICKS, SOUNDS, OPEN_FROM_MENU, PHYSICAL_OPEN_ANYWHERE, NOTIFY_KEYS, BROADCAST_CHANCE, AUDIT_OPENINGS,
					LIST_SORT, LIST_ORDER,
					CLAIM_ENABLED, CLAIM_PHYSICAL,
					KEYALL_ENABLED, KEYALL_INTERVAL_MINUTES, KEYALL_COUNTDOWN_MINUTES, KEYALL_CRATE, KEYALL_AMOUNT, KEYALL_PHYSICAL,
					KEYALL_BROADCAST_MESSAGE,
					HOLOGRAM_ENABLED, HOLOGRAM_PARTICLES, HOLOGRAM_FIREWORKS)
			.rawSection(CLAIMS_SECTION, CrateSettings::defaultClaimsJson)
			.migration(1, data -> {
				data.remove("claim.basic.crate");
				data.remove("claim.basic.amount");
				data.remove("claim.basic.cooldown_hours");
				data.remove("claim.plus.crate");
				data.remove("claim.plus.amount");
				data.remove("claim.plus.cooldown_hours");
				data.remove("claim.nitro.crate");
				data.remove("claim.nitro.amount");
				data.remove("claim.nitro.cooldown_hours");
			})
			.build();

	private CrateSettings() {
	}

	/** Default {@code claims} JSON array for fresh installs and v1->v2 upgrades. */
	public static JsonElement defaultClaimsJson() {
		JsonArray array = new JsonArray();
		array.add(new ClaimTier("basic", "basic", null, "explorer", 1, 168, null).toJson());
		array.add(new ClaimTier("plus", "plus", null, "heroic", 2, 168, null).toJson());
		array.add(new ClaimTier("nitro", "nitro", null, "mythic", 3, 168, null).toJson());
		return array;
	}

	/** Reads the configured {@code claims} tiers from {@code config}, falling back to defaults if absent. */
	public static List<ClaimTier> claims(ConfigHandle config) {
		if (config == null) {
			return ClaimTier.parseList(defaultClaimsJson());
		}
		return config.raw(CLAIMS_SECTION)
				.map(ClaimTier::parseList)
				.orElseGet(() -> ClaimTier.parseList(defaultClaimsJson()));
	}
}
