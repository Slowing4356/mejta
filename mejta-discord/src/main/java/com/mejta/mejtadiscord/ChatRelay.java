package com.mejta.mejtadiscord;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.metrics.Metrics;
import com.mejta.mejtacore.api.presence.PresenceListener;
import com.mejta.mejtadiscord.net.Bridge;
import com.mejta.mejtadiscord.sync.LinkManager;
import com.mejta.mejtadiscord.text.ChatFormat;
import com.mejta.mejtadiscord.text.Embeds;
import com.mejta.mejtadiscord.text.Inbound;
import com.mejta.mejtadiscord.text.Sanitizer;
import com.mejta.mejtadiscord.text.UserRateLimiter;

/**
 * Production two-way chat &amp; server event relay.
 *
 * <ul>
 * <li>MC -&gt; Discord: player chat with configurable skin-head avatars, plus color-coded Join, Leave,
 * Death, and Advancement embeds (all vanish-aware).</li>
 * <li>Discord -&gt; MC: rich reply context with hover snippets, clickable cyan attachment links, and
 * {@code !link <CODE>} interception (never echoed into Minecraft chat).</li>
 * </ul>
 */
final class ChatRelay {
	private final UserRateLimiter limiter = new UserRateLimiter(System::currentTimeMillis);
	private Metrics.Counter toDiscordCounter;
	private Metrics.Counter toMinecraftCounter;

