package com.mejta.mejtacosmetics;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

import org.slf4j.Logger;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacosmetics.data.ChatTagDefinition;
import com.mejta.mejtacosmetics.data.ParticleStyle;
import com.mejta.mejtacosmetics.data.PlayerCosmeticsData;

/**
 * Manages configurable chat tags, unlock checks, player cosmetic selections, and join sync.
 */
public final class CosmeticsService {
	public record TagSelectionResult(boolean ok, PlayerCosmeticsData data, ChatTagDefinition tag, String message) {
	}

	private final CosmeticsStore store;
	private final ConfigHandle config;
	private final Logger log;
	private volatile List<ChatTagDefinition> tags = List.of();

	public CosmeticsService(CosmeticsStore store, ConfigHandle config, Logger log) {
		this.store = store;
		this.config = config;
		this.log = log;
		reloadTags();
	}

	public int reloadTags() {
		List<ChatTagDefinition> loaded = config.raw(CosmeticsSettings.TAGS_SECTION)
				.map(ChatTagDefinition::parseTags)
				.orElseGet(ChatTagDefinition::defaultTags);
		this.tags = loaded;
		return loaded.size();
	}

	public List<ChatTagDefinition> tags() {
		return tags;
	}

	public CosmeticsStore store() {
		return store;
	}

	public boolean isEnabled() {
		return config.get(CosmeticsSettings.ENABLED);
	}

	public int trailIntervalTicks() {
		return config.get(CosmeticsSettings.TRAIL_INTERVAL_TICKS);
	}

	public boolean joinFireworkSound() {
		return config.get(CosmeticsSettings.JOIN_FIREWORK_SOUND);
	}

	public PlayerCosmeticsData playerData(UUID player) {
		return store.get(player);
	}

	public boolean hasPermission(ServerPlayer player, String node) {
		if (node == null || node.isBlank()) {
			return true;
		}
		return MejtaCoreAPI.permissions().has(player, node.trim().toLowerCase(Locale.ROOT));
	}

	public boolean isTagUnlocked(ServerPlayer player, ChatTagDefinition tag) {
		return isTagUnlocked(tag, node -> hasPermission(player, node));
	}

	public static boolean isTagUnlocked(ChatTagDefinition tag, Predicate<String> hasPermission) {
		if (tag == null || !tag.isValid()) {
			return false;
		}
		return tag.permission().isEmpty() || hasPermission.test(tag.permission());
	}

	public static Optional<ChatTagDefinition> resolveValidTag(String selectedId, List<ChatTagDefinition> tags,
			Predicate<String> hasPermission) {
		if (selectedId == null || selectedId.isBlank() || tags == null) {
			return Optional.empty();
		}
		String clean = selectedId.trim().toLowerCase(Locale.ROOT);
		for (ChatTagDefinition tag : tags) {
			if (tag.id().equals(clean) && isTagUnlocked(tag, hasPermission)) {
				return Optional.of(tag);
			}
		}
		return Optional.empty();
	}

	public static TagSelectionResult applyTagSelection(PlayerCosmeticsData current, String tagId, List<ChatTagDefinition> tags,
			Predicate<String> hasPermission) {
		if (tagId == null || tagId.isBlank()) {
			return new TagSelectionResult(true, current.withChatTagId(""), null, "Cleared active chat tag.");
		}
		String clean = tagId.trim().toLowerCase(Locale.ROOT);
		ChatTagDefinition found = null;
		for (ChatTagDefinition tag : tags) {
			if (tag.id().equals(clean)) {
				found = tag;
				break;
			}
		}
		if (found == null) {
			return new TagSelectionResult(false, current, null, "Unknown chat tag '" + tagId + "'.");
		}
		if (!isTagUnlocked(found, hasPermission)) {
			return new TagSelectionResult(false, current, found, "That chat tag is locked.");
		}
		return new TagSelectionResult(true, current.withChatTagId(found.id()), found, "Equipped chat tag " + found.id() + ".");
	}

	public TagSelectionResult selectTag(ServerPlayer player, String tagId) {
		PlayerCosmeticsData current = playerData(player.getUUID());
		TagSelectionResult result = applyTagSelection(current, tagId, tags, node -> hasPermission(player, node));
		if (!result.ok()) {
			return result;
		}
		store.saveAsync(player.getUUID(), result.data());
		MinecraftServer server = player.level().getServer();
		MejtaCoreAPI.chat().setChatTag(server, player.getUUID(), result.tag() == null ? null : result.tag().label());
		return result;
	}

	public void clearTag(ServerPlayer player) {
		selectTag(player, "");
	}

	/**
	 * Validates the player's equipped chat tag against current config and permissions on join.
	 * Clears unavailable tags cleanly so players cannot retain tags after losing permissions.
	 */
	public void syncOnJoin(ServerPlayer player) {
		PlayerCosmeticsData data = playerData(player.getUUID());
		MinecraftServer server = player.level().getServer();
		if (data.chatTagId().isEmpty()) {
			return;
		}
		Optional<ChatTagDefinition> valid = resolveValidTag(data.chatTagId(), tags, node -> hasPermission(player, node));
		if (valid.isPresent()) {
			MejtaCoreAPI.chat().setChatTag(server, player.getUUID(), valid.get().label());
		} else {
			store.saveAsync(player.getUUID(), data.withChatTagId(""));
			MejtaCoreAPI.chat().setChatTag(server, player.getUUID(), null);
			log.debug("Cleared unavailable chat tag '{}' for {}", data.chatTagId(), player.getGameProfile().name());
		}
	}

	public boolean cycleArrowTrail(ServerPlayer player) {
		if (!hasPermission(player, CosmeticsPermissions.ARROW_TRAIL.node())) {
			return false;
		}
		PlayerCosmeticsData current = playerData(player.getUUID());
		String next = ParticleStyle.cycle(current.arrowTrail(), ParticleStyle.arrowStyles());
		store.saveAsync(player.getUUID(), current.withArrowTrail(next));
		return true;
	}

	public boolean cycleElytraTrail(ServerPlayer player) {
		if (!hasPermission(player, CosmeticsPermissions.ELYTRA_TRAIL.node())) {
			return false;
		}
		PlayerCosmeticsData current = playerData(player.getUUID());
		String next = ParticleStyle.cycle(current.elytraTrail(), ParticleStyle.elytraStyles());
		store.saveAsync(player.getUUID(), current.withElytraTrail(next));
		return true;
	}

	public boolean toggleJoinFirework(ServerPlayer player) {
		if (!hasPermission(player, CosmeticsPermissions.JOIN_FIREWORK.node())) {
			return false;
		}
		PlayerCosmeticsData current = playerData(player.getUUID());
		store.saveAsync(player.getUUID(), current.withJoinFirework(!current.joinFirework()));
		return true;
	}

	public boolean cycleDeathBurst(ServerPlayer player) {
		if (!hasPermission(player, CosmeticsPermissions.DEATH_BURST.node())) {
			return false;
		}
		PlayerCosmeticsData current = playerData(player.getUUID());
		String next = ParticleStyle.cycle(current.deathBurst(), ParticleStyle.deathStyles());
		store.saveAsync(player.getUUID(), current.withDeathBurst(next));
		return true;
	}

	public void clearAll(ServerPlayer player) {
		store.saveAsync(player.getUUID(), PlayerCosmeticsData.EMPTY);
		MejtaCoreAPI.chat().setChatTag(player.level().getServer(), player.getUUID(), null);
	}

	public void onDisconnect(UUID player) {
		store.evict(player);
	}
}
