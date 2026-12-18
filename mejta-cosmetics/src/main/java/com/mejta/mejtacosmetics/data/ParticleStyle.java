package com.mejta.mejtacosmetics.data;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Pure metadata for visual particle styles across arrow trails, elytra trails, and death bursts.
 * Kept free of Minecraft registry classes so unit tests run cleanly without bootstrapping the game.
 */
public enum ParticleStyle {
	FLAME("flame", "Flame", true, true, false),
	HEART("heart", "Heart", true, true, false),
	SPARK("spark", "Spark", true, true, false),
	CHERRY("cherry", "Cherry Blossom", true, true, true),
	END_ROD("end_rod", "Starlight", false, true, false),
	CAMPFIRE("campfire", "Campfire Smoke", false, false, true),
	SOUL("soul", "Soul Flame", false, false, true),
	NOTE("note", "Musical Note", false, false, true);

	private final String id;
	private final String displayName;
	private final boolean arrowSupported;
	private final boolean elytraSupported;
	private final boolean deathSupported;

	ParticleStyle(String id, String displayName, boolean arrowSupported, boolean elytraSupported, boolean deathSupported) {
		this.id = id;
		this.displayName = displayName;
		this.arrowSupported = arrowSupported;
		this.elytraSupported = elytraSupported;
		this.deathSupported = deathSupported;
	}

	public String id() {
		return id;
	}

	public String displayName() {
		return displayName;
	}

	public boolean supportsArrow() {
		return arrowSupported;
	}

	public boolean supportsElytra() {
		return elytraSupported;
	}

	public boolean supportsDeath() {
		return deathSupported;
	}

	public static Optional<ParticleStyle> byId(String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		String clean = raw.trim().toLowerCase(Locale.ROOT);
		for (ParticleStyle style : values()) {
			if (style.id.equals(clean)) {
				return Optional.of(style);
			}
		}
		return Optional.empty();
	}

	public static Optional<ParticleStyle> parseArrowTrail(String raw) {
		return byId(raw).filter(ParticleStyle::supportsArrow);
	}

	public static Optional<ParticleStyle> parseElytraTrail(String raw) {
		return byId(raw).filter(ParticleStyle::supportsElytra);
	}

	public static Optional<ParticleStyle> parseDeathBurst(String raw) {
		return byId(raw).filter(ParticleStyle::supportsDeath);
	}

	public static List<ParticleStyle> arrowStyles() {
		return Arrays.stream(values()).filter(ParticleStyle::supportsArrow).toList();
	}

	public static List<ParticleStyle> elytraStyles() {
		return Arrays.stream(values()).filter(ParticleStyle::supportsElytra).toList();
	}

	public static List<ParticleStyle> deathStyles() {
		return Arrays.stream(values()).filter(ParticleStyle::supportsDeath).toList();
	}

	/** Cycles through {@code styles} and back to empty ({@code ""}) for off. */
	public static String cycle(String currentId, List<ParticleStyle> styles) {
		if (styles == null || styles.isEmpty()) {
			return "";
		}
		String clean = currentId == null ? "" : currentId.trim().toLowerCase(Locale.ROOT);
		if (clean.isEmpty()) {
			return styles.getFirst().id();
		}
		for (int i = 0; i < styles.size(); i++) {
			if (styles.get(i).id().equals(clean)) {
				return i + 1 < styles.size() ? styles.get(i + 1).id() : "";
			}
		}
		return styles.getFirst().id();
	}
}
