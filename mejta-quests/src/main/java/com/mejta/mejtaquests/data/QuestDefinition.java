package com.mejta.mejtaquests.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Immutable definition of one quest in the configurable pool ({@code config/mejta/mejtaquests.json}).
 *
 * <p>Targets are matched against registry IDs (blocks, biomes, items, or entity types) without requiring any
 * optional content mod at compile time. Supported patterns:
 * <ul>
 *   <li>Exact ID: {@code minecraft:deepslate_diamond_ore}, {@code regions_unexplored:redwoods}</li>
 *   <li>Glob wildcards with {@code *}: {@code regions_unexplored:*}, {@code farmersdelight:*}, {@code *_ore}</li>
 *   <li>Convenience aliases: {@code any} / {@code *}, {@code any_regions_unexplored}, {@code any_farmers_delight}</li>
 *   <li>Unqualified keyword (no {@code :} or {@code *}): matches the path part (e.g. {@code diamond_ore} matches
 *       both {@code minecraft:diamond_ore} and {@code minecraft:deepslate_diamond_ore})</li>
 * </ul>
 */
public record QuestDefinition(
		String id,
		String title,
		String description,
		QuestCycle cycle,
		QuestType type,
		List<String> targets,
		int required,
		String icon,
		String rewardLabel,
		String rewardCommand,
		String fallbackItem,
		int fallbackCount,
		String rewardCrate,
		int rewardAmount,
		QuestDifficulty difficulty,
		String requires,
		String finaleRewardLabel,
		String finaleRewardCommand,
		String finaleRewardCrate,
		int finaleRewardAmount) {

	public static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9_.-]{0,63}");

	public QuestDefinition(
			String id,
			String title,
			String description,
			QuestCycle cycle,
			QuestType type,
			List<String> targets,
			int required,
			String icon,
			String rewardLabel,
			String rewardCommand,
			String fallbackItem,
			int fallbackCount) {
		this(id, title, description, cycle, type, targets, required, icon, rewardLabel,
				rewardCommand, fallbackItem, fallbackCount, "", 1, null, "", "", "", "", 1);
	}

	public QuestDefinition(
			String id,
			String title,
			String description,
			QuestCycle cycle,
			QuestType type,
			List<String> targets,
			int required,
			String icon,
			String rewardLabel,
			String rewardCommand,
			String fallbackItem,
			int fallbackCount,
			String rewardCrate,
			int rewardAmount) {
		this(id, title, description, cycle, type, targets, required, icon, rewardLabel,
				rewardCommand, fallbackItem, fallbackCount, rewardCrate, rewardAmount, null, "", "", "", "", 1);
	}

	public QuestDefinition(
			String id,
			String title,
			String description,
			QuestCycle cycle,
			QuestType type,
			List<String> targets,
			int required,
			String icon,
			String rewardLabel,
			String rewardCommand,
			String fallbackItem,
			int fallbackCount,
			String rewardCrate,
			int rewardAmount,
			QuestDifficulty difficulty) {
		this(id, title, description, cycle, type, targets, required, icon, rewardLabel,
				rewardCommand, fallbackItem, fallbackCount, rewardCrate, rewardAmount, difficulty, "", "", "", "", 1);
	}

	public QuestDefinition {
		Objects.requireNonNull(id, "id");
		id = id.trim().toLowerCase(Locale.ROOT);
		if (!ID_PATTERN.matcher(id).matches()) {
			throw new IllegalArgumentException("Invalid quest id: " + id);
		}
		title = title == null || title.isBlank() ? id : title.trim();
		description = description == null ? "" : description.trim();
		Objects.requireNonNull(cycle, "cycle");
		Objects.requireNonNull(type, "type");
		targets = targets == null ? List.of() : targets.stream()
				.filter(Objects::nonNull)
				.map(s -> s.trim().toLowerCase(Locale.ROOT))
				.filter(s -> !s.isEmpty())
				.distinct()
				.toList();
		if (targets.isEmpty()) {
			throw new IllegalArgumentException("Quest '" + id + "' must have at least one target");
		}
		if (required < 1) {
			throw new IllegalArgumentException("Quest '" + id + "' required count must be >= 1");
		}
		icon = icon == null || icon.isBlank() ? defaultIconFor(type) : icon.trim().toLowerCase(Locale.ROOT);
		rewardCommand = stripLeadingSlash(rewardCommand == null ? "" : rewardCommand);
		rewardLabel = rewardLabel == null || rewardLabel.isBlank() ? defaultRewardLabel(cycle) : rewardLabel.trim();
		fallbackItem = fallbackItem == null ? "" : fallbackItem.trim().toLowerCase(Locale.ROOT);
		fallbackCount = Math.max(0, Math.min(fallbackCount, 64));
		rewardCrate = rewardCrate == null ? "" : rewardCrate.trim().toLowerCase(Locale.ROOT);
		rewardAmount = Math.max(1, Math.min(rewardAmount, 64));
		difficulty = difficulty == null ? QuestDifficulty.infer(cycle, type, required) : difficulty;
		requires = requires == null ? "" : requires.trim().toLowerCase(Locale.ROOT);
		if (!requires.isEmpty() && !ID_PATTERN.matcher(requires).matches()) {
			throw new IllegalArgumentException("Invalid prerequisite id: " + requires);
		}
		finaleRewardCommand = stripLeadingSlash(finaleRewardCommand == null ? "" : finaleRewardCommand);
		finaleRewardCrate = finaleRewardCrate == null ? "" : finaleRewardCrate.trim().toLowerCase(Locale.ROOT);
		finaleRewardAmount = Math.max(1, Math.min(finaleRewardAmount, 64));
		boolean hasFinale = !finaleRewardCommand.isEmpty() || !finaleRewardCrate.isEmpty();
		finaleRewardLabel = finaleRewardLabel == null || finaleRewardLabel.isBlank()
				? (hasFinale ? "Finale Reward" : "") : finaleRewardLabel.trim();
	}

	public boolean hasRequires() {
		return !requires.isEmpty();
	}

	public boolean hasFinaleReward() {
		return !finaleRewardCommand.isEmpty() || !finaleRewardCrate.isEmpty();
	}

	public boolean hasFinaleRewardCrate() {
		return !finaleRewardCrate.isEmpty();
	}

	/** Formats a chain finale command for {@code playerName}; a crate amount wins over the command. */
	public String formatFinaleCommand(String playerName, String playerUuid) {
		if (hasFinaleRewardCrate()) {
			return "crates give " + playerName + " " + finaleRewardCrate + " " + finaleRewardAmount;
		}
		if (finaleRewardCommand.isEmpty()) {
			return "";
		}
		return stripLeadingSlash(finaleRewardCommand
				.replace("{player}", playerName)
				.replace("{uuid}", playerUuid)
				.replace("{quest}", id)
				.replace("{title}", title));
	}

	/** Whether a registry ID (e.g. {@code regions_unexplored:redwoods} or {@code farmersdelight:beef_stew}) matches this quest. */
	public boolean matchesTarget(String candidateId) {
		if (candidateId == null || candidateId.isBlank()) {
			return false;
		}
		String normalized = candidateId.trim().toLowerCase(Locale.ROOT);
		for (String pattern : targets) {
			if (matchesPattern(pattern, normalized)) {
				return true;
			}
		}
		return false;
	}

	/** Formats the reward command for a specific player and quest, stripping any leading slash. */
	public String formatRewardCommand(String playerName, String playerUuid) {
		if (hasRewardCrate()) {
			return "crates give " + playerName + " " + rewardCrate + " " + rewardAmount;
		}
		if (rewardCommand.isEmpty()) {
			return "";
		}
		return stripLeadingSlash(rewardCommand
				.replace("{player}", playerName)
				.replace("{uuid}", playerUuid)
				.replace("{quest}", id)
				.replace("{title}", title));
	}

	/** Whether this quest declares a native {@code reward_crate} ID. */
	public boolean hasRewardCrate() {
		return !rewardCrate.isEmpty();
	}

	/** Whether this quest's primary reward targets MejtaCrates ({@code reward_crate}, blank default tier crate, or {@code crates ...}). */
	public boolean targetsMejtaCrates() {
		if (hasRewardCrate() || rewardCommand.isEmpty()) {
			return true;
		}
		String lower = rewardCommand.toLowerCase(Locale.ROOT);
		return lower.startsWith("crates ") || lower.startsWith("mejtaadmin mejtacrates ");
	}

	/**
	 * Returns the MejtaCrates crate ID referenced by this quest (either from {@code reward_crate} or parsed
	 * from {@code crates give <player> <crateId> ...} / {@code mejtaadmin mejtacrates give <player> <crateId> ...}).
	 */
	public Optional<String> referencedCrateId() {
		if (hasRewardCrate()) {
			return Optional.of(rewardCrate);
		}
		if (rewardCommand.isEmpty()) {
			return Optional.empty();
		}
		String[] tokens = rewardCommand.trim().split("\\s+");
		if (tokens.length >= 4
				&& tokens[0].equalsIgnoreCase("crates")
				&& tokens[1].equalsIgnoreCase("give")) {
			String candidate = tokens[3].trim().toLowerCase(Locale.ROOT);
			if (!candidate.isEmpty() && !candidate.contains("{")) {
				return Optional.of(candidate);
			}
		} else if (tokens.length >= 5
				&& tokens[0].equalsIgnoreCase("mejtaadmin")
				&& tokens[1].equalsIgnoreCase("mejtacrates")
				&& tokens[2].equalsIgnoreCase("give")) {
			String candidate = tokens[4].trim().toLowerCase(Locale.ROOT);
			if (!candidate.isEmpty() && !candidate.contains("{")) {
				return Optional.of(candidate);
			}
		}
		return Optional.empty();
	}

	public boolean hasFallbackItem() {
		return !fallbackItem.isEmpty() && fallbackCount > 0;
	}

	public JsonObject toJson() {
		JsonObject obj = new JsonObject();
		obj.addProperty("id", id);
		obj.addProperty("title", title);
		obj.addProperty("description", description);
		obj.addProperty("cycle", cycle.name());
		obj.addProperty("difficulty", difficulty.name());
		obj.addProperty("type", type.name());
		JsonArray arr = new JsonArray();
		for (String target : targets) {
			arr.add(target);
		}
		obj.add("targets", arr);
		obj.addProperty("required", required);
		obj.addProperty("icon", icon);
		obj.addProperty("reward_label", rewardLabel);
		if (hasRewardCrate()) {
			obj.addProperty("reward_crate", rewardCrate);
			obj.addProperty("reward_amount", rewardAmount);
		}
		obj.addProperty("reward_command", rewardCommand);
		if (hasFallbackItem()) {
			obj.addProperty("fallback_item", fallbackItem);
			obj.addProperty("fallback_count", fallbackCount);
		}
		if (hasRequires()) {
			obj.addProperty("requires", requires);
		}
		if (hasFinaleReward()) {
			if (!finaleRewardLabel.isEmpty()) {
				obj.addProperty("finale_reward_label", finaleRewardLabel);
			}
			if (hasFinaleRewardCrate()) {
				obj.addProperty("finale_reward_crate", finaleRewardCrate);
				obj.addProperty("finale_reward_amount", finaleRewardAmount);
			}
			if (!finaleRewardCommand.isEmpty()) {
				obj.addProperty("finale_reward_command", finaleRewardCommand);
			}
		}
		return obj;
	}

	public static Optional<QuestDefinition> fromJson(JsonObject obj) {
		if (obj == null) {
			return Optional.empty();
		}
		try {
			String id = str(obj, "id");
			String title = str(obj, "title");
			String description = str(obj, "description");
			Optional<QuestCycle> cycle = QuestCycle.parse(str(obj, "cycle"));
			Optional<QuestType> type = QuestType.parse(str(obj, "type"));
			if (id.isEmpty() || cycle.isEmpty() || type.isEmpty()) {
				return Optional.empty();
			}
			List<String> targets = new ArrayList<>();
			if (obj.has("targets") && obj.get("targets").isJsonArray()) {
				for (JsonElement el : obj.getAsJsonArray("targets")) {
					if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
						targets.add(el.getAsString());
					}
				}
			} else if (obj.has("target") && obj.get("target").isJsonPrimitive()) {
				targets.add(obj.get("target").getAsString());
			}
			int required = obj.has("required") && obj.get("required").isJsonPrimitive() ? obj.get("required").getAsInt() : 1;
			String icon = str(obj, "icon");
			String rewardLabel = str(obj, "reward_label");
			String rewardCommand = str(obj, "reward_command");
			String fallbackItem = str(obj, "fallback_item");
			int fallbackCount = obj.has("fallback_count") && obj.get("fallback_count").isJsonPrimitive()
					? obj.get("fallback_count").getAsInt() : 0;
			String rewardCrate = str(obj, "reward_crate");
			int rewardAmount = obj.has("reward_amount") && obj.get("reward_amount").isJsonPrimitive()
					? obj.get("reward_amount").getAsInt() : 1;
			QuestDifficulty difficulty = QuestDifficulty.parse(str(obj, "difficulty"))
					.orElseGet(() -> QuestDifficulty.infer(cycle.get(), type.get(), required));
			String requires = str(obj, "requires");
			String finaleLabel = str(obj, "finale_reward_label");
			String finaleCommand = str(obj, "finale_reward_command");
			String finaleCrate = str(obj, "finale_reward_crate");
			int finaleAmount = obj.has("finale_reward_amount") && obj.get("finale_reward_amount").isJsonPrimitive()
					? obj.get("finale_reward_amount").getAsInt() : 1;
			return Optional.of(new QuestDefinition(id, title, description, cycle.get(), type.get(),
					targets, required, icon, rewardLabel, rewardCommand, fallbackItem, fallbackCount,
					rewardCrate, rewardAmount, difficulty, requires, finaleLabel, finaleCommand, finaleCrate, finaleAmount));
		} catch (RuntimeException e) {
			return Optional.empty();
		}
	}

	public static boolean matchesPattern(String pattern, String normalizedId) {
		if (pattern == null || pattern.isEmpty() || normalizedId == null || normalizedId.isEmpty()) {
			return false;
		}
		String p = pattern.trim().toLowerCase(Locale.ROOT);
		if (p.equals("*") || p.equals("any")) {
			return true;
		}
		if (p.equals("any_regions_unexplored")) {
			return normalizedId.startsWith("regions_unexplored:");
		}
		if (p.equals("any_farmers_delight")) {
			return normalizedId.startsWith("farmersdelight:");
		}
		if (p.equals("any_mcw_holidays")) {
			return normalizedId.startsWith("mcwholidays:");
		}
		if (p.equals("any_streams_reflowing")) {
			return normalizedId.startsWith("streams_reflowing:");
		}
		if (p.contains("*")) {
			return matchesGlob(p, normalizedId);
		}
		if (p.contains(":")) {
			return normalizedId.equals(p);
		}
		int colon = normalizedId.indexOf(':');
		String path = colon >= 0 ? normalizedId.substring(colon + 1) : normalizedId;
		return path.equals(p) || path.contains(p);
	}

	private static boolean matchesGlob(String glob, String text) {
		String[] parts = glob.split("\\*", -1);
		int pos = 0;
		for (int i = 0; i < parts.length; i++) {
			String part = parts[i];
			if (part.isEmpty()) {
				continue;
			}
			if (i == 0 && !glob.startsWith("*")) {
				if (!text.startsWith(part)) {
					return false;
				}
				pos = part.length();
			} else if (i == parts.length - 1 && !glob.endsWith("*")) {
				return text.length() - pos >= part.length() && text.endsWith(part);
			} else {
				int found = text.indexOf(part, pos);
				if (found < 0) {
					return false;
				}
				pos = found + part.length();
			}
		}
		return true;
	}

	private static String stripLeadingSlash(String cmd) {
		String trimmed = cmd.trim();
		while (trimmed.startsWith("/")) {
			trimmed = trimmed.substring(1).trim();
		}
		return trimmed;
	}

	private static String defaultIconFor(QuestType type) {
		return switch (type) {
			case MINING -> "minecraft:iron_pickaxe";
			case BIOME_EXPLORE -> "minecraft:compass";
			case CRAFT_OR_COOK -> "minecraft:cooked_beef";
			case MOB_KILL -> "minecraft:iron_sword";
			case FISH_CAUGHT -> "minecraft:fishing_rod";
			case SMELTING -> "minecraft:furnace";
			case BLOCK_PLACE -> "minecraft:bricks";
			case BREED_TAME -> "minecraft:wheat";
			case VILLAGER_TRADE -> "minecraft:emerald";
			case ENCHANT_BREW -> "minecraft:brewing_stand";
			case TRAVEL_DISTANCE -> "minecraft:compass";
			case BOSS_KILL -> "minecraft:dragon_head";
			case CRATE_OPEN -> "minecraft:chest";
			case MARKET_SALE -> "minecraft:gold_ingot";
		};
	}

	private static String defaultRewardLabel(QuestCycle cycle) {
		return switch (cycle) {
			case DAILY -> "1x Daily Crate Key";
			case WEEKLY -> "1x Weekly Crate Key";
			case CHAIN -> "1x Chain Reward";
		};
	}

	private static String str(JsonObject obj, String key) {
		return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : "";
	}
}
