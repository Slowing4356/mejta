package com.mejta.mejtacosmetics.menu;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.chat.TextFormatter;
import com.mejta.mejtacore.api.menu.MenuIcons;
import com.mejta.mejtacore.api.menu.PagedMenu;
import com.mejta.mejtacore.api.menu.ServerMenu;
import com.mejta.mejtacosmetics.CosmeticsPermissions;
import com.mejta.mejtacosmetics.CosmeticsService;
import com.mejta.mejtacosmetics.MejtaCosmetics;
import com.mejta.mejtacosmetics.data.ChatTagDefinition;
import com.mejta.mejtacosmetics.data.ParticleStyle;
import com.mejta.mejtacosmetics.data.PlayerCosmeticsData;

/**
 * Interactive server menus for {@code /cosmetics} and {@code /tags}, showing Unlocked / Locked status
 * for chat tags and visual particle effects.
 */
public final class CosmeticsMenus {
	private CosmeticsMenus() {
	}

	public static void open(ServerPlayer player) {
		CosmeticsService service = MejtaCosmetics.service();
		List<ChatTagDefinition> tags = service.tags();

		ServerMenu.Builder menu = ServerMenu.builder(Component.literal("Cosmetics"), 5);

		// Row 0: Chat Tags header + Clear Tag button
		menu.icon(4, () -> {
			PlayerCosmeticsData data = service.playerData(player.getUUID());
			Component active = data.chatTagId().isEmpty()
					? Component.literal("None").withStyle(ChatFormatting.GRAY)
					: TextFormatter.format(tags.stream()
							.filter(t -> t.id().equals(data.chatTagId()))
							.findFirst()
							.map(ChatTagDefinition::label)
							.orElse(data.chatTagId()));
			return MenuIcons.of(Items.NAME_TAG,
					Component.literal("Chat Tags").withStyle(ChatFormatting.GOLD),
					Component.literal("Active: ").withStyle(ChatFormatting.GRAY).append(active),
					MenuIcons.line("Pick an unlocked chat tag below"));
		});

		// Row 1 (slots 9..17): up to 7 tags + Clear + All Tags
		int shown = Math.min(7, tags.size());
		for (int i = 0; i < shown; i++) {
			ChatTagDefinition tag = tags.get(i);
			menu.button(9 + i, () -> tagIcon(player, service, tag), click -> {
				ServerPlayer p = click.player();
				PlayerCosmeticsData data = service.playerData(p.getUUID());
				if (data.chatTagId().equals(tag.id())) {
					service.clearTag(p);
					p.sendSystemMessage(Component.literal("Cleared your active chat tag.").withStyle(ChatFormatting.GRAY));
				} else {
					CosmeticsService.TagSelectionResult res = service.selectTag(p, tag.id());
					if (!res.ok()) {
						p.sendSystemMessage(Component.literal(res.message()).withStyle(ChatFormatting.RED));
					} else {
						p.sendSystemMessage(Component.literal("Equipped chat tag: ").withStyle(ChatFormatting.GREEN)
								.append(TextFormatter.format(tag.label())));
					}
				}
				click.menu().refresh();
			});
		}
		menu.button(16, () -> MenuIcons.of(Items.BARRIER,
				Component.literal("Clear Chat Tag").withStyle(ChatFormatting.YELLOW),
				MenuIcons.line("Remove your active chat tag")),
				click -> {
					service.clearTag(click.player());
					click.menu().refresh();
				});
		menu.button(17, () -> MenuIcons.of(Items.BOOK,
				Component.literal("Browse All Tags (" + tags.size() + ")").withStyle(ChatFormatting.AQUA),
				MenuIcons.line("Open the full /tags list")),
				click -> openTags(click.player()));

		// Row 2: Particle Effects header
		menu.icon(22, () -> MenuIcons.of(Items.BLAZE_POWDER,
				Component.literal("Visual Particle Effects").withStyle(ChatFormatting.LIGHT_PURPLE),
				MenuIcons.line("Purely visual and hidden automatically while vanished")));

		// Row 3: 4 effect buttons (slots 28, 30, 32, 34)
		menu.button(28, () -> arrowTrailIcon(player, service), click -> {
			if (!service.cycleArrowTrail(click.player())) {
				click.player().sendSystemMessage(Component.literal("Arrow Trails are locked ("
						+ CosmeticsPermissions.ARROW_TRAIL.node() + ").").withStyle(ChatFormatting.RED));
			}
			click.menu().refresh();
		});
		menu.button(30, () -> elytraTrailIcon(player, service), click -> {
			if (!service.cycleElytraTrail(click.player())) {
				click.player().sendSystemMessage(Component.literal("Elytra Trails are locked ("
						+ CosmeticsPermissions.ELYTRA_TRAIL.node() + ").").withStyle(ChatFormatting.RED));
			}
			click.menu().refresh();
		});
		menu.button(32, () -> joinFireworkIcon(player, service), click -> {
			if (!service.toggleJoinFirework(click.player())) {
				click.player().sendSystemMessage(Component.literal("Join Firework Burst is locked ("
						+ CosmeticsPermissions.JOIN_FIREWORK.node() + ").").withStyle(ChatFormatting.RED));
			}
			click.menu().refresh();
		});
		menu.button(34, () -> deathBurstIcon(player, service), click -> {
			if (!service.cycleDeathBurst(click.player())) {
				click.player().sendSystemMessage(Component.literal("Death Burst is locked ("
						+ CosmeticsPermissions.DEATH_BURST.node() + ").").withStyle(ChatFormatting.RED));
			}
			click.menu().refresh();
		});

		// Row 4: Controls bar
		menu.button(36, () -> MenuIcons.of(Items.MILK_BUCKET,
				Component.literal("Clear All Cosmetics").withStyle(ChatFormatting.RED),
				MenuIcons.line("Reset your chat tag and all particle effects")),
				click -> {
					service.clearAll(click.player());
					click.player().sendSystemMessage(Component.literal("Cleared all equipped cosmetics.").withStyle(ChatFormatting.GRAY));
					click.menu().refresh();
				});
		menu.closeButton(44);
		menu.fillEmpty()
				.refreshEvery(20)
				.validWhile(p -> MejtaCoreAPI.hasPermission(p, CosmeticsPermissions.USE))
				.open(player);
	}

