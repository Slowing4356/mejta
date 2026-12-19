package com.mejta.mejtacore.chat;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.chat.ChatService;
import com.mejta.mejtacore.api.chat.TextFormatter;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtacore.core.CoreSettings;
import com.mejta.mejtacore.core.MejtaCore;
import com.mejta.mejtacore.logging.Diagnostics;
import com.mejta.mejtacore.permissions.PermissionRegistry;
import com.mejta.mejtacore.ranks.Ranks;
import com.mejta.mejtacore.storage.RecordLogs;

/**
 * Built-in chat formatter, nicknames store, hover tooltips (rank + playtime), and custom join/leave messages.
 */
public final class ChatManager implements ChatService {
	private static final ChatManager INSTANCE = new ChatManager();
	private static final String FOLDER = "chat";

	public record PlayerChatPrefs(String nickname, String joinMessage, String leaveMessage, String chatTag) {
		public static final PlayerChatPrefs EMPTY = new PlayerChatPrefs("", "", "", "");

		public PlayerChatPrefs(String nickname, String joinMessage, String leaveMessage) {
			this(nickname, joinMessage, leaveMessage, "");
		}

		public boolean isEmpty() {
			return nickname.isEmpty() && joinMessage.isEmpty() && leaveMessage.isEmpty() && chatTag.isEmpty();
		}

		public JsonObject toJson() {
			JsonObject obj = new JsonObject();
			if (!nickname.isEmpty()) obj.addProperty("nickname", nickname);
			if (!joinMessage.isEmpty()) obj.addProperty("join", joinMessage);
			if (!leaveMessage.isEmpty()) obj.addProperty("leave", leaveMessage);
			if (!chatTag.isEmpty()) obj.addProperty("tag", chatTag);
			return obj;
		}

		public static PlayerChatPrefs fromJson(JsonObject obj) {
			if (obj == null) return EMPTY;
			return new PlayerChatPrefs(str(obj, "nickname"), str(obj, "join"), str(obj, "leave"), str(obj, "tag"));
		}

		private static String str(JsonObject obj, String key) {
			JsonElement el = obj.get(key);
			return el != null && el.isJsonPrimitive() ? el.getAsString() : "";
		}
	}

	private final Map<UUID, PlayerChatPrefs> cache = new ConcurrentHashMap<>();
	private final java.util.List<ChatRecipientFilter> chatFilters = new java.util.concurrent.CopyOnWriteArrayList<>();
	private volatile ConfigHandle config;
	private volatile DataStore store;

	private ChatManager() {
	}

	public static ChatManager get() {
		return INSTANCE;
	}

