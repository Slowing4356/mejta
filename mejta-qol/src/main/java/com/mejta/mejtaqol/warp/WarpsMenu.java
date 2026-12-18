package com.mejta.mejtaqol.warp;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import com.mejta.mejtacore.api.menu.MenuIcons;
import com.mejta.mejtacore.api.menu.ServerMenu;
import com.mejta.mejtaqol.teleport.Features;
import com.mejta.mejtaqol.util.Cmds;

/**
 * {@code /warps} and {@code /biomes} chest menu with category filter tabs ({@code All}, {@code Spawn},
 * {@code Farms}, {@code Holidays}, {@code Biomes}) along the top row and pagination along the bottom row.
 */
public final class WarpsMenu {
	public enum Filter {
		ALL("all", "All", () -> Items.COMPASS, 2),
		SPAWN("spawn", "Spawn", () -> Items.NETHER_STAR, 3),
		FARMS("farms", "Farms", () -> Items.WHEAT, 4),
		HOLIDAYS("holidays", "Holidays", () -> Items.FIREWORK_ROCKET, 5),
		BIOMES("biomes", "Biomes", () -> Items.CHERRY_SAPLING, 6);

		private final String categoryKey;
		private final String label;
		private final Supplier<Item> icon;
		private final int slot;

		Filter(String categoryKey, String label, Supplier<Item> icon, int slot) {
			this.categoryKey = categoryKey;
			this.label = label;
			this.icon = icon;
			this.slot = slot;
		}

		public String categoryKey() {
			return categoryKey;
		}

		public String label() {
			return label;
		}

		public Item icon() {
			return icon.get();
		}

		public int slot() {
			return slot;
		}

		public static Filter fromCategory(String category) {
			if (category == null || category.isBlank()) {
				return ALL;
			}
			String normalized = category.trim().toLowerCase(Locale.ROOT);
			for (Filter f : values()) {
				if (f.categoryKey.equals(normalized)) {
					return f;
				}
			}
			return ALL;
		}
	}

	private WarpsMenu() {
	}

	public static void open(ServerPlayer player) {
		open(player, Filter.ALL, 0);
	}

	public static void open(ServerPlayer player, String category) {
		open(player, Filter.fromCategory(category), 0);
	}

	public static void open(ServerPlayer player, Filter filter, int requestedPage) {
		List<WarpBook.Warp> matching = WarpCommands.book().byCategory(filter.categoryKey());
		int entryRows = Math.max(1, Math.min(4, (matching.size() + 8) / 9));
		int rows = entryRows + 2; // top tab bar + entries + bottom nav bar
		int perPage = entryRows * 9;
		int pages = Math.max(1, (matching.size() + perPage - 1) / perPage);
		int page = Math.max(0, Math.min(requestedPage, pages - 1));
		int bar = (rows - 1) * 9;

		String title = filter == Filter.ALL
				? "Warps (" + matching.size() + ")"
				: "Warps: " + filter.label() + " (" + matching.size() + ")";

		ServerMenu.Builder menu = ServerMenu.builder(Component.literal(title), rows)
				.validWhile(p -> Cmds.available(Features.WARP).test(p.createCommandSourceStack()))
				.fillEmpty();

		for (Filter tab : Filter.values()) {
			boolean selected = tab == filter;
			menu.button(tab.slot(), () -> tabIcon(tab, selected), click -> open(click.player(), tab, 0));
		}

		if (matching.isEmpty()) {
			int emptySlot = 9 + ((entryRows - 1) / 2) * 9 + 4;
			String emptyText = filter == Filter.ALL ? "No warps yet" : "No " + filter.label().toLowerCase(Locale.ROOT) + " warps yet";
			menu.icon(emptySlot, () -> MenuIcons.of(Items.ENDER_PEARL,
					Component.literal(emptyText).withStyle(ChatFormatting.GRAY),
					MenuIcons.line("Staff can create one with /setwarp <name> " + (filter == Filter.ALL ? "[category]" : filter.categoryKey()))));
		} else {
			int start = page * perPage;
			int end = Math.min(matching.size(), start + perPage);
			for (int i = start; i < end; i++) {
				WarpBook.Warp warp = matching.get(i);
				int slot = 9 + (i - start);
				menu.button(slot, () -> warpIcon(warp), click -> {
					click.menu().close();
					WarpCommands.warp(click.player(), warp.name());
				});
			}
		}

		if (page > 0) {
			menu.button(bar + 3, () -> MenuIcons.page(false, page, pages),
					click -> open(click.player(), filter, page - 1));
		}
		menu.icon(bar + 4, () -> {
			List<Component> lore = new ArrayList<>();
			lore.add(MenuIcons.line("Category: " + filter.label()));
			lore.add(MenuIcons.line("Click a warp to teleport"));
			if (pages > 1) {
				lore.add(MenuIcons.line("Page " + (page + 1) + " of " + pages));
			}
			return MenuIcons.of(Items.BOOK, Component.literal("Warps").withStyle(ChatFormatting.GOLD), lore);
		});
		if (page + 1 < pages) {
			menu.button(bar + 5, () -> MenuIcons.page(true, page + 2, pages),
					click -> open(click.player(), filter, page + 1));
		}
		menu.closeButton(bar + 8);
		menu.open(player);
	}

	private static ItemStack tabIcon(Filter tab, boolean selected) {
		int count = WarpCommands.book().byCategory(tab.categoryKey()).size();
		Component name = Component.literal(tab.label() + " (" + count + ")")
				.withStyle(selected ? ChatFormatting.GOLD : ChatFormatting.AQUA);
		ItemStack stack = MenuIcons.of(tab.icon(), name,
				selected
						? List.of(Component.literal("Selected filter").withStyle(ChatFormatting.GREEN))
						: List.of(Component.literal("Click to filter warps").withStyle(ChatFormatting.YELLOW)));
		if (selected) {
			stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		}
		return stack;
	}

	private static ItemStack warpIcon(WarpBook.Warp warp) {
		List<Component> lore = new ArrayList<>();
		lore.add(MenuIcons.line(warp.location().describe()));
		lore.add(MenuIcons.line("Category: " + capitalize(warp.category())));
		if (!warp.creator().isEmpty()) {
			lore.add(MenuIcons.line("Set by: " + warp.creator()));
		}
		lore.add(Component.empty());
		lore.add(Component.literal("Click: teleport").withStyle(ChatFormatting.YELLOW));
		return MenuIcons.of(WarpCommands.icon(warp.icon()),
				Component.literal(warp.name()).withStyle(ChatFormatting.AQUA), lore);
	}

	private static String capitalize(String s) {
		if (s == null || s.isEmpty()) {
			return "";
		}
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}
}
