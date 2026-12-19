package com.mejta.mejtacorpse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonElement;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditActor;
import com.mejta.mejtacore.api.audit.AuditEntry;
import com.mejta.mejtacore.api.audit.AuditOutcome;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.menu.MenuIcons;
import com.mejta.mejtacore.api.notify.Notification;
import com.mejta.mejtacore.api.notify.Severity;
import com.mejta.mejtacorpse.data.Access;
import com.mejta.mejtacorpse.data.BackupStore;
import com.mejta.mejtacorpse.data.CorpseRecord;
import com.mejta.mejtacorpse.data.CorpseStore;
import com.mejta.mejtacorpse.data.CorpseXp;
import com.mejta.mejtacorpse.data.DeathBackup;
import com.mejta.mejtacorpse.data.PendingRestore;
import com.mejta.mejtacorpse.data.RestoreQueue;
import com.mejta.mejtacorpse.data.SlotLayout;
import com.mejta.mejtacorpse.menu.CorpseMenu;
import com.mejta.mejtacorpse.mixin.PlayerListInvoker;
import com.mejta.mejtacorpse.menu.LiveCorpse;
import com.mejta.mejtacorpse.util.ItemJson;
import com.mejta.mejtacorpse.world.CorpseEntities;

/**
 * Creates, opens, repairs and removes corpses. Server thread only.
 *
 * <p><b>Death without duplication.</b> When a player dies with items:
 * <ol>
 * <li>the corpse is written to disk as {@link CorpseRecord.State#PENDING}, holding the items;</li>
 * <li>the items are removed from the player's inventory and <em>the player is saved</em>;</li>
 * <li>the corpse is written again as {@link CorpseRecord.State#ACTIVE}; only now can it be opened.</li>
 * </ol>
 * If the server stops between 1 and 3, the corpse stays pending. When its owner next joins, their
 * inventory shows which side was saved: if they still hold the items, the death was never saved and the
 * corpse is deleted; otherwise the corpse becomes active. The items are never in both places.
 */
public final class CorpseManager {
	/** Writes a player's save file; throws {@link IllegalStateException} if that is impossible. */
	@FunctionalInterface
	public interface PlayerSaver {
		void save(ServerPlayer player);
	}

	/**
	 * The game's own save of the dying player only (as {@code saveAll} saves each player), so a death
	 * does not write every online player's files. The player must be in the player list, which a dying
	 * player always is.
	 */
	public static final PlayerSaver SAVE_PLAYER = player -> {
		PlayerList list = player.level().getServer().getPlayerList();
		if (list.getPlayer(player.getUUID()) != player) {
			throw new IllegalStateException(player.getGameProfile().name() + " is not in the player list");
		}
		((PlayerListInvoker) list).mejtacorpse$save(player);
	};

	static final int BUTTON_INFO = 45;
	static final int BUTTON_TAKE_ALL = 49;
	static final int BUTTON_CLOSE = 53;

	private final ConfigHandle config;
	private final CorpseStore store;
	private final CorpseBackups backups;
	private final RestoreQueue restoreQueue;
	private final Map<String, LiveCorpse> live = new HashMap<>();
	/** Corpse entities MejtaCorpse itself removes: their removal must not trigger a repair. */
	private final Set<UUID> ownRemovals = ConcurrentHashMap.newKeySet();
	private final Set<String> repairs = ConcurrentHashMap.newKeySet();
	private volatile MinecraftServer server;

	public CorpseManager(ConfigHandle config, CorpseStore store, BackupStore backupStore) {
		this.config = config;
		this.store = store;
		this.restoreQueue = new RestoreQueue(store.raw());
		this.backups = new CorpseBackups(config, backupStore, store, restoreQueue);
	}

	public CorpseStore store() {
		return store;
	}

	public CorpseBackups backups() {
		return backups;
	}

	public RestoreQueue restoreQueue() {
		return restoreQueue;
	}

	// ---------------------------------------------------------------- death

	/**
	 * Moves the dying player's items into a new corpse. Returns false if there was nothing to move or it
	 * could not be done safely; the game then drops whatever is left, as in vanilla.
	 */
	public boolean capture(ServerPlayer player, PlayerSaver saver) {
		if (!config.get(CorpseSettings.ENABLED)) {
			return false;
		}
		MinecraftServer srv = player.level().getServer();
		HolderLookup.Provider registries = srv.registryAccess();
		Inventory inventory = player.getInventory();
		Map<Integer, JsonElement> items = new TreeMap<>();
		int size = Math.min(inventory.getContainerSize(), SlotLayout.MAX_INVENTORY_SLOTS);
		for (int slot = 0; slot < size; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				continue;
			}
			try {
				items.put(slot, ItemJson.encode(registries, stack));
			} catch (RuntimeException e) {
				// Left in the inventory: it drops as in vanilla.
				MejtaCorpse.log().warn("Could not store {} in {}'s corpse; it drops instead", ItemJson.describe(stack),
						player.getGameProfile().name(), e);
			}
		}
		boolean xpEnabled = config.get(CorpseSettings.XP_ENABLED);
		int xpLevel = xpEnabled ? Math.max(0, player.experienceLevel) : 0;
		float xpProgress = xpEnabled ? Math.max(0.0f, Math.min(1.0f, player.experienceProgress)) : 0.0f;
		int xpTotal = xpEnabled ? Math.max(0, player.totalExperience) : 0;
		boolean hasXp = xpLevel > 0 || xpProgress > 0.0f || xpTotal > 0;
		if (items.isEmpty() && !hasXp) {
			return false;
		}
		ServerLevel level = player.level();
		boolean remote = CorpseEntities.overVoid(level, player.getX(), player.getY(), player.getZ());
		CorpseRecord pending = CorpseRecord.pending(store.newId(), player.getUUID(), player.getGameProfile().name(),
				System.currentTimeMillis(), level.dimension().identifier().toString(), player.getX(), player.getY(), player.getZ(),
				player.getYRot(), remote, items, CorpseEntities.skinOf(player), xpLevel, xpProgress, xpTotal);