	public static void register(ConfigHandle coreConfig) {
		INSTANCE.config = coreConfig;
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> INSTANCE.cache.clear());
	}

	@Override
	public void addChatRecipientFilter(ChatRecipientFilter filter) {
		if (filter != null) {
			chatFilters.add(filter);
		}
	}

	/** Whether {@code recipient} should see {@code sender}'s chat message. */
	public boolean canDeliver(ServerPlayer sender, ServerPlayer recipient) {
		if (sender == null || recipient == null) {
			return true;
		}
		for (ChatRecipientFilter filter : chatFilters) {
			try {
				if (!filter.canReceive(sender, recipient)) {
					return false;
				}
			} catch (RuntimeException e) {
				Diagnostics.error(MejtaCore.MOD_ID, "Chat recipient filter failed", e);
			}
		}
		return true;
	}

	public boolean isChatFormattingEnabled() {
		ConfigHandle c = config;
		return c != null && c.get(CoreSettings.CHAT_FORMATTING_ENABLED);
	}

	public boolean isJoinLeaveEnabled() {
		ConfigHandle c = config;
		return c != null && c.get(CoreSettings.CHAT_JOIN_LEAVE_ENABLED);
	}

	public int maxJoinMsgLength() {
		ConfigHandle c = config;
		return c == null ? 80 : c.get(CoreSettings.CHAT_JOINMSG_MAX_LENGTH);
	}

	@Override
	public MutableComponent formatForPlayer(ServerPlayer player, String text) {
		if (player == null) {
			return Component.literal(text == null ? "" : text);
		}
		boolean color = MejtaCoreAPI.hasPermission(player, PermissionRegistry.CHAT_COLOR);
		boolean hex = MejtaCoreAPI.hasPermission(player, PermissionRegistry.CHAT_HEX);
		boolean gradient = MejtaCoreAPI.hasPermission(player, PermissionRegistry.CHAT_GRADIENT);
		return TextFormatter.format(text, color, hex, gradient);
	}

	@Override
	public MutableComponent styledName(ServerPlayer player) {
		Rank rank = Ranks.get().rank(player.getUUID());
		PlayerChatPrefs prefs = prefs(player.getUUID());
		MutableComponent base;
		if (!prefs.nickname().isEmpty()) {
			base = TextFormatter.format(prefs.nickname());
		} else {
			base = Component.literal(player.getGameProfile().name());
			if (rank.hasColor()) {
				base = base.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(rank.colorRgb())));
			}
		}
		return base;
	}

	@Override
	public Optional<String> nickname(UUID player) {
		if (player == null) return Optional.empty();
		String nick = prefs(player).nickname();
		return nick.isEmpty() ? Optional.empty() : Optional.of(nick);
	}

	@Override
	public void setNickname(MinecraftServer server, UUID player, String nickname) {
		if (player == null) return;
		String clean = nickname == null ? "" : nickname.trim();
		PlayerChatPrefs current = prefs(player);
		savePrefs(player, new PlayerChatPrefs(clean, current.joinMessage(), current.leaveMessage(), current.chatTag()));
	}

	@Override
	public Optional<String> chatTag(UUID player) {
		if (player == null) return Optional.empty();
		String tag = prefs(player).chatTag();
		return tag.isEmpty() ? Optional.empty() : Optional.of(tag);
	}

	@Override
	public void setChatTag(MinecraftServer server, UUID player, String tag) {
		if (player == null) return;
		String clean = tag == null ? "" : tag.trim();
		PlayerChatPrefs current = prefs(player);
		savePrefs(player, new PlayerChatPrefs(current.nickname(), current.joinMessage(), current.leaveMessage(), clean));
	}

	public PlayerChatPrefs prefs(UUID player) {
		return cache.computeIfAbsent(player, id -> {
			try {
				return store().read(DataStore.playerKey(FOLDER, id))
						.map(PlayerChatPrefs::fromJson)
						.orElse(PlayerChatPrefs.EMPTY);
			} catch (RuntimeException e) {
				Diagnostics.error(MejtaCore.MOD_ID, "Could not read chat prefs for " + id, e);
				return PlayerChatPrefs.EMPTY;
			}
		});
	}

	public void setJoinMessage(UUID player, String message) {
		PlayerChatPrefs current = prefs(player);
		savePrefs(player, new PlayerChatPrefs(current.nickname(), message == null ? "" : message.trim(), current.leaveMessage(), current.chatTag()));
	}

	public void setLeaveMessage(UUID player, String message) {
		PlayerChatPrefs current = prefs(player);
		savePrefs(player, new PlayerChatPrefs(current.nickname(), current.joinMessage(), message == null ? "" : message.trim(), current.chatTag()));
	}

	public void clearJoinLeave(UUID player) {
		PlayerChatPrefs current = prefs(player);
		savePrefs(player, new PlayerChatPrefs(current.nickname(), "", "", current.chatTag()));
	}

	private void savePrefs(UUID player, PlayerChatPrefs next) {
		cache.put(player, next);
		if (next.isEmpty()) {
			store().delete(DataStore.playerKey(FOLDER, player));
		} else {
			store().write(DataStore.playerKey(FOLDER, player), next.toJson());
		}
	}

	@Override
	public Component formatChatMessage(ServerPlayer sender, String rawMessage) {
		ConfigHandle c = config;
		String template = c == null ? "{prefix}{name}&7: &f{message}" : c.get(CoreSettings.CHAT_FORMAT);
		boolean hover = c == null || c.get(CoreSettings.CHAT_HOVER_TOOLTIP);

		Rank rank = Ranks.get().rank(sender.getUUID());
		Component prefixComp = Ranks.get().prefix(rank);
		Component prefixWithSpace = prefixComp.getString().isEmpty()
				? Component.empty()
				: prefixComp.copy().append(Component.literal(" "));

		MutableComponent nameComp = styledName(sender);
		if (hover) {
			MutableComponent tooltip = Component.literal(sender.getGameProfile().name()).withStyle(ChatFormatting.WHITE)
					.append(Component.literal("\nRank: ").withStyle(ChatFormatting.GRAY))
					.append(rank.prefix().isEmpty()
							? Component.literal(rank.displayName()).withStyle(
									rank.hasColor() ? Style.EMPTY.withColor(TextColor.fromRgb(rank.colorRgb())) : Style.EMPTY.withColor(ChatFormatting.WHITE))
							: prefixComp.copy())
					.append(Component.literal("\nPlaytime: ").withStyle(ChatFormatting.GRAY))
					.append(Component.literal(TextFormatter.formatPlaytime(Ranks.playtimeTicks(sender))).withStyle(ChatFormatting.AQUA))
					.append(Component.literal("\nClick to message").withStyle(ChatFormatting.DARK_GRAY));
			nameComp = nameComp.withStyle(s -> s
					.withHoverEvent(new HoverEvent.ShowText(tooltip))
					.withClickEvent(new ClickEvent.SuggestCommand("/msg " + sender.getGameProfile().name() + " ")));
		}

		Component bodyComp = formatForPlayer(sender, rawMessage);
		String rawTag = prefs(sender.getUUID()).chatTag();
		Component tagWithSpace = rawTag.isEmpty()
				? Component.empty()
				: TextFormatter.format(rawTag).append(Component.literal(" "));
		return renderTemplate(template, prefixWithSpace, tagWithSpace, nameComp, bodyComp);
	}

	@Override
	public Optional<Component> joinMessage(ServerPlayer player) {
		if (!isJoinLeaveEnabled() || player == null) {
			return Optional.empty();
		}
		return Optional.of(buildJoinLeave(player, true));
	}

	@Override
	public Optional<Component> leaveMessage(ServerPlayer player) {
		if (!isJoinLeaveEnabled() || player == null) {
			return Optional.empty();
		}
		return Optional.of(buildJoinLeave(player, false));
	}

	private Component buildJoinLeave(ServerPlayer player, boolean joining) {
		ConfigHandle c = config;
		Rank rank = Ranks.get().rank(player.getUUID());
		Component prefixComp = Ranks.get().prefix(rank);
		Component prefixWithSpace = prefixComp.getString().isEmpty()
				? Component.empty()
				: prefixComp.copy().append(Component.literal(" "));
		MutableComponent nameComp = styledName(player);

		PlayerChatPrefs prefs = prefs(player.getUUID());
		boolean canCustom = MejtaCoreAPI.hasPermission(player, PermissionRegistry.JOIN_MSG);
		String custom = canCustom ? (joining ? prefs.joinMessage() : prefs.leaveMessage()) : "";
		if (!custom.isEmpty()) {
			Component customComp = formatForPlayer(player, custom);
			MutableComponent line = Component.literal(joining ? "+ " : "- ")
					.withStyle(joining ? ChatFormatting.GREEN : ChatFormatting.RED)
					.append(prefixWithSpace)
					.append(nameComp)
					.append(Component.literal(" ").withStyle(ChatFormatting.GRAY))
					.append(customComp);
			return line;
		}
		String template = c == null
				? (joining ? "&a+ {prefix}{name} &7joined the server" : "&c- {prefix}{name} &7left the server")
				: c.get(joining ? CoreSettings.CHAT_JOIN_FORMAT : CoreSettings.CHAT_LEAVE_FORMAT);
		return renderTemplate(template, prefixWithSpace, nameComp, Component.empty());
	}

	/** Renders a template containing {@code {prefix}}, {@code {tag}}, {@code {name}}, and {@code {message}} placeholders. */
	public static MutableComponent renderTemplate(String template, Component prefix, Component name, Component message) {
		return renderTemplate(template, prefix, Component.empty(), name, message);
	}

	/**
	 * Renders a template containing {@code {prefix}}, {@code {tag}}, {@code {name}}, and {@code {message}} placeholders.
	 * If {@code {tag}} is not explicitly present in {@code template} and {@code tag} is non-empty, {@code tag} is
	 * prepended cleanly right before {@code {name}} so existing configs display unlocked chat tags automatically.
	 */
	public static MutableComponent renderTemplate(String template, Component prefix, Component tag, Component name, Component message) {
		boolean hasExplicitTag = template.contains("{tag}");
		MutableComponent out = Component.empty();
		int idx = 0;
		int len = template.length();
		while (idx < len) {
			int nextPrefix = template.indexOf("{prefix}", idx);
			int nextTag = template.indexOf("{tag}", idx);
			int nextName = template.indexOf("{name}", idx);
			int nextMsg = template.indexOf("{message}", idx);
			int best = Integer.MAX_VALUE;
			int kind = -1;
			if (nextPrefix >= 0 && nextPrefix < best) { best = nextPrefix; kind = 0; }
			if (nextTag >= 0 && nextTag < best) { best = nextTag; kind = 1; }
			if (nextName >= 0 && nextName < best) { best = nextName; kind = 2; }
			if (nextMsg >= 0 && nextMsg < best) { best = nextMsg; kind = 3; }
			if (kind < 0) {
				out.append(TextFormatter.format(template.substring(idx)));
				break;
			}
			if (best > idx) {
				out.append(TextFormatter.format(template.substring(idx, best)));
			}
			switch (kind) {
				case 0 -> { out.append(prefix.copy()); idx = best + "{prefix}".length(); }
				case 1 -> { out.append(tag.copy()); idx = best + "{tag}".length(); }
				case 2 -> {
					if (!hasExplicitTag && !tag.getString().isEmpty()) {
						out.append(tag.copy());
					}
					out.append(name.copy());
					idx = best + "{name}".length();
				}
				case 3 -> { out.append(message.copy()); idx = best + "{message}".length(); }
				default -> { idx = len; }
			}
		}
		return out;
	}

	private DataStore store() {
		DataStore s = store;
		if (s == null) {
			s = RecordLogs.dataStore(MejtaCore.MOD_ID);
			store = s;
		}
		return s;
	}
}