	public static void openTags(ServerPlayer player) {
		CosmeticsService service = MejtaCosmetics.service();
		PagedMenu.builder(Component.literal("Chat Tags"), service::tags)
				.rows(5)
				.back("Cosmetics", CosmeticsMenus::open)
				.entry(tag -> tagIcon(player, service, tag), (tag, click) -> {
					ServerPlayer p = click.player();
					PlayerCosmeticsData data = service.playerData(p.getUUID());
					if (data.chatTagId().equals(tag.id())) {
						service.clearTag(p);
						p.sendSystemMessage(Component.literal("Cleared your active chat tag.").withStyle(ChatFormatting.GRAY));
					} else {
						CosmeticsService.TagSelectionResult res = service.selectTag(p, tag.id());
						if (!res.ok()) {
							p.sendSystemMessage(Component.literal(res.message()).withStyle(ChatFormatting.RED));
						} else {
							p.sendSystemMessage(Component.literal("Equipped chat tag: ").withStyle(ChatFormatting.GREEN)
									.append(TextFormatter.format(tag.label())));
						}
					}
					click.menu().refresh();
				})
				.barButton(1, () -> MenuIcons.of(Items.BARRIER, Component.literal("Clear Chat Tag").withStyle(ChatFormatting.YELLOW)),
						click -> {
							service.clearTag(click.player());
							click.menu().refresh();
						})
				.info(() -> MenuIcons.of(Items.NAME_TAG, Component.literal("Chat Tags").withStyle(ChatFormatting.GOLD),
						MenuIcons.line("Click an unlocked tag to equip or unequip")))
				.validWhile(p -> MejtaCoreAPI.hasPermission(p, CosmeticsPermissions.USE))
				.open(player);
	}

	private static ItemStack tagIcon(ServerPlayer player, CosmeticsService service, ChatTagDefinition tag) {
		boolean unlocked = service.isTagUnlocked(player, tag);
		boolean active = service.playerData(player.getUUID()).chatTagId().equals(tag.id()) && unlocked;
		Item item = active ? Items.EMERALD : unlocked ? Items.NAME_TAG : Items.GRAY_DYE;
		List<Component> lore = new ArrayList<>();
		if (!tag.description().isEmpty()) {
			lore.add(MenuIcons.line(tag.description()));
		}
		lore.add(statusLine(unlocked, active));
		if (unlocked) {
			lore.add(Component.literal(active ? "Click to unequip" : "Click to equip").withStyle(ChatFormatting.YELLOW));
		} else if (!tag.permission().isEmpty()) {
			lore.add(MenuIcons.line("Requires: " + tag.permission()));
		}
		return MenuIcons.of(item, TextFormatter.format(tag.label()), lore);
	}

