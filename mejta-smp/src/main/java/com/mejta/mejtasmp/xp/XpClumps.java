package com.mejta.mejtasmp.xp;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

import org.slf4j.Logger;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ExperienceOrb;

import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtasmp.MejtaSMP;
import com.mejta.mejtasmp.SmpSettings;
import com.mejta.mejtasmp.mixin.ExperienceOrbAccessor;

/**
 * Experience orbs, like the Clumps mod: orbs near each other merge into one orb holding all their
 * experience ({@code xp.clump}), capped at {@code xp.max_orb_value}, and a player takes a touching orb
 * at once ({@code xp.instant_pickup}). Automatically yields to dedicated XP clumping mods when
 * {@code xp.respect_other_clump_mods} is enabled. Server thread only.
 */
public final class XpClumps {
	/** Parts of one orb taken in one touch, at most (vanilla orbs of equal value count their parts). */
	public static final int MAX_PARTS = 10_000;
	/** Hard vanilla storage cap: the game saves an orb's value as a signed short. */
	public static final int MAX_VALUE = Short.MAX_VALUE;
	/** Known third-party XP clumping mod IDs checked when {@code xp.respect_other_clump_mods} is on. */
	public static final List<String> OTHER_CLUMP_MODS = List.of("clumps", "xpclumps", "clumped", "getittogetherdrops");

	private static volatile boolean otherModChecked;
	private static volatile String detectedOtherMod;

	private XpClumps() {
	}

	/** Detects known third-party XP clumping mods once at startup and logs if one is present. */
	public static void init(ConfigHandle config, Logger log) {
		String mod = otherClumpMod();
		if (mod != null && log != null) {
			if (config != null && config.get(SmpSettings.XP_RESPECT_OTHER_CLUMP_MODS)) {
				log.info("Detected XP clumping mod '{}': MejtaSMP XP clumping is disabled while xp.respect_other_clump_mods is enabled", mod);
			} else {
				log.info("Detected XP clumping mod '{}': MejtaSMP XP clumping remains active because xp.respect_other_clump_mods is false", mod);
			}
		}
	}

	/** Returns the first detected third-party XP clumping mod ID, or {@code null} if none is loaded. */
	public static String otherClumpMod() {
		if (!otherModChecked) {
			detectedOtherMod = detectOtherClumpMod(FabricLoader.getInstance()::isModLoaded).orElse(null);
			otherModChecked = true;
		}
		return detectedOtherMod;
	}

	/** Pure helper for testing mod detection against an arbitrary mod-loaded predicate. */
	public static Optional<String> detectOtherClumpMod(Predicate<String> isModLoaded) {
		if (isModLoaded == null) {
			return Optional.empty();
		}
		for (String modId : OTHER_CLUMP_MODS) {
			if (isModLoaded.test(modId)) {
				return Optional.of(modId);
			}
		}
		return Optional.empty();
	}

	/** Whether MejtaSMP's XP clumping should run given settings and any detected third-party clump mod. */
	public static boolean shouldClump(boolean clumpEnabled, boolean respectOtherMods, String detectedMod) {
		if (!clumpEnabled) {
			return false;
		}
		return !(respectOtherMods && detectedMod != null && !detectedMod.isEmpty());
	}

	/** Clamps a configured max orb value into {@code [1, MAX_VALUE]}. */
	public static int clampMaxOrbValue(int configured) {
		return Math.max(1, Math.min(configured, MAX_VALUE));
	}

	/** Whether two orbs with values {@code currentWorth} and {@code otherWorth} may merge within {@code maxOrbValue}. */
	public static boolean canMerge(long currentWorth, long otherWorth, int maxOrbValue) {
		if (currentWorth <= 0 || otherWorth <= 0) {
			return false;
		}
		int cap = clampMaxOrbValue(maxOrbValue);
		return currentWorth + otherWorth <= cap;
	}

	public static boolean instant() {
		ConfigHandle config = MejtaSMP.configOrNull();
		return config != null && config.get(SmpSettings.XP_INSTANT);
	}

	/** Replaces vanilla's merge scan for {@code self}. Returns false for vanilla's rule (or another clump mod). */
	public static boolean clump(ExperienceOrb self) {
		ConfigHandle config = MejtaSMP.configOrNull();
		if (config == null || !(self.level() instanceof ServerLevel level) || self.isRemoved()) {
			return false;
		}
		if (!shouldClump(config.get(SmpSettings.XP_CLUMP), config.get(SmpSettings.XP_RESPECT_OTHER_CLUMP_MODS), otherClumpMod())) {
			return false;
		}
		int maxOrb = clampMaxOrbValue(config.get(SmpSettings.XP_MAX_ORB_VALUE));
		if (worth(self) >= maxOrb) {
			return true;
		}
		ExperienceOrbAccessor into = (ExperienceOrbAccessor) self;
		for (ExperienceOrb other : level.getEntitiesOfClass(ExperienceOrb.class,
				self.getBoundingBox().inflate(config.get(SmpSettings.XP_CLUMP_RADIUS)), o -> o != self && !o.isRemoved())) {
			long current = worth(self);
			if (current >= maxOrb) {
				break;
			}
			long added = worth(other);
			if (!canMerge(current, added, maxOrb)) {
				continue;
			}
			ExperienceOrbAccessor from = (ExperienceOrbAccessor) other;
			into.mejtasmp$setAge(Math.min(into.mejtasmp$age(), from.mejtasmp$age()));
			other.discard();
			into.mejtasmp$setValue((int) (current + added));
			into.mejtasmp$setCount(1);
		}
		return true;
	}

	/** All the experience in an orb: its value times its parts. */
	static long worth(ExperienceOrb orb) {
		return (long) orb.getValue() * ((ExperienceOrbAccessor) orb).mejtasmp$count();
	}
}
