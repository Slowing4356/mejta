package com.mejta.mejtacore.api.chat;

import java.util.Optional;
import java.util.UUID;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Shared chat formatting, nicknames, and custom join/leave message service.
 * Obtain with {@code MejtaCoreAPI.chat()}.
 *
 * @since API version 9
 */
public interface ChatService {
	/** Decides whether a chat recipient should see a player's message (e.g. an /ignore filter). */
	@FunctionalInterface
	interface ChatRecipientFilter {
		boolean canReceive(ServerPlayer sender, ServerPlayer recipient);
	}

	/** Adds a recipient filter consulted for every player chat message. */
	default void addChatRecipientFilter(ChatRecipientFilter filter) {
	}

	/** Formats {@code text} with the formatting features permitted for {@code player}. */
	MutableComponent formatForPlayer(ServerPlayer player, String text);

	/** The player's styled display name (custom nickname if set, otherwise username colored by rank). */
	MutableComponent styledName(ServerPlayer player);

	/** Stored custom nickname for {@code player}, if any. */
	Optional<String> nickname(UUID player);

	/** Sets or clears ({@code null} / blank) a player's custom nickname. */
	void setNickname(MinecraftServer server, UUID player, String nickname);

	/** Formats a full chat message line with prefix, hover tooltip, and styled body. */
	Component formatChatMessage(ServerPlayer sender, String rawMessage);

	/** Builds the join message for {@code player}, or empty if custom join messages are disabled. */
	Optional<Component> joinMessage(ServerPlayer player);

	/** Builds the leave message for {@code player}, or empty if custom leave messages are disabled. */
	Optional<Component> leaveMessage(ServerPlayer player);

	/** Stored unlockable chat tag/title for {@code player}, if any. @since API version 11 */
	default Optional<String> chatTag(UUID player) {
		return Optional.empty();
	}

	/** Sets or clears ({@code null} / blank) a player's active chat tag/title. @since API version 11 */
	default void setChatTag(MinecraftServer server, UUID player, String tag) {
	}
}