	void register() {
		toDiscordCounter = MejtaCoreAPI.metrics().counter(MejtaDiscord.ID, "chat_to_discord");
		toMinecraftCounter = MejtaCoreAPI.metrics().counter(MejtaDiscord.ID, "chat_to_minecraft");
		ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) ->
				toDiscord(sender.getGameProfile().name(), sender.getUUID(), message.signedContent()));
		// Only visible players are reported (vanished staff are not), plus staff's fake joins and leaves.
		MejtaCoreAPI.presence().addListener((uuid, name, kind, real) -> presence(uuid, name, kind));
		// Player deaths (vanish-aware).
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
			if (entity instanceof ServerPlayer player && !MejtaCoreAPI.presence().isHidden(player.getUUID())) {
				String deathMessage = player.getCombatTracker().getDeathMessage().getString();
				onDeath(player.getGameProfile().name(), player.getUUID(), deathMessage);
			}
		});
	}

	private void toDiscord(String player, UUID id, String text) {
		MejtaDiscord.Snapshot s = MejtaDiscord.snapshot();
		Bridge bridge = MejtaDiscord.bridge();
		if (s == null || bridge == null || !s.enabled() || !s.chatToDiscord()) {
			return;
		}
		String content = Sanitizer.forDiscord(text, 2000);
		if (content.isBlank()) {
			return;
		}
		if (bridge.send(Bridge.CHAT, Embeds.text(username(s, player, id), avatar(s, player, id), content), false)) {
			if (toDiscordCounter != null) {
				toDiscordCounter.increment();
			}
		}
	}

	private void presence(UUID id, String player, PresenceListener.Kind kind) {
		MejtaDiscord.Snapshot s = MejtaDiscord.snapshot();
		Bridge bridge = MejtaDiscord.bridge();
		if (s == null || bridge == null || !s.enabled() || !s.chatToDiscord() || !s.joinLeave()) {
			return;
		}
		boolean joined = kind == PresenceListener.Kind.JOIN;
		String title = joined ? player + " joined the server" : player + " left the server";
		int color = joined ? Embeds.COLOR_JOIN : Embeds.COLOR_LEAVE;
		bridge.send(Bridge.CHAT,
				Embeds.eventEmbed(s.notifyUsername(), s.notifyAvatar(), title, "", color, id, Instant.now()), false);
	}

	private void onDeath(String player, UUID id, String deathMessage) {
		MejtaDiscord.Snapshot s = MejtaDiscord.snapshot();
		Bridge bridge = MejtaDiscord.bridge();
		if (s == null || bridge == null || !s.enabled() || !s.chatToDiscord() || !s.deaths()) {
			return;
		}
		String desc = deathMessage == null || deathMessage.isBlank() ? player + " died" : deathMessage;
		bridge.send(Bridge.CHAT,
				Embeds.eventEmbed(s.notifyUsername(), s.notifyAvatar(), player + " died", desc, Embeds.COLOR_DEATH, id, Instant.now()), false);
	}

	/** Called from {@link com.mejta.mejtadiscord.mixin.PlayerAdvancementsMixin} on the server thread. */
	void onAdvancement(ServerPlayer player, DisplayInfo display) {
		MejtaDiscord.Snapshot s = MejtaDiscord.snapshot();
		Bridge bridge = MejtaDiscord.bridge();
		if (s == null || bridge == null || !s.enabled() || !s.chatToDiscord() || !s.advancements()) {
			return;
		}
		if (MejtaCoreAPI.presence().isHidden(player.getUUID())) {
			return;
		}
		String playerName = player.getGameProfile().name();
		String advTitle = display.getTitle().getString();
		String advDesc = display.getDescription().getString();
		String title = playerName + " made the advancement [" + advTitle + "]";
		bridge.send(Bridge.CHAT,
				Embeds.eventEmbed(s.notifyUsername(), s.notifyAvatar(), title, advDesc, Embeds.COLOR_ADVANCEMENT,
						player.getUUID(), Instant.now()), false);
	}

	private static String username(MejtaDiscord.Snapshot s, String player, UUID id) {
		String name = ChatFormat.fill(s.chatUsername(), Map.of("player", player, "uuid", id.toString()));
		return name.isBlank() ? player : name;
	}

	private static String avatar(MejtaDiscord.Snapshot s, String player, UUID id) {
		return ChatFormat.fill(s.chatAvatar(), Map.of("player", player, "uuid", id.toString()));
	}

	/** Called on the gateway thread; the message is shown on the server thread. */
	void toMinecraft(Inbound in) {
		// Intercept !link <CODE> before chat relay & rate limits so link codes are never echoed in Minecraft chat.
		Optional<String> linkCode = LinkManager.extractChatLinkCode(in.content());
		if (linkCode.isPresent()) {
			MejtaDiscord.handleChatLink(in.userId(), in.name(), linkCode.get());
			return;
		}
		MejtaDiscord.Snapshot s = MejtaDiscord.snapshot();
		MinecraftServer server = MejtaDiscord.server();
		if (s == null || server == null || !s.enabled() || !s.chatToMinecraft()) {
			return;
		}
		if (!limiter.tryAcquire(in.userId(), s.ratePerMinute(), s.globalPerMinute())) {
			return;
		}
		Component line = formatForMinecraft(in, s.minecraftFormat(), s.maxLength(), s.filteredWords());
		if (line == null) {
			return;
		}
		if (toMinecraftCounter != null) {
			toMinecraftCounter.increment();
		}
		server.execute(() -> server.getPlayerList().broadcastSystemMessage(line, false));
	}

	/**
	 * Formats an inbound Discord message into a Minecraft {@link Component}, including reply hover
	 * context and clickable cyan attachment links. Returns {@code null} if nothing remains after
	 * sanitization.
	 */
	static Component formatForMinecraft(Inbound in, String template, int maxLength, List<String> filteredWords) {
		String user = Sanitizer.forMinecraft(in.name(), 32, filteredWords);
		if (user.isEmpty()) {
			user = "Discord user";
		}
		String message = Sanitizer.forMinecraft(in.content(), maxLength, filteredWords);
		List<Inbound.Attachment> attachments = in.attachments();
		if (message.isBlank() && attachments.isEmpty()) {
			return null;
		}

		// Plain fast path when there is no reply and no attachments (preserves exact format string).
		if (in.reply() == null && attachments.isEmpty()) {
			return Component.literal(ChatFormat.fill(template, Map.of("user", user, "message", message)));
		}

		MutableComponent root = Component.empty();
		int userIdx = template.indexOf("{user}");
		int msgIdx = template.indexOf("{message}");
		if (userIdx >= 0 && msgIdx > userIdx) {
			root.append(Component.literal(template.substring(0, userIdx)));
			root.append(Component.literal(user));
			if (in.reply() != null) {
				root.append(buildReplyComponent(in.reply(), filteredWords));
			}
			String between = template.substring(userIdx + "{user}".length(), msgIdx);
			if (message.isBlank() && !attachments.isEmpty()) {
				root.append(Component.literal(between.stripTrailing()));
			} else {
				root.append(Component.literal(between));
				root.append(Component.literal(message));
			}
			String after = template.substring(msgIdx + "{message}".length());
			if (!after.isEmpty()) {
				root.append(Component.literal(after));
			}
		} else {
			String filled = ChatFormat.fill(template, Map.of("user", user, "message", message));
			root.append(Component.literal(message.isBlank() ? filled.stripTrailing() : filled));
			if (in.reply() != null) {
				root.append(buildReplyComponent(in.reply(), filteredWords));
			}
		}

		for (Inbound.Attachment attachment : attachments) {
			root.append(Component.literal(" "));
			root.append(buildAttachmentComponent(attachment, filteredWords));
		}
		return root;
	}

	private static Component buildReplyComponent(Inbound.Reply reply, List<String> filteredWords) {
		String replyAuthor = Sanitizer.forMinecraft(reply.authorName(), 32, filteredWords);
		if (replyAuthor.isEmpty()) {
			replyAuthor = "someone";
		}
		String snippet = Sanitizer.forMinecraft(reply.snippet(), 100, filteredWords);
		String hoverText = snippet.isEmpty() ? "Replying to " + replyAuthor : replyAuthor + ": " + snippet;
		return Component.literal(" (replying to " + replyAuthor + ")")
				.withStyle(style -> style
						.withColor(ChatFormatting.GRAY)
						.withHoverEvent(new HoverEvent.ShowText(Component.literal(hoverText))));
	}

	private static Component buildAttachmentComponent(Inbound.Attachment attachment, List<String> filteredWords) {
		String filename = Sanitizer.forMinecraft(attachment.filename(), 64, filteredWords);
		if (filename.isEmpty()) {
			filename = "attachment";
		}
		String sizeLabel = formatBytes(attachment.size());
		String hover = filename + (sizeLabel.isEmpty() ? "" : " (" + sizeLabel + ")") + "\nClick to open";
		URI uri = safeHttpsUri(attachment.url());
		return Component.literal("[Attachment: " + filename + "]")
				.withStyle(style -> {
					var styled = style
							.withColor(ChatFormatting.AQUA)
							.withHoverEvent(new HoverEvent.ShowText(Component.literal(hover)));
					if (uri != null) {
						styled = styled.withClickEvent(new ClickEvent.OpenUrl(uri));
					}
					return styled;
				});
	}

	private static URI safeHttpsUri(String raw) {
		if (raw == null || !raw.startsWith("https://")) {
			return null;
		}
		try {
			URI uri = URI.create(raw);
			return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null ? uri : null;
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	static String formatBytes(long bytes) {
		if (bytes <= 0) {
			return "";
		}
		if (bytes < 1024) {
			return bytes + " B";
		}
		if (bytes < 1024 * 1024) {
			return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
		}
		return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
	}
}
