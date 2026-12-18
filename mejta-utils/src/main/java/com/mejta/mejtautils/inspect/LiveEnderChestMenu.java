package com.mejta.mejtautils.inspect;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditOutcome;
import com.mejta.mejtautils.MejtaUtils;
import com.mejta.mejtautils.UtilsPermissions;
import com.mejta.mejtautils.util.ItemJson;
import com.mejta.mejtautils.util.PlayerSaves;
import com.mejta.mejtautils.util.Targets;
import com.mejta.mejtautils.util.UtilsAudit;

/**
 * {@code /ecsee} of an online player: 27–54 slots (3–6 rows) backed by the player's live ender chest
 * container (vanilla 27 slots, or the combined 3–6 row container from {@code MejtaCoreAPI.enderChests()}
 * when an expanded ender chest provider is registered). If the player has their ender chest open at the
 * same time, both menus act on that one container on the server thread, so nothing can be duplicated.
 */
public final class LiveEnderChestMenu extends InspectMenu {
	private final ServerPlayer target;
	private final Container container;
	private final int slotCount;
	private final ItemStack[] before;

	private LiveEnderChestMenu(int containerId, Inventory viewerInventory, ServerPlayer viewer, ServerPlayer target,
			Container container, int rows, boolean edit) {
		super(chestType(rows), containerId, viewer, rows, edit);
		this.target = target;
		this.container = container;
		this.slotCount = rows * 9;
		this.before = new ItemStack[slotCount];
		for (int i = 0; i < slotCount; i++) {
			addSlot(new TargetSlot(container, i, editable));
			before[i] = container.getItem(i).copy();
		}
		addStandardInventorySlots(viewerInventory, 0, 0);
	}

	public static void open(ServerPlayer viewer, ServerPlayer target, boolean requestedEdit) {
		boolean edit = requestedEdit && mayEditAsViewer(viewer);
		Container container = resolveContainer(target);
		int rows = Math.clamp(container.getContainerSize() / 9, 3, 6);
		Component title = Component.literal((edit ? "Editing " : "Viewing ") + target.getGameProfile().name() + "'s ender chest");
		viewer.openMenu(new SimpleMenuProvider((id, inv, p) -> new LiveEnderChestMenu(id, inv, viewer, target, container, rows, edit), title));
	}

	private static Container resolveContainer(ServerPlayer target) {
		if (MejtaCoreAPI.enderChests().isAvailable()) {
			return MejtaCoreAPI.enderChests().liveContainer(target).orElseGet(target::getEnderChestInventory);
		}
		return target.getEnderChestInventory();
	}

	@Override
	protected boolean isLocked(int slot) {
		return false;
	}

	@Override
	public boolean isOn(ServerPlayer player) {
		return player == target;
	}

	@Override
	protected boolean stillAllowed() {
		if (target.isRemoved() || target.hasDisconnected() || target.isDeadOrDying()) {
			return false;
		}
		if (editable && (MejtaUtils.staffMode().isActive(target.getUUID()) || !mayEditAsViewer(viewer))) {
			return false;
		}
		return MejtaCoreAPI.hasPermission(viewer, editable ? UtilsPermissions.ECSEE_EDIT : UtilsPermissions.ECSEE_VIEW)
				&& Targets.mayActOn(viewer, target);
	}

	@Override
	protected void refresh() {
		// The slots read the live container; vanilla sends changes every tick.
	}

	@Override
	protected void onEdited() {
		if (!editable) {
			return;
		}
		syncAndSave();
	}

	@Override
	public ItemStack quickMoveStack(Player who, int index) {
		return quickMove(index, slotCount, slotCount);
	}

	@Override
	protected void onClosed() {
		if (!editable) {
			return;
		}
		syncAndSave();
		Map<String, String> changes = new LinkedHashMap<>();
		for (int i = 0; i < slotCount && changes.size() < 30; i++) {
			ItemStack now = container.getItem(i);
			if (!ItemStack.matches(now, before[i])) {
				changes.put("slot " + i, ItemJson.describe(before[i]) + " -> " + ItemJson.describe(now));
			}
		}
		if (!changes.isEmpty()) {
			changes.put("note", "differences while the menu was open; may include the player's own changes");
			UtilsAudit.record("ecsee.edit", viewer, target, AuditOutcome.SUCCESS, changes);
		}
	}

	private void syncAndSave() {
		container.setChanged();
		target.getEnderChestInventory().setChanged();
		MinecraftServer server = target.level().getServer();
		if (server != null) {
			if (MejtaCoreAPI.enderChests().isAvailable()) {
				MejtaCoreAPI.enderChests().flush(server, target.getUUID());
			}
			if (server.getPlayerList().getPlayer(target.getUUID()) == target) {
				PlayerSaves.save(target);
			}
		}
	}
}
