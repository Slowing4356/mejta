package com.mejta.mejtaquests.data;

import java.util.Locale;
import java.util.Optional;

import net.minecraft.ChatFormatting;

/** Difficulty tier for a quest, driving its default crate tier and coin bonus. */
public enum QuestDifficulty {
	EASY("Easy", ChatFormatting.GREEN),
	MEDIUM("Medium", ChatFormatting.GOLD),
	HARD("Hard", ChatFormatting.RED);

	private final String displayName;
	private final ChatFormatting color;

	QuestDifficulty(String displayName, ChatFormatting color) {
		this.displayName = displayName;
		this.color = color;
	}

	public String displayName() {
		return displayName;
	}

	public String badge() {
		return "[" + displayName + "]";
	}

	public ChatFormatting color() {
		return color;
	}

	public static Optional<QuestDifficulty> parse(String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		try {
			return Optional.of(valueOf(raw.trim().toUpperCase(Locale.ROOT)));
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	/**
	 * Infers a default difficulty from {@code cycle}, {@code type}, and {@code required} when an
	 * older config entry omits {@code "difficulty"}.
	 */
	public static QuestDifficulty infer(QuestCycle cycle, QuestType type, int required) {
		if (cycle == QuestCycle.WEEKLY) {
			if (type == QuestType.BIOME_EXPLORE) {
				return required >= 6 ? HARD : required >= 4 ? MEDIUM : EASY;
			}
			if (required >= 40) {
				return HARD;
			}
			return required >= 12 ? MEDIUM : EASY;
		}
		if (type == QuestType.BIOME_EXPLORE) {
			return required >= 6 ? HARD : required >= 4 ? MEDIUM : EASY;
		}
		if (required >= 64) {
			return HARD;
		}
		if (required >= 15) {
			return MEDIUM;
		}
		return EASY;
	}
}
