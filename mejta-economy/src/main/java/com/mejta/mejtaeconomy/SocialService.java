package com.mejta.mejtaeconomy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditEntry;
import com.mejta.mejtacore.api.audit.AuditOutcome;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtaeconomy.data.MailMessage;
import com.mejta.mejtaeconomy.data.WorldKeys;
import com.mejta.mejtaeconomy.mixin.PlayerListInvoker;

/**
 * Player social features in MejtaEconomy: offline mail, ignore lists (used by MejtaCore's chat filter)
 * and dupe-safe two-sided player trading. Offers stay in their owners' inventories until both players
 * confirm; the final swap writes an escrow marker on disk before moving anything, saves both players,
 * and only then hands the swapped items over, so a crash can lose an unfinished swap but never duplicate
 * items. Server thread only.
 */
public final class SocialService {
	public static final int MAIN_SLOTS = 36;
	private static final int MAX_OFFERS_PER_SIDE = 9;

	@FunctionalInterface
	public interface PlayerSaver {
		boolean save(ServerPlayer player);
	}

	private final ConfigHandle config;
	private final DataStore store;
	private PlayerSaver playerSaver = SocialService::saveReal;
	private final Map<UUID, ServerPlayer> testPlayers = new ConcurrentHashMap<>();
	private final Map<UUID, List<MailMessage>> mailCache = new ConcurrentHashMap<>();
	private final Map<UUID, Map<UUID, String>> ignoreCache = new ConcurrentHashMap<>();
	private final Map<UUID, TradeRequest> requests = new LinkedHashMap<>();
	private final Map<UUID, TradeSession> sessions = new LinkedHashMap<>();
	private volatile String prefix = "";
	private volatile MinecraftServer server;

	private record TradeRequest(UUID from, String fromName, long expiresMillis) {
	}

	/** An open trade between two online players. Offers are snapshots of items still in their inventories. */
	public static final class TradeSession {
		public final UUID playerA;
		public final UUID playerB;
		public final String nameA;
		public final String nameB;
		public final List<ItemStack> offerA = new ArrayList<>();
		public final List<ItemStack> offerB = new ArrayList<>();
		public boolean confirmedA;
		public boolean confirmedB;
		public long createdMillis;
		public long lastActivityMillis;

		TradeSession(UUID playerA, String nameA, UUID playerB, String nameB, long now) {
			this.playerA = playerA;
			this.nameA = nameA;
			this.playerB = playerB;
			this.nameB = nameB;
			this.createdMillis = now;
			this.lastActivityMillis = now;
		}

		public boolean involves(UUID player) {
			return playerA.equals(player) || playerB.equals(player);
		}

		public UUID other(UUID player) {
			return playerA.equals(player) ? playerB : playerA;
		}

		public String otherName(UUID player) {
			return playerA.equals(player) ? nameB : nameA;
		}

		public List<ItemStack> offersOf(UUID player) {
			return playerA.equals(player) ? offerA : offerB;
		}

		public boolean confirmedBy(UUID player) {
			return playerA.equals(player) ? confirmedA : confirmedB;
		}
	}

	public SocialService(ConfigHandle config, DataStore store) {
		this.config = config;
		this.store = store;
	}

	/** For game tests with fake players, which the game cannot save. */
	public void setPlayerSaver(PlayerSaver saver) {
		this.playerSaver = saver == null ? SocialService::saveReal : saver;
	}

	/** For game tests with fake players, which are not in the server player list. */
	public void trackPlayerForTests(ServerPlayer player) {
		if (player != null) {
			testPlayers.put(player.getUUID(), player);
		}
	}

	public void serverStarted(MinecraftServer srv) {
		this.server = srv;
		if (srv == null || srv.isDedicatedServer()) {
			prefix = "";
			return;
		}
		Path players = srv.getWorldPath(LevelResource.PLAYER_DATA_DIR).toAbsolutePath().normalize();
		Path world = players.getParent() != null ? players.getParent() : players;
		Path folder = world.getFileName();
		prefix = WorldKeys.scoped("", folder != null ? folder.toString() : "world", world.toString());
		// Leftover escrow markers mean a swap was interrupted; never re-deliver automatically (no duplication).
		for (String key : store.keys(prefix + "trades")) {
			MejtaEconomy.log().warn("Removing stale trade escrow marker {} left by an interrupted swap", key);
			store.delete(key);
		}
	}

