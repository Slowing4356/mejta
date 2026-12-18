package com.mejta.mejtacrates;

import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;

/**
 * MejtaCrates' settings, in {@code config/mejta/mejtacrates.json} and MejtaCore's settings editor. Keys are
 * stable. The crates themselves are not settings: they are edited with {@code /crates admin} (see the README).
 */
public final class CrateSettings {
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

	public static final Setting<Boolean> CLAIM_ENABLED = Setting.bool("claim.enabled", true)
			.describedAs("Allow players with rank claim permissions to claim recurring crate keys with /crates claim");
	public static final Setting<String> CLAIM_BASIC_CRATE = Setting.string("claim.basic.crate", "example")
			.describedAs("Crate ID granted by the Basic recurring key claim");
	public static final Setting<Integer> CLAIM_BASIC_AMOUNT = Setting.integer("claim.basic.amount", 1, 0, 64)
			.describedAs("Number of keys granted by the Basic recurring key claim (0 disables this tier)");
	public static final Setting<Integer> CLAIM_BASIC_COOLDOWN_HOURS = Setting.integer("claim.basic.cooldown_hours", 168, 1, 8760)
			.describedAs("Hours between Basic recurring key claims (168 = 7 days)");
	public static final Setting<String> CLAIM_PLUS_CRATE = Setting.string("claim.plus.crate", "example")
			.describedAs("Crate ID granted by the Plus recurring key claim");
	public static final Setting<Integer> CLAIM_PLUS_AMOUNT = Setting.integer("claim.plus.amount", 2, 0, 64)
			.describedAs("Number of keys granted by the Plus recurring key claim (0 disables this tier)");
	public static final Setting<Integer> CLAIM_PLUS_COOLDOWN_HOURS = Setting.integer("claim.plus.cooldown_hours", 168, 1, 8760)
			.describedAs("Hours between Plus recurring key claims (168 = 7 days)");
	public static final Setting<String> CLAIM_NITRO_CRATE = Setting.string("claim.nitro.crate", "example")
			.describedAs("Crate ID granted by the Nitro recurring key claim");
	public static final Setting<Integer> CLAIM_NITRO_AMOUNT = Setting.integer("claim.nitro.amount", 3, 0, 64)
			.describedAs("Number of keys granted by the Nitro recurring key claim (0 disables this tier)");
	public static final Setting<Integer> CLAIM_NITRO_COOLDOWN_HOURS = Setting.integer("claim.nitro.cooldown_hours", 168, 1, 8760)
			.describedAs("Hours between Nitro recurring key claims (168 = 7 days)");
	public static final Setting<Boolean> CLAIM_PHYSICAL = Setting.bool("claim.physical", false)
			.describedAs("Give physical key items from /crates claim instead of virtual keys");

	public static final Setting<Boolean> KEYALL_ENABLED = Setting.bool("keyall.enabled", false)
			.describedAs("Automatically run scheduled key-all events for all online players");
	public static final Setting<Integer> KEYALL_INTERVAL_MINUTES = Setting.integer("keyall.interval_minutes", 120, 1, 10080)
			.describedAs("Minutes between automatic scheduled key-all events");
	public static final Setting<Integer> KEYALL_COUNTDOWN_MINUTES = Setting.integer("keyall.countdown_minutes", 5, 0, 60)
			.describedAs("Minutes of countdown broadcasts before a scheduled key-all triggers (0 = no countdown)");
	public static final Setting<String> KEYALL_CRATE = Setting.string("keyall.crate", "example")
			.describedAs("Crate ID granted during scheduled key-all events");
	public static final Setting<Integer> KEYALL_AMOUNT = Setting.integer("keyall.amount", 1, 1, 64)
			.describedAs("Number of keys granted to each online player during a scheduled key-all");
	public static final Setting<Boolean> KEYALL_PHYSICAL = Setting.bool("keyall.physical", false)
			.describedAs("Give physical key items during scheduled key-all events instead of virtual keys");
	public static final Setting<String> KEYALL_BROADCAST_MESSAGE = Setting.string("keyall.broadcast_message", "Key-all in {time}!")
			.describedAs("Broadcast format for key-all countdown reminders ({time} is replaced with the remaining time)");

	public static final ConfigSpec SPEC = ConfigSpec.builder(1)
			.add(ANIMATION, ANIMATION_TICKS, SOUNDS, OPEN_FROM_MENU, PHYSICAL_OPEN_ANYWHERE, NOTIFY_KEYS, BROADCAST_CHANCE, AUDIT_OPENINGS,
					CLAIM_ENABLED, CLAIM_BASIC_CRATE, CLAIM_BASIC_AMOUNT, CLAIM_BASIC_COOLDOWN_HOURS,
					CLAIM_PLUS_CRATE, CLAIM_PLUS_AMOUNT, CLAIM_PLUS_COOLDOWN_HOURS,
					CLAIM_NITRO_CRATE, CLAIM_NITRO_AMOUNT, CLAIM_NITRO_COOLDOWN_HOURS,
					CLAIM_PHYSICAL,
					KEYALL_ENABLED, KEYALL_INTERVAL_MINUTES, KEYALL_COUNTDOWN_MINUTES, KEYALL_CRATE, KEYALL_AMOUNT, KEYALL_PHYSICAL,
					KEYALL_BROADCAST_MESSAGE)
			.build();

	private CrateSettings() {
	}
}