	private static ItemStack arrowTrailIcon(ServerPlayer player, CosmeticsService service) {
		boolean unlocked = service.hasPermission(player, CosmeticsPermissions.ARROW_TRAIL.node());
		String currentId = service.playerData(player.getUUID()).arrowTrail();
		String currentName = ParticleStyle.parseArrowTrail(currentId).map(ParticleStyle::displayName).orElse("OFF");
		boolean active = unlocked && !currentName.equals("OFF");
		return MenuIcons.of(unlocked ? Items.SPECTRAL_ARROW : Items.GRAY_DYE,
				Component.literal("Arrow Trail: " + currentName).withStyle(active ? ChatFormatting.GREEN : ChatFormatting.AQUA),
				MenuIcons.line("Styles: flame, heart, spark, cherry, off"),
				statusLine(unlocked, active),
				Component.literal(unlocked ? "Click to cycle style" : "Requires: " + CosmeticsPermissions.ARROW_TRAIL.node())
						.withStyle(unlocked ? ChatFormatting.YELLOW : ChatFormatting.GRAY));
	}

	private static ItemStack elytraTrailIcon(ServerPlayer player, CosmeticsService service) {
		boolean unlocked = service.hasPermission(player, CosmeticsPermissions.ELYTRA_TRAIL.node());
		String currentId = service.playerData(player.getUUID()).elytraTrail();
		String currentName = ParticleStyle.parseElytraTrail(currentId).map(ParticleStyle::displayName).orElse("OFF");
		boolean active = unlocked && !currentName.equals("OFF");
		return MenuIcons.of(unlocked ? Items.ELYTRA : Items.GRAY_DYE,
				Component.literal("Elytra Trail: " + currentName).withStyle(active ? ChatFormatting.GREEN : ChatFormatting.AQUA),
				MenuIcons.line("Styles: flame, heart, spark, cherry, end_rod, off"),
				statusLine(unlocked, active),
				Component.literal(unlocked ? "Click to cycle style" : "Requires: " + CosmeticsPermissions.ELYTRA_TRAIL.node())
						.withStyle(unlocked ? ChatFormatting.YELLOW : ChatFormatting.GRAY));
	}

	private static ItemStack joinFireworkIcon(ServerPlayer player, CosmeticsService service) {
		boolean unlocked = service.hasPermission(player, CosmeticsPermissions.JOIN_FIREWORK.node());
		boolean on = unlocked && service.playerData(player.getUUID()).joinFirework();
		return MenuIcons.of(unlocked ? Items.FIREWORK_ROCKET : Items.GRAY_DYE,
				Component.literal("Join Firework Burst: " + (on ? "ON" : "OFF"))
						.withStyle(on ? ChatFormatting.GREEN : ChatFormatting.AQUA),
				MenuIcons.line("Harmless firework & end_rod burst when you join"),
				statusLine(unlocked, on),
				Component.literal(unlocked ? "Click to toggle" : "Requires: " + CosmeticsPermissions.JOIN_FIREWORK.node())
						.withStyle(unlocked ? ChatFormatting.YELLOW : ChatFormatting.GRAY));
	}

	private static ItemStack deathBurstIcon(ServerPlayer player, CosmeticsService service) {
		boolean unlocked = service.hasPermission(player, CosmeticsPermissions.DEATH_BURST.node());
		String currentId = service.playerData(player.getUUID()).deathBurst();
		String currentName = ParticleStyle.parseDeathBurst(currentId).map(ParticleStyle::displayName).orElse("OFF");
		boolean active = unlocked && !currentName.equals("OFF");
		return MenuIcons.of(unlocked ? Items.CAMPFIRE : Items.GRAY_DYE,
				Component.literal("Death Burst: " + currentName).withStyle(active ? ChatFormatting.GREEN : ChatFormatting.AQUA),
				MenuIcons.line("Styles: campfire, cherry, soul, note, off"),
				statusLine(unlocked, active),
				Component.literal(unlocked ? "Click to cycle style" : "Requires: " + CosmeticsPermissions.DEATH_BURST.node())
						.withStyle(unlocked ? ChatFormatting.YELLOW : ChatFormatting.GRAY));
	}

	private static Component statusLine(boolean unlocked, boolean active) {
		if (!unlocked) {
			return Component.literal("Status: Locked").withStyle(ChatFormatting.RED);
		}
		if (active) {
			return Component.literal("Status: Unlocked (Active)").withStyle(ChatFormatting.GREEN);
		}
		return Component.literal("Status: Unlocked").withStyle(ChatFormatting.AQUA);
	}
}