	public void serverStopped() {
		this.server = null;
		requests.clear();
		sessions.clear();
	}

	private String key(String base) {
		return prefix + base;
	}

	private static long now() {
		return System.currentTimeMillis();
	}

	private static String name(ServerPlayer player) {
		return player.getGameProfile().name();
	}

	// ---------------------------------------------------------------- mail

	private String mailKey(UUID owner) {
		return key(DataStore.playerKey("mail", owner));
	}

	private List<MailMessage> loadMail(UUID owner) {
		List<MailMessage> cached = mailCache.get(owner);
		if (cached != null) {
			return cached;
		}
		List<MailMessage> loaded = new ArrayList<>();
		store.read(mailKey(owner)).ifPresent(doc -> {
			if (doc.has("messages") && doc.get("messages").isJsonArray()) {
				for (JsonElement el : doc.getAsJsonArray("messages")) {
					if (el.isJsonObject()) {
						MailMessage msg = MailMessage.fromJson(el.getAsJsonObject());
						if (msg != null) {
							loaded.add(msg);
						}
					}
				}
			}
		});
		List<MailMessage> copy = List.copyOf(loaded);
		mailCache.put(owner, copy);
		return copy;
	}

	private void saveMail(UUID owner, List<MailMessage> messages) throws IOException {
		JsonObject doc = new JsonObject();
		JsonArray arr = new JsonArray();
		for (MailMessage m : messages) {
			arr.add(m.toJson());
		}
		doc.add("messages", arr);
		store.writeNow(mailKey(owner), doc);
		mailCache.put(owner, List.copyOf(messages));
	}

	public List<MailMessage> inbox(UUID owner) {
		return List.copyOf(loadMail(owner));
	}

	public int unreadCount(UUID owner) {
		int count = 0;
		for (MailMessage m : loadMail(owner)) {
			if (!m.read()) {
				count++;
			}
		}
		return count;
	}

	public Optional<String> sendMail(UUID from, String fromName, UUID to, String toName, String text) {
		if (!config.get(EconomySettings.MAIL_ENABLED)) {
			return Optional.of("Mail is turned off.");
		}
		if (from == null || to == null) {
			return Optional.of("Unknown player.");
		}
		String clean = text == null ? "" : text.strip();
		if (clean.isEmpty()) {
			return Optional.of("Write a message.");
		}
		int maxLength = config.get(EconomySettings.MAIL_MAX_LENGTH);
		if (clean.length() > maxLength) {
			return Optional.of("That message is too long (at most " + maxLength + " characters).");
		}
		if (config.get(EconomySettings.IGNORE_ENABLED) && isIgnoring(to, from)) {
			return Optional.of(toName + " has ignored you.");
		}
		List<MailMessage> box = new ArrayList<>(loadMail(to));
		if (box.size() >= config.get(EconomySettings.MAIL_MAX_MESSAGES)) {
			return Optional.of(toName + "'s mailbox is full.");
		}
		int nextId = 1;
		for (MailMessage m : box) {
			nextId = Math.max(nextId, m.id() + 1);
		}
		box.add(new MailMessage(nextId, from, fromName, now(), clean, false));
		try {
			saveMail(to, box);
		} catch (IOException e) {
			MejtaEconomy.log().error("Could not save mail for {}", toName, e);
			return Optional.of("The message could not be saved. Try again.");
		}
		return Optional.empty();
	}

	public boolean markRead(UUID owner, int id) {
		List<MailMessage> box = new ArrayList<>(loadMail(owner));
		for (int i = 0; i < box.size(); i++) {
			MailMessage m = box.get(i);
			if (m.id() == id) {
				if (!m.read()) {
					box.set(i, m.withRead(true));
					try {
						saveMail(owner, box);
					} catch (IOException e) {
						MejtaEconomy.log().error("Could not save mail read state", e);
						return false;
					}
				}
				return true;
			}
		}
		return false;
	}

	public boolean deleteMail(UUID owner, int id) {
		List<MailMessage> box = new ArrayList<>(loadMail(owner));
		boolean removed = box.removeIf(m -> m.id() == id);
		if (!removed) {
			return false;
		}
		try {
			saveMail(owner, box);
			return true;
		} catch (IOException e) {
			MejtaEconomy.log().error("Could not save mailbox", e);
			return false;
		}
	}