		// 1. The corpse with the items and experience, on disk.
		try {
			store.saveNow(pending);
		} catch (IOException e) {
			MejtaCorpse.log().error("Could not save {}'s corpse; their items drop instead", player.getGameProfile().name(), e);
			return false;
		}
		// 2. The items out of the inventory, experience cleared, and the player's save without them.
		Map<Integer, ItemStack> removed = new HashMap<>();
		for (int slot : items.keySet()) {
			removed.put(slot, inventory.getItem(slot));
			inventory.setItem(slot, ItemStack.EMPTY);
		}
		int oldLevel = player.experienceLevel;
		float oldProgress = player.experienceProgress;
		int oldTotal = player.totalExperience;
		if (hasXp) {
			player.experienceLevel = 0;
			player.experienceProgress = 0.0f;
			player.totalExperience = 0;
		}
		try {
			saver.save(player);
		} catch (RuntimeException e) {
			removed.forEach(inventory::setItem);
			player.experienceLevel = oldLevel;
			player.experienceProgress = oldProgress;
			player.totalExperience = oldTotal;
			store.delete(pending.id());
			MejtaCorpse.log().error("Could not save {} after moving their items; the items drop instead", player.getGameProfile().name(), e);
			return false;
		}
		// 3. Active.
		activate(srv, pending);
		if (config.get(CorpseSettings.COMPASS_ENABLED)) {
			player.setLastDeathLocation(Optional.of(GlobalPos.of(level.dimension(), BlockPos.containing(pending.x(), pending.y(), pending.z()))));
		}
		if (config.get(CorpseSettings.DEATH_MESSAGE)) {
			CorpseRecord current = store.get(pending.id()).orElse(pending);
			player.sendSystemMessage(describe(current, true, mayOpenRemotely(player, current), hasClickableCoords(player),
					MejtaCoreAPI.hasPermission(player, CorpsePermissions.ADMIN)));
		}
		return true;
	}

	private void activate(MinecraftServer srv, CorpseRecord pending) {
		CorpseRecord active = pending.withState(CorpseRecord.State.ACTIVE);
		try {
			store.saveNow(active);
		} catch (IOException e) {
			MejtaCorpse.log().error("Could not activate corpse {}; it is completed when {} next joins", pending.id(), pending.ownerName(), e);
			return;
		}
		backups.take(active);
		spawnEntities(srv, active);
	}

	private void spawnEntities(MinecraftServer srv, CorpseRecord corpse) {
		Optional<CorpseRecord> spawned = CorpseEntities.spawn(srv, corpse, config.get(CorpseSettings.SHOW_SKIN), config.get(CorpseSettings.SHOW_NAME),
				config.get(CorpseSettings.SHOW_ARMOR));
		if (spawned.isPresent()) {
			// Only the entities change: the items are taken from the stored record as it is now.
			store.get(corpse.id()).ifPresent(current -> store.saveLater(current.withEntities(spawned.get().body(), spawned.get().hitbox())));
		} else {
			MejtaCorpse.log().warn("Could not place the entities of corpse {} in {}; it can still be opened with /corpse open {}",
					corpse.id(), corpse.dimension(), corpse.id());
		}
	}

	/** On join: finishes the owner's corpses that a stop interrupted (see the class description). */
	public void onJoin(ServerPlayer player) {
		HolderLookup.Provider registries = player.level().getServer().registryAccess();
		Inventory inventory = player.getInventory();
		for (CorpseRecord corpse : store.ofOwner(player.getUUID())) {
			if (corpse.state() != CorpseRecord.State.PENDING) {
				continue;
			}
			boolean itemsHeld = corpse.items().entrySet().stream().allMatch(e -> e.getKey() < inventory.getContainerSize()
					&& ItemJson.matches(registries, inventory.getItem(e.getKey()), e.getValue()));
			boolean xpHeld = !corpse.hasXp() || (player.experienceLevel == corpse.xpLevel()
					&& Math.abs(player.experienceProgress - corpse.xpProgress()) < 1e-4f
					&& player.totalExperience == corpse.xpTotal());
			boolean stillHeld = itemsHeld && xpHeld;
			if (stillHeld) {
				store.delete(corpse.id());
				MejtaCorpse.log().info("Discarded unfinished corpse {}: {} still has its items and experience (their death was not saved)",
						corpse.id(), corpse.ownerName());
			} else {
				activate(player.level().getServer(), corpse);
				MejtaCorpse.log().info("Completed corpse {} of {}", corpse.id(), corpse.ownerName());
			}
		}
		deliverQueued(player);
		backups.pruneOld(player.getUUID());
	}

	/** Delivers offline backup restores and queued corpse experience once the player is online. */
	public void deliverQueued(ServerPlayer player) {
		for (PendingRestore pending : restoreQueue.ofOwner(player.getUUID())) {
			if (pending.delivered()) {
				restoreQueue.delete(pending);
				continue;
			}
			try {
				restoreQueue.saveNow(pending.withDelivered(true));
			} catch (IOException e) {
				MejtaCorpse.log().error("Could not mark queued restore {} of {} as delivered; trying again next join", pending.id(),
						pending.ownerName(), e);
				continue;
			}
			int stacks = 0;
			int dropped = 0;
			if (pending.hasItems()) {
				Map<Integer, ItemStack> decoded = new TreeMap<>();
				for (Map.Entry<Integer, JsonElement> e : pending.items().entrySet()) {
					ItemJson.decode(player.level().getServer().registryAccess(), e.getValue()).filter(s -> !s.isEmpty())
							.ifPresent(s -> decoded.put(e.getKey(), s));
				}
				stacks = decoded.size();
				dropped = CorpseBackups.give(player, decoded);
			}
			if (pending.hasXp()) {
				CorpseXp.restore(player, pending.xpLevel(), pending.xpProgress(), pending.xpTotal());
			}
			try {
				SAVE_PLAYER.save(player);
			} catch (RuntimeException e) {
				MejtaCorpse.log().warn("Could not save {} after delivering queued restore {}", pending.ownerName(), pending.id(), e);
			}
			restoreQueue.delete(pending);
			if ("corpse_xp".equals(pending.source())) {
				player.sendSystemMessage(Component.literal("Your experience from your corpse has been restored.").withStyle(ChatFormatting.GREEN));
			} else {
				player.sendSystemMessage(Component.literal("Staff restored " + stacks + " stack(s)"
						+ (pending.hasXp() ? " and your experience" : "") + " from your death backup #" + pending.id()
						+ (dropped > 0 ? "; " + dropped + " stack(s) did not fit and lie at your feet" : "") + ".")
						.withStyle(ChatFormatting.GREEN));
			}
		}
	}

	/**
	 * Restores a corpse's stored experience to its owner (online now, or queued for their next join) and
	 * clears it from the stored corpse first so it can never be restored twice.
	 */
	private void returnCorpseXp(CorpseRecord corpse) {
		CorpseRecord current = store.get(corpse.id()).orElse(corpse);
		if (!current.hasXp()) {
			return;
		}
		try {
			store.saveNow(current.withoutXp());
		} catch (IOException e) {
			MejtaCorpse.log().error("Could not clear stored experience from corpse {}; it stays on the corpse", corpse.id(), e);
			return;
		}
		MinecraftServer srv = server;
		ServerPlayer owner = srv == null ? null : srv.getPlayerList().getPlayer(current.owner());
		if (owner != null && !owner.isRemoved() && !owner.isDeadOrDying()) {
			CorpseXp.restore(owner, current.xpLevel(), current.xpProgress(), current.xpTotal());
			try {
				SAVE_PLAYER.save(owner);
			} catch (RuntimeException e) {
				MejtaCorpse.log().warn("Could not save {} after restoring corpse experience", current.ownerName(), e);
			}
			owner.sendSystemMessage(Component.literal("Your experience from your corpse has been restored.").withStyle(ChatFormatting.GREEN));
			return;
		}
		PendingRestore pending = new PendingRestore("xp-" + current.id(), current.owner(), current.ownerName(), current.createdMillis(),
				"corpse_xp", Map.of(), current.xpLevel(), current.xpProgress(), current.xpTotal(), false);
		try {
			restoreQueue.saveNow(pending);
		} catch (IOException e) {
			MejtaCorpse.log().error("Could not queue corpse {} experience for {}; it was lost", current.id(), current.ownerName(), e);
		}
	}

	// ---------------------------------------------------------------- opening

	private boolean mayOpenRemotely(ServerPlayer player, CorpseRecord corpse) {
		if (MejtaCoreAPI.hasPermission(player, CorpsePermissions.ADMIN)) {
			return true;
		}
		return corpse.owner().equals(player.getUUID()) && MejtaCoreAPI.hasPermission(player, CorpsePermissions.USE)
				&& (corpse.remote() || config.get(CorpseSettings.OWNER_REMOTE_OPEN));
	}

	/** A right-click on a corpse entity. */
	public InteractionResult onUse(ServerPlayer player, Entity entity, InteractionHand hand) {
		Optional<CorpseRecord> corpse = store.ofEntity(entity.getUUID());
		if (corpse.isEmpty()) {
			if (store.takeRetired(entity.getUUID())) {
				removeEntity(entity);
				return InteractionResult.SUCCESS;
			}
			return InteractionResult.PASS;
		}
		if (hand != InteractionHand.MAIN_HAND) {
			if (config.get(CorpseSettings.CARRYON_IMMUNITY) && player.isShiftKeyDown() && player.getItemInHand(hand).isEmpty()) {
				return InteractionResult.FAIL;
			}
			return InteractionResult.SUCCESS;
		}
		if (player.containerMenu instanceof CorpseMenu menu && menu.corpse().record().id().equals(corpse.get().id())) {
			return InteractionResult.SUCCESS;
		}
		boolean opened = open(player, corpse.get(), false);
		if (!opened && config.get(CorpseSettings.CARRYON_IMMUNITY) && player.isShiftKeyDown() && player.getMainHandItem().isEmpty()) {
			return InteractionResult.FAIL;
		}
		return InteractionResult.SUCCESS;
	}

	/** Whether the entity shows a corpse (and so cannot be hit). */
	public boolean isCorpseEntity(Entity entity) {
		return store.ofEntity(entity.getUUID()).isPresent();
	}

	/**
	 * Opens the corpse's menu if the player may. {@code remote}: from a command, without being near it.
	 * Returns whether it opened.
	 */
	public boolean open(ServerPlayer viewer, CorpseRecord corpse, boolean remote) {
		if (corpse.state() != CorpseRecord.State.ACTIVE) {
			viewer.sendSystemMessage(Component.literal("This corpse is not ready yet.").withStyle(ChatFormatting.RED));
			return false;
		}
		long now = System.currentTimeMillis();
		int publicAfter = config.get(CorpseSettings.PUBLIC_AFTER_MINUTES);
		Access.Decision decision = Access.decide(viewer.getUUID(), corpse, MejtaCoreAPI.hasPermission(viewer, CorpsePermissions.OPEN_ANY),
				publicAfter, now);
		if (decision == Access.Decision.OWNER && !MejtaCoreAPI.hasPermission(viewer, CorpsePermissions.USE)) {
			decision = Access.Decision.DENIED;
		}
		if (decision == Access.Decision.DENIED) {
			long wait = Access.untilPublic(corpse, publicAfter, now);
			viewer.sendSystemMessage(Component.literal("This is " + corpse.ownerName() + "'s corpse." + (wait > 0
					? " Anyone may open it in " + minutes(wait) + "." : "")).withStyle(ChatFormatting.RED));
			return false;
		}
		if (remote && !mayOpenRemotely(viewer, corpse)) {
			viewer.sendSystemMessage(Component.literal("Go to the corpse to open it.").withStyle(ChatFormatting.RED));
			return false;
		}
		LiveCorpse lc = live.get(corpse.id());
		if (lc == null) {
			lc = new LiveCorpse(store, viewer.level().getServer().registryAccess(), corpse);
			setIcons(lc);
			live.put(corpse.id(), lc);
		}
		if (lc.broken()) {
			viewer.sendSystemMessage(Component.literal("This corpse is locked after a save error. Staff have been told.").withStyle(ChatFormatting.RED));
			return false;
		}
		LiveCorpse opened = lc;
		viewer.openMenu(new SimpleMenuProvider((id, inventory, p) -> {
			opened.addViewer();
			return new CorpseMenu(id, inventory, opened, remote);
		}, Component.literal(corpse.ownerName() + "'s corpse")));
		if (decision == Access.Decision.STAFF) {
			audit("corpse.open", viewer, corpse, Map.of("remote", remote));
		}
		return true;
	}

	private void setIcons(LiveCorpse lc) {
		CorpseRecord r = lc.record();
		ItemStack filler = MenuIcons.of(Items.GRAY_STAINED_GLASS_PANE, Component.literal(" "));
		for (int slot = SlotLayout.SIZE; slot < LiveCorpse.SLOTS; slot++) {
			lc.setIcon(slot, filler.copy());
		}
		lc.setIcon(BUTTON_INFO, MenuIcons.of(Items.PAPER, Component.literal(r.ownerName() + "'s corpse").withStyle(ChatFormatting.GOLD),
				MenuIcons.line("Died at " + where(r)),
				MenuIcons.line(minutes(System.currentTimeMillis() - r.createdMillis()) + " ago"),
				MenuIcons.line("ID " + r.id())));
		lc.setIcon(BUTTON_TAKE_ALL, MenuIcons.of(Items.CHEST, Component.literal("Take all").withStyle(ChatFormatting.GREEN),
				MenuIcons.line("Moves every item into your inventory."),
				MenuIcons.line("The owner gets each item back in its old slot.")));
		lc.setIcon(BUTTON_CLOSE, MenuIcons.of(Items.BARRIER, Component.literal("Close").withStyle(ChatFormatting.RED)));
	}

	public void buttonClicked(CorpseMenu menu, int slot, Player player) {
		if (slot == BUTTON_TAKE_ALL) {
			menu.takeAll(player, menu.corpse().record().owner().equals(player.getUUID()));
			if (menu.corpse().holdsNothing() && player instanceof ServerPlayer sp) {
				sp.closeContainer();
			}
		} else if (slot == BUTTON_CLOSE && player instanceof ServerPlayer sp) {
			sp.closeContainer();
		}
	}

	/** After items moved: the body shows the armour the corpse holds now. */
	public void itemsChanged(LiveCorpse lc) {
		MinecraftServer srv = server;
		if (srv == null) {
			return;
		}
		store.get(lc.record().id()).ifPresent(corpse -> CorpseEntities.find(srv, corpse, corpse.body())
				.filter(e -> e instanceof LivingEntity)
				.ifPresent(e -> CorpseEntities.dress((LivingEntity) e, corpse, srv.registryAccess(), config.get(CorpseSettings.SHOW_ARMOR))));
	}

	public boolean stillValid(CorpseMenu menu, Player player) {
		LiveCorpse lc = menu.corpse();
		CorpseRecord r = lc.record();
		if (lc.broken() || store.get(r.id()).isEmpty()) {
			return false;
		}
		if (menu.remote()) {
			return true;
		}
		int max = config.get(CorpseSettings.MAX_DISTANCE);
		return player.level().dimension().identifier().toString().equals(r.dimension())
				&& player.distanceToSqr(r.x(), Math.max(r.y(), player.level().getMinY() + 1), r.z()) <= (double) max * max;
	}

	public void closed(CorpseMenu menu, Player player) {
		LiveCorpse lc = menu.corpse();
		CorpseRecord r = lc.record();
		boolean owner = r.owner().equals(player.getUUID());
		if (menu.taken() > 0) {
			backups.record(r, owner ? DeathBackup.Kind.TAKEN_BY_OWNER : DeathBackup.Kind.TAKEN_BY_OTHER, player.getGameProfile().name(),
					menu.taken(), "");
		}
		if (menu.taken() > 0 && !owner && config.get(CorpseSettings.AUDIT_LOOTING) && player instanceof ServerPlayer sp) {
			audit("corpse.loot", sp, r, Map.of("items_taken", menu.taken()));
		}
		if (lc.removeViewer() > 0 || lc.broken()) {
			return; // a broken corpse stays loaded (and locked) until the server restarts
		}
		live.remove(r.id());
		if (lc.holdsNothing()) {
			CorpseRecord latest = store.get(r.id()).orElse(r);
			returnCorpseXp(latest);
			finish(latest);
		}
	}

	/** A save failed after items moved: lock the corpse and tell staff. */
	public void broke(LiveCorpse lc) {
		CorpseRecord r = lc.record();
		MejtaCorpse.log().error("Corpse {} of {} is locked: its items could not be saved", r.id(), r.ownerName());
		MinecraftServer srv = server;
		if (srv != null) {
			for (ServerPlayer p : srv.getPlayerList().getPlayers()) {
				if (p.containerMenu instanceof CorpseMenu menu && menu.corpse() == lc) {
					p.closeContainer();
					p.sendSystemMessage(Component.literal("This corpse could not be saved and is locked. Staff have been told.")
							.withStyle(ChatFormatting.RED));
				}
			}
		}
		MejtaCoreAPI.notifications().publish(Notification.builder(MejtaCorpse.ID, "mejtacorpse.error")
				.severity(Severity.CRITICAL)
				.title("Corpse locked")
				.message("The corpse " + r.id() + " of " + r.ownerName() + " could not be saved and is locked until a restart. Check the disk and the server log.")
				.field("corpse", r.id())
				.inGameAudience(CorpsePermissions.OPEN_ANY)
				.build());
	}

	// ---------------------------------------------------------------- entities

	/** An entity was loaded: one left over from a removed or replaced corpse is removed. */
	public void onEntityLoad(Entity entity) {
		if (store.takeRetired(entity.getUUID())) {
			removeEntity(entity);
		}
	}

	/** A corpse entity was killed or removed by something else: put the corpse's entities back. */
	public void onEntityUnload(Entity entity) {
		if (ownRemovals.remove(entity.getUUID())) {
			return;
		}
		Entity.RemovalReason reason = entity.getRemovalReason();
		if (reason == null || !reason.shouldDestroy()) {
			return;
		}
		store.ofEntity(entity.getUUID()).filter(c -> c.state() == CorpseRecord.State.ACTIVE).ifPresent(c -> repairs.add(c.id()));
	}

	/** Removes the corpse entity if it is loaded, else remembers to remove it when it loads. */
	private void removeOrRetire(MinecraftServer srv, CorpseRecord corpse, UUID entity) {
		if (entity == null) {
			return;
		}
		Optional<Entity> loaded = CorpseEntities.find(srv, corpse, entity);
		if (loaded.isPresent()) {
			removeEntity(loaded.get());
		} else {
			store.retire(entity);
		}
	}

	private void removeEntity(Entity entity) {
		ownRemovals.add(entity.getUUID());
		entity.discard();
	}

	private void repair(MinecraftServer srv, String id) {
		Optional<CorpseRecord> corpse = store.get(id);
		if (corpse.isEmpty() || corpse.get().state() != CorpseRecord.State.ACTIVE) {
			return;
		}
		for (UUID old : new UUID[] {corpse.get().body(), corpse.get().hitbox()}) {
			removeOrRetire(srv, corpse.get(), old);
		}
		spawnEntities(srv, corpse.get().withEntities(null, null));
		MejtaCorpse.log().info("Put back the entities of corpse {} of {}", id, corpse.get().ownerName());
	}

	/** Removes an empty corpse: its record and its entities. */
	void finish(CorpseRecord stale) {
		CorpseRecord corpse = store.get(stale.id()).orElse(stale);
		live.remove(corpse.id());
		store.delete(corpse.id());
		MinecraftServer srv = server;
		if (srv != null) {
			for (UUID e : new UUID[] {corpse.body(), corpse.hitbox()}) {
				removeOrRetire(srv, corpse, e);
			}
		}
	}

	// ---------------------------------------------------------------- lifecycle

	public void serverStarted(MinecraftServer srv) {
		server = srv;
		List<String> damaged = store.load();
		for (String key : damaged) {
			MejtaCorpse.log().error("Damaged corpse record {} was skipped; it is kept on disk for inspection", key);
		}
		int spawned = 0;
		for (CorpseRecord corpse : store.all()) {
			if (corpse.state() == CorpseRecord.State.ACTIVE && corpse.body() == null) {
				spawnEntities(srv, corpse);
				spawned++;
			}
		}
		MejtaCorpse.log().info("{} corpse(s) loaded{}", store.size(), spawned > 0 ? ", entities placed for " + spawned : "");
	}

	public void serverStopped() {
		server = null;
		live.clear();
		ownRemovals.clear();
		repairs.clear();
		store.clear();
	}

	/** Every server tick: repairs; every 5 ticks: CarryOn/position guard; every 10 ticks: compass HUD; every 5 seconds: expiry. */
	public void tick(MinecraftServer srv) {
		if (!repairs.isEmpty()) {
			for (String id : List.copyOf(repairs)) {
				repairs.remove(id);
				repair(srv, id);
			}
		}
		int ticks = srv.getTickCount();
		if (ticks % 5 == 0 && config.get(CorpseSettings.CARRYON_IMMUNITY)) {
			guardCorpsePositions(srv);
		}
		if (ticks % 10 == 0 && config.get(CorpseSettings.COMPASS_ENABLED) && config.get(CorpseSettings.COMPASS_ACTIONBAR_HUD)) {
			tickCompassHud(srv);
		}
		if (ticks % 100 == 0) {
			expire(srv);
		}
	}

	/** Dismounts any corpse entity that somehow started riding and snaps moved corpse entities back to death coords. */
	private void guardCorpsePositions(MinecraftServer srv) {
		for (CorpseRecord corpse : store.all()) {
			if (corpse.state() != CorpseRecord.State.ACTIVE) {
				continue;
			}
			Optional<ServerLevel> levelOpt = CorpseEntities.level(srv, corpse);
			if (levelOpt.isEmpty()) {
				continue;
			}
			ServerLevel level = levelOpt.get();
			double ty = Math.max(corpse.y(), level.getMinY() + 1);
			guardEntity(level, corpse.body(), corpse.x(), ty, corpse.z(), corpse.yaw(), true);
			guardEntity(level, corpse.hitbox(), corpse.x(), ty, corpse.z(), corpse.yaw(), false);
		}
	}

	private static void guardEntity(ServerLevel level, UUID entityId, double tx, double ty, double tz, float yaw, boolean restoreYaw) {
		if (entityId == null) {
			return;
		}
		Entity entity = level.getEntity(entityId);
		if (entity == null || entity.isRemoved()) {
			return;
		}
		boolean displaced = entity.isPassenger() || entity.distanceToSqr(tx, ty, tz) > 0.25;
		if (!displaced) {
			return;
		}
		if (entity.isPassenger()) {
			entity.stopRiding();
		}
		entity.setDeltaMovement(Vec3.ZERO);
		entity.teleportTo(tx, ty, tz);
		if (restoreYaw) {
			entity.setYRot(yaw);
			entity.setYHeadRot(yaw);
			entity.setYBodyRot(yaw);
		}
	}

	/** Updates the action-bar Recovery Compass HUD for players holding a Recovery Compass with {@code mejtacorpse.compass}. */
	private void tickCompassHud(MinecraftServer srv) {
		for (ServerPlayer player : srv.getPlayerList().getPlayers()) {
			if (!player.getMainHandItem().is(Items.RECOVERY_COMPASS) && !player.getOffhandItem().is(Items.RECOVERY_COMPASS)) {
				continue;
			}
			if (!MejtaCoreAPI.hasPermission(player, CorpsePermissions.COMPASS)) {
				continue;
			}
			List<CorpseRecord> own = store.ofOwner(player.getUUID());
			if (own.isEmpty()) {
				continue;
			}
			String dim = player.level().dimension().identifier().toString();
			CompassTracker.findNearestActive(own, dim, player.getX(), player.getY(), player.getZ())
					.ifPresent(corpse -> player.sendOverlayMessage(
							CompassTracker.formatHud(corpse, dim, player.getX(), player.getY(), player.getZ())));
		}
	}

	/** Points the player's Recovery Compass and prints distance & direction to their latest active corpse. */
	public int showCompass(ServerPlayer player) {
		if (!config.get(CorpseSettings.COMPASS_ENABLED)) {
			player.sendSystemMessage(Component.literal("Corpse compass tracking is currently disabled.").withStyle(ChatFormatting.RED));
			return 0;
		}
		Optional<CorpseRecord> latest = CompassTracker.findLatestActive(store.ofOwner(player.getUUID()));
		if (latest.isEmpty()) {
			player.sendSystemMessage(Component.literal("You have no active corpses to track.").withStyle(ChatFormatting.GRAY));
			return 0;
		}
		CorpseRecord corpse = latest.get();
		CorpseEntities.level(player.level().getServer(), corpse).ifPresent(lvl ->
				player.setLastDeathLocation(Optional.of(GlobalPos.of(lvl.dimension(), BlockPos.containing(corpse.x(), corpse.y(), corpse.z())))));
		String dim = player.level().dimension().identifier().toString();
		boolean clickable = hasClickableCoords(player);
		MutableComponent msg;
		if (corpse.dimension().equals(dim)) {
			int dist = CompassTracker.distanceBlocks(player.getX(), player.getY(), player.getZ(), corpse.x(), corpse.y(), corpse.z());
			String dir = CompassTracker.cardinalDirection(player.getX(), player.getZ(), corpse.x(), corpse.z());
			String bearing = dir.equals("HERE") ? dist + "m away" : dist + "m " + dir;
			msg = Component.literal("Latest corpse: ").withStyle(ChatFormatting.GRAY)
					.append(Component.literal(bearing).withStyle(ChatFormatting.AQUA))
					.append(Component.literal(" at ").withStyle(ChatFormatting.GRAY))
					.append(CompassTracker.formatCoords(corpse, clickable));
		} else {
			msg = Component.literal("Latest corpse is in another dimension at ").withStyle(ChatFormatting.GRAY)
					.append(CompassTracker.formatCoords(corpse, clickable));
		}
		if (clickable) {
			msg.append(Component.literal(" ")).append(CompassTracker.coordsButton(corpse));
		}
		player.sendSystemMessage(msg);
		return 1;
	}

	/** Shares a corpse's location as a clickable waypoint line, to one online player or everyone. */
	public int shareWaypoint(ServerPlayer sender, CorpseRecord corpse, ServerPlayer target) {
		MutableComponent line = Component.literal("[Corpse waypoint] ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(sender.getGameProfile().name() + " shared ").withStyle(ChatFormatting.GRAY))
				.append(Component.literal(corpse.ownerName() + "'s corpse: ").withStyle(ChatFormatting.AQUA))
				.append(CompassTracker.formatCoords(corpse, true))
				.append(Component.literal(" ")).append(CompassTracker.coordsButton(corpse));
		MinecraftServer srv = server;
		if (srv == null) {
			return 0;
		}
		if (target != null) {
			target.sendSystemMessage(line);
			sender.sendSystemMessage(Component.literal("Shared corpse waypoint with " + target.getGameProfile().name() + ".")
					.withStyle(ChatFormatting.GREEN));
			return 1;
		}
		int count = 0;
		for (ServerPlayer online : srv.getPlayerList().getPlayers()) {
			online.sendSystemMessage(line);
			count++;
		}
		return count;
	}

	boolean hasClickableCoords(ServerPlayer player) {
		return !config.get(CorpseSettings.DEATH_COORDS_REQUIRE_PERM)
				|| MejtaCoreAPI.hasPermission(player, CorpsePermissions.DEATH_COORDS);
	}

	private void expire(MinecraftServer srv) {
		int minutes = config.get(CorpseSettings.EXPIRE_MINUTES);
		if (minutes <= 0) {
			return;
		}
		long now = System.currentTimeMillis();
		for (CorpseRecord corpse : store.all()) {
			if (corpse.state() != CorpseRecord.State.ACTIVE || live.containsKey(corpse.id()) || !Access.expired(corpse, minutes, now)) {
				continue;
			}
			Optional<ServerLevel> level = CorpseEntities.level(srv, corpse);
			BlockPos pos = BlockPos.containing(corpse.x(), Math.max(corpse.y(), level.map(l -> l.getMinY() + 1).orElse(0)), corpse.z());
			if (level.isEmpty() || !level.get().isLoaded(pos)) {
				continue; // expires once someone is near enough for its chunk to be loaded
			}
			boolean drop = config.get(CorpseSettings.EXPIRE_ACTION) == CorpseSettings.ExpireAction.DROP_ITEMS;
			List<ItemStack> stacks = new ArrayList<>();
			for (JsonElement json : corpse.items().values()) {
				ItemJson.decode(srv.registryAccess(), json).filter(s -> !s.isEmpty()).ifPresent(stacks::add);
			}
			// Emptied on disk first: a crash after this loses the items instead of keeping them twice.
			try {
				store.saveNow(corpse.withItems(Map.of()));
			} catch (IOException e) {
				MejtaCorpse.log().error("Could not expire corpse {}", corpse.id(), e);
				continue;
			}
			if (drop) {
				for (ItemStack stack : stacks) {
					level.get().addFreshEntity(new ItemEntity(level.get(), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack));
				}
			}
			returnCorpseXp(corpse);
			finish(store.get(corpse.id()).orElse(corpse));
			backups.record(corpse, DeathBackup.Kind.EXPIRED, "", stacks.stream().mapToInt(ItemStack::getCount).sum(), drop ? "dropped" : "deleted");
			MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaCorpse.ID, "corpse.expire")
					.actor(AuditActor.system(MejtaCorpse.ID))
					.target(corpse.owner(), corpse.ownerName())
					.outcome(AuditOutcome.SUCCESS)
					.detail("corpse", corpse.id())
					.detail("action", drop ? "dropped" : "deleted")
					.detail("stacks", stacks.size())
					.build());
		}
	}

	// ---------------------------------------------------------------- text

	static String where(CorpseRecord r) {
		return where(r.dimension(), r.x(), r.y(), r.z());
	}

	static String where(String dimension, double x, double y, double z) {
		String dim = dimension.startsWith("minecraft:") ? dimension.substring(10) : dimension;
		return (long) Math.floor(x) + ", " + (long) Math.floor(y) + ", " + (long) Math.floor(z) + " (" + dim + ")";
	}

	static String minutes(long millis) {
		long m = millis / 60_000;
		if (m < 1) {
			return "less than a minute";
		}
		if (m < 120) {
			return m + " min";
		}
		return m / 60 + " h";
	}

	/** One line about a corpse, with an [Open] button where it can be opened from afar. */
	MutableComponent describe(CorpseRecord r, boolean justDied, boolean openButton) {
		return describe(r, justDied, openButton, false, false);
	}

	/**
	 * One line about a corpse, optionally with clickable copy-to-clipboard coordinates, {@code [Coords]},
	 * {@code [Open]}, and {@code [TP]} buttons.
	 */
	public static MutableComponent describe(CorpseRecord r, boolean justDied, boolean openButton, boolean clickableCoords, boolean tpButton) {
		int stacks = r.items().size();
		MutableComponent line = Component.literal(justDied ? "Your items are in your corpse at " : "#" + r.id() + "  ").withStyle(ChatFormatting.GRAY)
				.append(CompassTracker.formatCoords(r, clickableCoords))
				.append(Component.literal(justDied ? "." : "  " + stacks + " stack(s)" + (r.hasXp() ? " + XP" : "") + ", "
						+ minutes(System.currentTimeMillis() - r.createdMillis()) + " ago").withStyle(ChatFormatting.GRAY));
		if (r.state() == CorpseRecord.State.PENDING) {
			line.append(Component.literal(" (being prepared)").withStyle(ChatFormatting.DARK_GRAY));
		} else {
			if (clickableCoords) {
				line.append(Component.literal(" ")).append(CompassTracker.coordsButton(r));
			}
			if (openButton) {
				line.append(Component.literal(" ")).append(Component.literal("[Open]").withStyle(style -> style.withColor(ChatFormatting.AQUA)
						.withClickEvent(new ClickEvent.RunCommand("/corpse open " + r.id()))
						.withHoverEvent(new HoverEvent.ShowText(Component.literal("/corpse open " + r.id())))));
			}
			if (tpButton) {
				line.append(Component.literal(" ")).append(Component.literal("[TP]").withStyle(style -> style.withColor(ChatFormatting.GREEN)
						.withClickEvent(new ClickEvent.RunCommand("/corpse tp " + r.id()))
						.withHoverEvent(new HoverEvent.ShowText(Component.literal("/corpse tp " + r.id())))));
			}
		}
		return line;
	}

	boolean mayOpenFromAfar(ServerPlayer player, CorpseRecord corpse) {
		return mayOpenRemotely(player, corpse);
	}

	private static void audit(String action, ServerPlayer actor, CorpseRecord corpse, Map<String, ?> details) {
		AuditEntry.Builder b = AuditEntry.builder(MejtaCorpse.ID, action)
				.actor(MejtaCoreAPI.actor(actor))
				.target(corpse.owner(), corpse.ownerName())
				.outcome(AuditOutcome.SUCCESS)
				.detail("corpse", corpse.id());
		details.forEach(b::detail);
		MejtaCoreAPI.audit().record(b.build());
	}

	public int liveCount() {
		return live.size();
	}
}
