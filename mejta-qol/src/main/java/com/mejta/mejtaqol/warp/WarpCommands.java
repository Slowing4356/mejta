package com.mejta.mejtaqol.warp;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditEntry;
import com.mejta.mejtacore.api.audit.AuditOutcome;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.location.Location;
import com.mejta.mejtaqol.location.Locations;
import com.mejta.mejtaqol.teleport.Features;
import com.mejta.mejtaqol.teleport.Teleports;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;
import com.mejta.mejtaqol.util.Names;

/** {@code /warp}, {@code /warps}, {@code /biomes}, {@code /setwarp} and {@code /delwarp}. The warps live in the data store under {@code warps}. */
public final class WarpCommands {
	private static final String KEY = "warps";

	private static volatile WarpBook book = new WarpBook();

	private WarpCommands() {
	}

	/** Reads the warps of the world that is starting. */
	public static void load(DataStore store) {
		book = store.read(KEY).map(WarpBook::fromJson).orElseGet(WarpBook::new);
	}

	public static WarpBook book() {
		return book;
	}

	private static void save() {
		MejtaQoL.store().write(KEY, book.toJson());
	}

	public static void register() {
		String id = MejtaQoL.ID;
		MejtaCoreAPI.registerRootCommand(id, "warp", (root, ctx) -> root
				.requires(Cmds.available(Features.WARP))
				.executes(c -> list(c.getSource().getPlayerOrException(), "all"))
				.then(Commands.argument("name", StringArgumentType.word()).suggests(WarpCommands::suggest)
						.executes(c -> warp(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "name")))));
		MejtaCoreAPI.registerRootCommand(id, "warps", (root, ctx) -> root
				.requires(Cmds.available(Features.WARP))
				.executes(c -> list(c.getSource().getPlayerOrException(), "all"))
				.then(Commands.argument("category", StringArgumentType.word()).suggests(WarpCommands::suggestFilterCategories)
						.executes(c -> list(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "category")))));
		MejtaCoreAPI.registerRootCommand(id, "biomes", (root, ctx) -> root
				.requires(Cmds.available(Features.WARP))
				.executes(c -> list(c.getSource().getPlayerOrException(), "biomes")));
		MejtaCoreAPI.registerRootCommand(id, "setwarp", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.WARPS_ENABLED, QolPermissions.WARPS_MANAGE))
				.then(Commands.argument("name", StringArgumentType.word()).suggests(WarpCommands::suggest)
						.executes(c -> set(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "name"), WarpBook.DEFAULT_CATEGORY))
						.then(Commands.argument("category", StringArgumentType.word()).suggests(WarpCommands::suggestCategories)
								.executes(c -> set(c.getSource().getPlayerOrException(),
										StringArgumentType.getString(c, "name"),
										StringArgumentType.getString(c, "category"))))));
		MejtaCoreAPI.registerRootCommand(id, "delwarp", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.WARPS_ENABLED, QolPermissions.WARPS_MANAGE))
				.then(Commands.argument("name", StringArgumentType.word()).suggests(WarpCommands::suggest)
						.executes(c -> delete(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "name")))));
	}

	public static int warp(ServerPlayer player, String name) {
		Optional<WarpBook.Warp> warp = book.get(name);
		if (warp.isEmpty()) {
			player.sendSystemMessage(Msg.error("There is no warp called " + name + "."));
			return 0;
		}
		String key = warp.get().name();
		return MejtaQoL.teleports().request(player, Features.WARP, Component.literal("warp " + key), t ->
				book.get(key).map(w -> Teleports.Result.to(w.location()))
						.orElseGet(() -> Teleports.Result.fail("The warp " + key + " was deleted."))) ? 1 : 0;
	}

	public static int set(ServerPlayer player, String rawName) {
		return set(player, rawName, WarpBook.DEFAULT_CATEGORY);
	}

	/**
	 * Creates or moves a warp at the player's position with an optional category. The item in their main
	 * hand (if any) becomes its icon in the {@code /warps} menu.
	 */
	public static int set(ServerPlayer player, String rawName, String rawCategory) {
		Optional<String> name = Names.normalize(rawName);
		if (name.isEmpty()) {
			player.sendSystemMessage(Msg.error("Warp names use letters, digits, _ and - (at most 16)."));
			return 0;
		}
		Optional<String> category = WarpBook.normalizeCategory(
				rawCategory == null || rawCategory.isBlank() ? WarpBook.DEFAULT_CATEGORY : rawCategory);
		if (category.isEmpty()) {
			player.sendSystemMessage(Msg.error("Unknown category '" + rawCategory + "'. Valid categories: "
					+ String.join(", ", WarpBook.CATEGORIES) + "."));
			return 0;
		}
		ItemStack held = player.getMainHandItem();
		String icon = held.isEmpty() ? WarpBook.DEFAULT_ICON : BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
		boolean existed = book.get(name.get()).isPresent();
		Location here = Locations.of(player);
		book.set(name.get(), here, icon, player.getGameProfile().name(), category.get());
		save();
		MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaQoL.ID, existed ? "warps.move" : "warps.create")
				.actor(MejtaCoreAPI.actor(player))
				.target(name.get())
				.outcome(AuditOutcome.SUCCESS)
				.detail("category", category.get())
				.detail("location", here.describe())
				.build());
		player.sendSystemMessage(Msg.success((existed ? "Moved warp " : "Created warp ") + name.get()
				+ " [" + category.get() + "] at " + here.describe() + "."));
		return 1;
	}

	public static int delete(ServerPlayer player, String name) {
		Optional<WarpBook.Warp> warp = book.get(name);
		if (warp.isEmpty() || !book.delete(name)) {
			player.sendSystemMessage(Msg.error("There is no warp called " + name + "."));
			return 0;
		}
		save();
		MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaQoL.ID, "warps.delete")
				.actor(MejtaCoreAPI.actor(player))
				.target(warp.get().name())
				.outcome(AuditOutcome.SUCCESS)
				.detail("location", warp.get().location().describe())
				.build());
		player.sendSystemMessage(Msg.success("Deleted warp " + warp.get().name() + "."));
		return 1;
	}

	private static int list(ServerPlayer player, String category) {
		boolean all = category == null || category.isBlank() || category.trim().equalsIgnoreCase("all");
		if (!all && WarpBook.normalizeCategory(category).isEmpty()) {
			player.sendSystemMessage(Msg.error("Unknown category '" + category + "'. Valid categories: all, "
					+ String.join(", ", WarpBook.CATEGORIES) + "."));
			return 0;
		}
		List<WarpBook.Warp> warps = book.byCategory(category);
		if (MejtaQoL.config().get(QolSettings.WARPS_MENU)) {
			if (book.size() == 0 && all) {
				player.sendSystemMessage(Msg.info("There are no warps yet."));
				return 0;
			}
			WarpsMenu.open(player, category);
			return warps.size();
		}
		if (warps.isEmpty()) {
			player.sendSystemMessage(Msg.info(all ? "There are no warps yet." : "There are no warps in category " + category + " yet."));
			return 0;
		}
		MutableComponent line = Msg.highlight(all ? "Warps:" : "Warps (" + category + "):");
		for (WarpBook.Warp w : warps) {
			line.append(Component.literal(" ")).append(Msg.button(w.name(), "/warp " + w.name(), ChatFormatting.AQUA));
		}
		player.sendSystemMessage(line);
		return warps.size();
	}

	static Item icon(String id) {
		Identifier key = Identifier.tryParse(id);
		Item item = key == null ? null : BuiltInRegistries.ITEM.getOptional(key).orElse(null);
		return item == null || item == Items.AIR ? Items.ENDER_PEARL : item;
	}

	private static CompletableFuture<Suggestions> suggest(CommandContext<CommandSourceStack> c, SuggestionsBuilder b) {
		String typed = b.getRemaining().toLowerCase(Locale.ROOT);
		for (String name : book.all().keySet()) {
			if (name.startsWith(typed)) {
				b.suggest(name);
			}
		}
		return b.buildFuture();
	}

	private static CompletableFuture<Suggestions> suggestCategories(CommandContext<CommandSourceStack> c, SuggestionsBuilder b) {
		String typed = b.getRemaining().toLowerCase(Locale.ROOT);
		for (String cat : WarpBook.CATEGORIES) {
			if (cat.startsWith(typed)) {
				b.suggest(cat);
			}
		}
		return b.buildFuture();
	}

	private static CompletableFuture<Suggestions> suggestFilterCategories(CommandContext<CommandSourceStack> c, SuggestionsBuilder b) {
		String typed = b.getRemaining().toLowerCase(Locale.ROOT);
		if ("all".startsWith(typed)) {
			b.suggest("all");
		}
		for (String cat : WarpBook.CATEGORIES) {
			if (cat.startsWith(typed)) {
				b.suggest(cat);
			}
		}
		return b.buildFuture();
	}
}