	public int clearMail(UUID owner) {
		List<MailMessage> box = new ArrayList<>(loadMail(owner));
		int count = box.size();
		if (count > 0) {
			try {
				saveMail(owner, List.of());
			} catch (IOException e) {
				MejtaEconomy.log().error("Could not clear mailbox", e);
				return 0;
			}
		}
		return count;
	}

	public void notifyMailOnJoin(ServerPlayer player) {
		if (!config.get(EconomySettings.MAIL_ENABLED)) {
			return;
		}
		int unread = unreadCount(player.getUUID());
		if (unread > 0) {
			player.sendSystemMessage(Component.literal("You have " + unread + " unread mail message" + (unread == 1 ? "" : "s")
					+ ". Use /mail to read them.").withStyle(ChatFormatting.AQUA));
		}
	}

	// ---------------------------------------------------------------- ignore

	private String ignoreKey(UUID owner) {
		return key(DataStore.playerKey("ignores", owner));
	}

	private Map<UUID, String> loadIgnores(UUID owner) {
		Map<UUID, String> cached = ignoreCache.get(owner);
		if (cached != null) {
			return cached;
		}
		Map<UUID, String> loaded = new LinkedHashMap<>();
		store.read(ignoreKey(owner)).ifPresent(doc -> {
			if (doc.has("players") && doc.get("players").isJsonObject()) {
				for (Map.Entry<String, JsonElement> e : doc.getAsJsonObject("players").entrySet()) {
					try {
						loaded.put(UUID.fromString(e.getKey()), e.getValue().getAsString());
					} catch (RuntimeException ignored) {
						// damaged entry: skipped
					}
				}
			}
		});
		Map<UUID, String> copy = new LinkedHashMap<>(loaded);
		ignoreCache.put(owner, copy);
		return copy;
	}

	private void saveIgnores(UUID owner, Map<UUID, String> ignores) {
		JsonObject doc = new JsonObject();
		JsonObject players = new JsonObject();
		ignores.forEach((id, name) -> players.addProperty(id.toString(), name));
		doc.add("players", players);
		ignoreCache.put(owner, new LinkedHashMap<>(ignores));
		store.write(ignoreKey(owner), doc);
	}

	public boolean isIgnoring(UUID viewer, UUID target) {
		if (viewer == null || target == null || !config.get(EconomySettings.IGNORE_ENABLED)) {
			return false;
		}
		return loadIgnores(viewer).containsKey(target);
	}

	public Map<UUID, String> ignoredBy(UUID viewer) {
		return new LinkedHashMap<>(loadIgnores(viewer));
	}

	/** Toggles ignoring {@code target}. @return whether target is now ignored */
	public boolean toggleIgnore(UUID viewer, UUID target, String targetName) {
		Map<UUID, String> ignores = new LinkedHashMap<>(loadIgnores(viewer));
		boolean nowIgnored;
		if (ignores.remove(target) != null) {
			nowIgnored = false;
		} else {
			ignores.put(target, targetName == null ? target.toString() : targetName);
			nowIgnored = true;
		}
		saveIgnores(viewer, ignores);
		return nowIgnored;
	}

	// ---------------------------------------------------------------- trade

	public Optional<TradeSession> sessionOf(UUID player) {
		return Optional.ofNullable(sessions.get(player));
	}

	public Optional<String> pendingRequestName(UUID target) {
		TradeRequest req = requests.get(target);
		if (req == null) {
			return Optional.empty();
		}
		if (req.expiresMillis() <= now()) {
			requests.remove(target);
			return Optional.empty();
		}
		return Optional.of(req.fromName());
	}

	public Optional<String> requestTrade(ServerPlayer from, ServerPlayer to) {
		if (!config.get(EconomySettings.TRADE_ENABLED)) {
			return Optional.of("Trading is turned off.");
		}
		if (from.getUUID().equals(to.getUUID())) {
			return Optional.of("You cannot trade with yourself.");
		}
		if (sessions.containsKey(from.getUUID()) || sessions.containsKey(to.getUUID())) {
			return Optional.of("One of you is already in a trade.");
		}
		long expires = now() + config.get(EconomySettings.TRADE_REQUEST_SECONDS) * 1000L;
		requests.put(to.getUUID(), new TradeRequest(from.getUUID(), name(from), expires));
		return Optional.empty();
	}

	public Optional<String> acceptTrade(ServerPlayer accepter, ServerPlayer requester) {
		if (!config.get(EconomySettings.TRADE_ENABLED)) {
			return Optional.of("Trading is turned off.");
		}
		TradeRequest req = requests.get(accepter.getUUID());
		if (req == null || !req.from().equals(requester.getUUID())) {
			return Optional.of("There is no pending trade request from " + name(requester) + ".");
		}
		requests.remove(accepter.getUUID());
		if (req.expiresMillis() <= now()) {
			return Optional.of("That trade request has expired.");
		}
		if (sessions.containsKey(requester.getUUID()) || sessions.containsKey(accepter.getUUID())) {
			return Optional.of("One of you is already in a trade.");
		}
		TradeSession session = new TradeSession(requester.getUUID(), name(requester), accepter.getUUID(), name(accepter), now());
		sessions.put(requester.getUUID(), session);
		sessions.put(accepter.getUUID(), session);
		requester.sendSystemMessage(Component.literal("Trade with " + name(accepter) + " started. Hold an item and use /trade offer, then /trade confirm.")
				.withStyle(ChatFormatting.GREEN));
		accepter.sendSystemMessage(Component.literal("Trade with " + name(requester) + " started. Hold an item and use /trade offer, then /trade confirm.")
				.withStyle(ChatFormatting.GREEN));
		return Optional.empty();
	}

	public void denyTrade(ServerPlayer target, ServerPlayer requester) {
		TradeRequest req = requests.get(target.getUUID());
		if (req != null && req.from().equals(requester.getUUID())) {
			requests.remove(target.getUUID());
		}
	}

	public Optional<String> addOffer(ServerPlayer player, int amount) {
		if (!config.get(EconomySettings.TRADE_ENABLED)) {
			return Optional.of("Trading is turned off.");
		}
		TradeSession session = sessions.get(player.getUUID());
		if (session == null) {
			return Optional.of("You are not in a trade. Use /trade <player> to start one.");
		}
		ItemStack held = player.getMainHandItem();
		if (held.isEmpty()) {
			return Optional.of("Hold the item you want to offer in your main hand.");
		}
		int count = amount <= 0 ? held.getCount() : amount;
		if (count > held.getCount()) {
			return Optional.of("You only hold " + held.getCount() + ".");
		}
		List<ItemStack> offers = session.offersOf(player.getUUID());
		if (offers.size() >= MAX_OFFERS_PER_SIDE) {
			return Optional.of("You can offer at most " + MAX_OFFERS_PER_SIDE + " stacks.");
		}
		offers.add(held.copyWithCount(count));
		session.confirmedA = false;
		session.confirmedB = false;
		session.lastActivityMillis = now();
		notifyTrade(session, player.getUUID(), "Offered " + count + " x " + held.getHoverName().getString()
				+ " (items stay in your inventory until both confirm).", ChatFormatting.GRAY);
		return Optional.empty();
	}

	public Optional<String> clearOffers(ServerPlayer player) {
		TradeSession session = sessions.get(player.getUUID());
		if (session == null) {
			return Optional.of("You are not in a trade.");
		}
		session.offersOf(player.getUUID()).clear();
		session.confirmedA = false;
		session.confirmedB = false;
		session.lastActivityMillis = now();
		notifyTrade(session, player.getUUID(), name(player) + " cleared their offers.", ChatFormatting.GRAY);
		return Optional.empty();
	}

	public Optional<String> confirmTrade(ServerPlayer player) {
		TradeSession session = sessions.get(player.getUUID());
		if (session == null) {
			return Optional.of("You are not in a trade.");
		}
		boolean isA = session.playerA.equals(player.getUUID());
		if (isA) {
			session.confirmedA = true;
		} else {
			session.confirmedB = true;
		}
		session.lastActivityMillis = now();
		if (!(session.confirmedA && session.confirmedB)) {
			notifyTrade(session, player.getUUID(), name(player) + " confirmed. Waiting for the other player...", ChatFormatting.YELLOW);
			return Optional.empty();
		}
		ServerPlayer a = online(session.playerA);
		ServerPlayer b = online(session.playerB);
		if (a == null || b == null || a.isRemoved() || b.isRemoved() || a.isDeadOrDying() || b.isDeadOrDying()) {
			cancelTrade(player, "Trade cancelled: a player is no longer available.");
			return Optional.of("Trade cancelled: a player is no longer available.");
		}
		Optional<String> error = swap(session, a, b);
		if (error.isPresent()) {
			session.confirmedA = false;
			session.confirmedB = false;
			return error;
		}
		removeSession(session);
		return Optional.empty();
	}

	public void cancelTrade(ServerPlayer player, String reason) {
		TradeSession session = sessions.get(player.getUUID());
		if (session == null) {
			return;
		}
		removeSession(session);
		ServerPlayer other = online(session.other(player.getUUID()));
		player.sendSystemMessage(Component.literal(reason).withStyle(ChatFormatting.YELLOW));
		if (other != null) {
			other.sendSystemMessage(Component.literal("Trade with " + name(player) + " cancelled: " + reason).withStyle(ChatFormatting.YELLOW));
		}
	}

	private void removeSession(TradeSession session) {
		sessions.remove(session.playerA);
		sessions.remove(session.playerB);
	}

	private ServerPlayer online(UUID id) {
		ServerPlayer tracked = testPlayers.get(id);
		if (tracked != null) {
			return tracked;
		}
		MinecraftServer srv = server;
		return srv == null ? null : srv.getPlayerList().getPlayer(id);
	}

	private void notifyTrade(TradeSession session, UUID sender, String message, ChatFormatting color) {
		ServerPlayer a = online(session.playerA);
		ServerPlayer b = online(session.playerB);
		if (a != null) {
			a.sendSystemMessage(Component.literal("Trade: " + message).withStyle(color));
		}
		if (b != null && !b.getUUID().equals(sender)) {
			b.sendSystemMessage(Component.literal("Trade: " + message).withStyle(color));
		}
	}

	private Optional<String> swap(TradeSession session, ServerPlayer a, ServerPlayer b) {
		if (!canRemove(a.getInventory(), session.offerA)) {
			return Optional.of(name(a) + " no longer has all offered items.");
		}
		if (!canRemove(b.getInventory(), session.offerB)) {
			return Optional.of(name(b) + " no longer has all offered items.");
		}
		String escrowKey = key("trades/" + UUID.randomUUID().toString().substring(0, 8));
		JsonObject escrow = new JsonObject();
		escrow.addProperty("a", session.playerA.toString());
		escrow.addProperty("a_name", session.nameA);
		escrow.addProperty("b", session.playerB.toString());
		escrow.addProperty("b_name", session.nameB);
		escrow.addProperty("items_a", describe(session.offerA));
		escrow.addProperty("items_b", describe(session.offerB));
		escrow.addProperty("time", now());
		try {
			store.writeNow(escrowKey, escrow);
		} catch (IOException e) {
			MejtaEconomy.log().error("Could not write trade escrow record; trade aborted", e);
			return Optional.of("The trade could not be saved. Nothing was moved.");
		}
		ItemStack[] beforeA = snapshot(a.getInventory());
		ItemStack[] beforeB = snapshot(b.getInventory());
		removeOffers(a.getInventory(), session.offerA);
		removeOffers(b.getInventory(), session.offerB);
		if (!savePlayer(a)) {
			restore(a.getInventory(), beforeA);
			restore(b.getInventory(), beforeB);
			store.delete(escrowKey);
			return Optional.of("The trade could not be saved for " + session.nameA + ". Nothing was moved.");
		}
		if (!savePlayer(b)) {
			restore(a.getInventory(), beforeA);
			restore(b.getInventory(), beforeB);
			savePlayer(a);
			store.delete(escrowKey);
			return Optional.of("The trade could not be saved for " + session.nameB + ". Nothing was moved.");
		}
		// Both players are saved without their offers; hand over the other side's items.
		giveAll(a, session.offerB);
		giveAll(b, session.offerA);
		savePlayer(a);
		savePlayer(b);
		store.delete(escrowKey);

		a.sendSystemMessage(Component.literal("Trade complete with " + session.nameB + ": gave " + describe(session.offerA)
				+ ", received " + describe(session.offerB) + ".").withStyle(ChatFormatting.GREEN));
		b.sendSystemMessage(Component.literal("Trade complete with " + session.nameA + ": gave " + describe(session.offerB)
				+ ", received " + describe(session.offerA) + ".").withStyle(ChatFormatting.GREEN));
		MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaEconomy.ID, "trade.complete")
				.actor(MejtaCoreAPI.actor(a)).target(session.playerB, session.nameB).outcome(AuditOutcome.SUCCESS)
				.detail("gave", describe(session.offerA)).detail("received", describe(session.offerB)).build());
		return Optional.empty();
	}

	private static String describe(List<ItemStack> stacks) {
		if (stacks.isEmpty()) {
			return "nothing";
		}
		StringBuilder b = new StringBuilder();
		for (ItemStack s : stacks) {
			if (b.length() > 0) {
				b.append(", ");
			}
			b.append(s.getCount()).append("x ").append(s.getHoverName().getString());
		}
		return b.toString();
	}

	private boolean savePlayer(ServerPlayer player) {
		try {
			return playerSaver.save(player);
		} catch (RuntimeException e) {
			MejtaEconomy.log().error("Could not save {} after a trade step", player.getGameProfile().name(), e);
			return false;
		}
	}

	private static boolean saveReal(ServerPlayer player) {
		PlayerList list = player.level().getServer().getPlayerList();
		if (list.getPlayer(player.getUUID()) != player) {
			return false;
		}
		((PlayerListInvoker) list).mejtaeconomy$save(player);
		return true;
	}

	private static ItemStack[] snapshot(Inventory inventory) {
		ItemStack[] out = new ItemStack[MAIN_SLOTS];
		for (int i = 0; i < MAIN_SLOTS; i++) {
			out[i] = inventory.getItem(i).copy();
		}
		return out;
	}

	private static void restore(Inventory inventory, ItemStack[] snapshot) {
		for (int i = 0; i < MAIN_SLOTS; i++) {
			inventory.setItem(i, snapshot[i].copy());
		}
	}

	private static boolean canRemove(Inventory inventory, List<ItemStack> offers) {
		ItemStack[] slots = new ItemStack[MAIN_SLOTS];
		for (int i = 0; i < MAIN_SLOTS; i++) {
			slots[i] = inventory.getItem(i).copy();
		}
		for (ItemStack offer : offers) {
			int left = offer.getCount();
			for (int i = MAIN_SLOTS - 1; i >= 0 && left > 0; i--) {
				if (!slots[i].isEmpty() && ItemStack.isSameItemSameComponents(slots[i], offer)) {
					int take = Math.min(left, slots[i].getCount());
					slots[i].shrink(take);
					left -= take;
				}
			}
			if (left > 0) {
				return false;
			}
		}
		return true;
	}

	private static void removeOffers(Inventory inventory, List<ItemStack> offers) {
		for (ItemStack offer : offers) {
			int left = offer.getCount();
			for (int i = MAIN_SLOTS - 1; i >= 0 && left > 0; i--) {
				ItemStack slot = inventory.getItem(i);
				if (!slot.isEmpty() && ItemStack.isSameItemSameComponents(slot, offer)) {
					int take = Math.min(left, slot.getCount());
					slot.shrink(take);
					inventory.setItem(i, slot.isEmpty() ? ItemStack.EMPTY : slot);
					left -= take;
				}
			}
		}
	}

	private static void giveAll(ServerPlayer player, List<ItemStack> stacks) {
		Inventory inventory = player.getInventory();
		for (ItemStack stack : stacks) {
			ItemStack copy = stack.copy();
			inventory.add(copy);
			if (!copy.isEmpty()) {
				player.drop(copy, false);
			}
		}
	}

	/** Expires old trade requests and inactive sessions; called periodically. */
	public void tick() {
		long now = now();
		requests.entrySet().removeIf(e -> e.getValue().expiresMillis() <= now);
		List<TradeSession> stale = new ArrayList<>();
		for (TradeSession session : sessions.values()) {
			if (now - session.lastActivityMillis > config.get(EconomySettings.TRADE_SESSION_MINUTES) * 60_000L) {
				if (!stale.contains(session)) {
					stale.add(session);
				}
			}
		}
		for (TradeSession session : stale) {
			removeSession(session);
			ServerPlayer a = online(session.playerA);
			ServerPlayer b = online(session.playerB);
			if (a != null) {
				a.sendSystemMessage(Component.literal("Trade with " + session.nameB + " expired.").withStyle(ChatFormatting.YELLOW));
			}
			if (b != null) {
				b.sendSystemMessage(Component.literal("Trade with " + session.nameA + " expired.").withStyle(ChatFormatting.YELLOW));
			}
		}
	}
}
