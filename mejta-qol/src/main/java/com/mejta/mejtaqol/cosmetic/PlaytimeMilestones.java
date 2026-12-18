package com.mejta.mejtaqol.cosmetic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.chat.TextFormatter;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.menu.MenuIcons;
import com.mejta.mejtacore.api.menu.ServerMenu;
import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.data.Prefs;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;
import com.mejta.mejtaqol.util.Players;

/**
 * {@code /playtime [player]}: shows total playtime, current rank, and claimable playtime milestones
 * awarding non-rank cosmetic chat tags (via {@link com.mejta.mejtacore.api.chat.ChatService#setChatTag})
 * or optional server commands (such as crate keys), without ever altering paid ranks.
 */
public final class PlaytimeMilestones {
	public static final long TICKS_PER_HOUR = 20L * 60L * 60L;
	public static final String DEFAULT_ICON = "minecraft:experience_bottle";

	public enum MilestoneState {
		LOCKED,
		CLAIMABLE,
		CLAIMED
	}

	/**
	 * A configured playtime milestone.
	 *
	 * @param id      unique milestone identifier persisted in {@link Prefs}
	 * @param name    display name shown in the {@code /playtime} menu
	 * @param hours   required total playtime hours
	 * @param chatTag optional non-rank cosmetic chat tag passed to {@code setChatTag}
	 * @param command optional server command (e.g. {@code crates give {player} ...}) executed once on claim
	 * @param icon    optional item ID for the menu button
	 */
	public record Milestone(String id, String name, int hours, String chatTag, String command, String icon) {
		public long requiredTicks() {
			return Math.max(0L, hours) * TICKS_PER_HOUR;
		}

		public boolean hasChatTag() {
			return chatTag != null && !chatTag.isBlank();
		}

		public boolean hasCommand() {
			return command != null && !command.isBlank();
		}

		public JsonObject toJson() {
			JsonObject obj = new JsonObject();
			obj.addProperty("id", id);
			obj.addProperty("name", name);
			obj.addProperty("hours", hours);
			if (hasChatTag()) {
				obj.addProperty("chat_tag", chatTag);
			}
			if (hasCommand()) {
				obj.addProperty("command", command);
			}
			if (icon != null && !icon.isBlank()) {
				obj.addProperty("icon", icon);
			}
			return obj;
		}

		public static Optional<Milestone> fromJson(JsonElement el) {
			if (el == null || !el.isJsonObject()) {
				return Optional.empty();
			}
			JsonObject obj = el.getAsJsonObject();
			String id = str(obj, "id").toLowerCase(Locale.ROOT);
			if (id.isEmpty()) {
				return Optional.empty();
			}
			int hours = obj.has("hours") && obj.get("hours").isJsonPrimitive()
					? obj.get("hours").getAsInt() : 0;
			if (hours <= 0) {
				return Optional.empty();
			}
			String name = str(obj, "name");
			if (name.isEmpty()) {
				name = hours + " Hours";
			}
			String chatTag = str(obj, "chat_tag");
			String command = str(obj, "command");
			String icon = str(obj, "icon");
			if (icon.isEmpty()) {
				icon = DEFAULT_ICON;
			}
			return Optional.of(new Milestone(id, name, hours, chatTag, command, icon));
		}

		private static String str(JsonObject obj, String key) {
			JsonElement el = obj.get(key);
			return el != null && el.isJsonPrimitive() ? el.getAsString().trim() : "";
		}
	}

	private final Prefs prefs;

	public PlaytimeMilestones(Prefs prefs) {
		this.prefs = prefs;
	}

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "playtime", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.PLAYTIME_ENABLED, QolPermissions.PLAYTIME))
				.executes(c -> {
					ServerPlayer self = c.getSource().getPlayerOrException();
					return MejtaQoL.playtime().openMenu(self, self);
				})
				.then(Commands.argument("player", StringArgumentType.word()).suggests(Players::suggestVisible)
						.executes(c -> {
							ServerPlayer viewer = c.getSource().getPlayerOrException();
							String targetName = StringArgumentType.getString(c, "player");
							Optional<ServerPlayer> target = Players.visible(c.getSource().getServer(), viewer, targetName);
							if (target.isEmpty()) {
								viewer.sendSystemMessage(Msg.error("Player '" + targetName + "' is not online."));
								return 0;
							}
							return MejtaQoL.playtime().openMenu(viewer, target.get());
						})));
	}

	public static List<Milestone> defaultMilestones() {
		return List.of(
				new Milestone("5h", "5 Hours", 5, "&7[Novice]", "", "minecraft:iron_ingot"),
				new Milestone("25h", "25 Hours", 25, "&a[Traveler]", "", "minecraft:gold_ingot"),
				new Milestone("50h", "50 Hours", 50, "&b[Veteran]", "", "minecraft:diamond"),
				new Milestone("100h", "100 Hours", 100, "&d[Dedicated]", "", "minecraft:emerald"),
				new Milestone("250h", "250 Hours", 250, "&6[Legend]", "", "minecraft:nether_star"));
	}

	public static JsonArray defaultMilestonesJson() {
		JsonArray arr = new JsonArray();
		for (Milestone m : defaultMilestones()) {
			arr.add(m.toJson());
		}
		return arr;
	}

	/** Parses configured milestones sorted by hours ascending; returns defaults if missing or invalid. */
	public static List<Milestone> parseMilestones(JsonElement raw) {
		if (raw == null || !raw.isJsonArray()) {
			return defaultMilestones();
		}
		Map<String, Milestone> byId = new LinkedHashMap<>();
		for (JsonElement el : raw.getAsJsonArray()) {
			Milestone.fromJson(el).ifPresent(m -> byId.putIfAbsent(m.id(), m));
		}
		List<Milestone> result = new ArrayList<>(byId.values());
		result.sort(Comparator.comparingInt(Milestone::hours).thenComparing(Milestone::id));
		return List.copyOf(result);
	}

	public static List<Milestone> configuredMilestones(ConfigHandle config) {
		if (config == null) {
			return defaultMilestones();
		}
		return parseMilestones(config.raw(QolSettings.PLAYTIME_MILESTONES_SECTION).orElse(null));
	}

	public static MilestoneState stateOf(Milestone milestone, long playtimeTicks, boolean alreadyClaimed) {
		if (alreadyClaimed) {
			return MilestoneState.CLAIMED;
		}
		return playtimeTicks >= milestone.requiredTicks() ? MilestoneState.CLAIMABLE : MilestoneState.LOCKED;
	}

	public static long playtimeTicks(ServerPlayer player) {
		return player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
	}

	public static String formatPlaytime(long ticks) {
		return TextFormatter.formatPlaytime(ticks);
	}

	public static String formatCommand(String template, String playerName) {
		if (template == null) {
			return "";
		}
		String cmd = template.replace("{player}", playerName).trim();
		if (cmd.startsWith("/")) {
			cmd = cmd.substring(1).trim();
		}
		return cmd;
	}

	public int openMenu(ServerPlayer viewer, ServerPlayer target) {
		if (MejtaQoL.config() == null || !MejtaQoL.config().get(QolSettings.PLAYTIME_ENABLED)
				|| !MejtaCoreAPI.hasPermission(viewer, QolPermissions.PLAYTIME)) {
			viewer.sendSystemMessage(Msg.error("You cannot use /playtime right now."));
			return 0;
		}
		boolean self = viewer.getUUID().equals(target.getUUID());
		boolean milestonesEnabled = MejtaQoL.config().get(QolSettings.PLAYTIME_MILESTONES_ENABLED);
		List<Milestone> milestones = milestonesEnabled ? configuredMilestones(MejtaQoL.config()) : List.of();
		int rows = milestones.isEmpty() ? 3 : Math.min(6, 3 + Math.max(0, (milestones.size() - 1) / 7));

		String title = self ? "Your Playtime" : Players.name(target) + "'s Playtime";
		ServerMenu.Builder menu = ServerMenu.builder(Component.literal(title), rows)
				.refreshEvery(20)
				.validWhile(p -> Cmds.available(QolSettings.PLAYTIME_ENABLED, QolPermissions.PLAYTIME).test(p.createCommandSourceStack())
						&& p.level().getServer().getPlayerList().getPlayer(target.getUUID()) != null)
				.fillEmpty();

		menu.icon(4, () -> summaryIcon(target, milestones, milestonesEnabled));

		if (!milestonesEnabled) {
			menu.icon(13, () -> MenuIcons.of(Items.CLOCK,
					Component.literal("Milestones Disabled").withStyle(ChatFormatting.GRAY),
					MenuIcons.line("Playtime milestones are currently turned off.")));
		} else if (milestones.isEmpty()) {
			menu.icon(13, () -> MenuIcons.of(Items.CLOCK,
					Component.literal("No Milestones Configured").withStyle(ChatFormatting.GRAY)));
		} else {
			List<Integer> slots = milestoneSlots(milestones.size(), rows);
			for (int i = 0; i < Math.min(milestones.size(), slots.size()); i++) {
				Milestone milestone = milestones.get(i);
				int slot = slots.get(i);
				menu.button(slot,
						() -> milestoneIcon(target, milestone, self),
						click -> handleMilestoneClick(click.player(), target, milestone, self, click.menu()));
			}
		}

		menu.closeButton((rows - 1) * 9 + 4);
		menu.open(viewer);
		return 1;
	}

	private ItemStack summaryIcon(ServerPlayer target, List<Milestone> milestones, boolean milestonesEnabled) {
		UUID targetId = target.getUUID();
		long ticks = playtimeTicks(target);
		Rank rank = MejtaCoreAPI.ranks().rank(targetId);
		Optional<String> tag = MejtaCoreAPI.chat().chatTag(targetId);
		List<Component> lore = new ArrayList<>();
		lore.add(Component.literal("Playtime: ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal(formatPlaytime(ticks)).withStyle(ChatFormatting.AQUA)));
		Component rankText = rank.prefix().isEmpty()
				? Component.literal(rank.displayName()).withStyle(ChatFormatting.WHITE)
				: MejtaCoreAPI.ranks().prefix(rank);
		lore.add(Component.literal("Rank: ").withStyle(ChatFormatting.GRAY).append(rankText));
		lore.add(Component.literal("Chat Tag: ").withStyle(ChatFormatting.GRAY)
				.append(tag.map(TextFormatter::format).orElse(Component.literal("None").withStyle(ChatFormatting.DARK_GRAY))));
		if (milestonesEnabled && !milestones.isEmpty()) {
			Set<String> claimed = prefs.claimedMilestones(targetId);
			long count = milestones.stream().filter(m -> claimed.contains(m.id())).count();
			lore.add(Component.literal("Milestones: ").withStyle(ChatFormatting.GRAY)
					.append(Component.literal(count + " / " + milestones.size()).withStyle(ChatFormatting.GREEN)));
		}
		return MenuIcons.head(target.getGameProfile(),
				Component.literal(Players.name(target)).withStyle(ChatFormatting.GOLD), lore);
	}

	private ItemStack milestoneIcon(ServerPlayer target, Milestone milestone, boolean self) {
		UUID targetId = target.getUUID();
		long ticks = playtimeTicks(target);
		boolean claimed = prefs.hasClaimedMilestone(targetId, milestone.id());
		MilestoneState state = stateOf(milestone, ticks, claimed);
		Optional<String> activeTag = MejtaCoreAPI.chat().chatTag(targetId);
		boolean isEquipped = milestone.hasChatTag() && activeTag.map(t -> t.equals(milestone.chatTag())).orElse(false);

		List<Component> lore = new ArrayList<>();
		lore.add(Component.literal("Required: ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal(milestone.hours() + "h").withStyle(ChatFormatting.AQUA)));
		if (milestone.hasChatTag()) {
			lore.add(Component.literal("Chat Tag: ").withStyle(ChatFormatting.GRAY)
					.append(TextFormatter.format(milestone.chatTag())));
		}
		if (milestone.hasCommand()) {
			lore.add(Component.literal("Bonus: ").withStyle(ChatFormatting.GRAY)
					.append(Component.literal("Milestone reward").withStyle(ChatFormatting.LIGHT_PURPLE)));
		}
		lore.add(Component.empty());

		Item item = resolveItem(milestone.icon());
		ItemStack stack;
		switch (state) {
			case CLAIMED -> {
				String status = isEquipped ? "Claimed (Equipped)" : "Claimed";
				lore.add(Component.literal(status).withStyle(ChatFormatting.GREEN));
				if (self && milestone.hasChatTag()) {
					lore.add(Component.literal(isEquipped ? "Click to unequip tag" : "Click to equip tag")
							.withStyle(ChatFormatting.YELLOW));
				}
				stack = MenuIcons.of(item, Component.literal(milestone.name()).withStyle(ChatFormatting.GREEN), lore);
				if (isEquipped) {
					stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
				}
			}
			case CLAIMABLE -> {
				if (self) {
					lore.add(Component.literal("Unlocked! Click to claim").withStyle(ChatFormatting.YELLOW));
				} else {
					lore.add(Component.literal("Unlocked (unclaimed)").withStyle(ChatFormatting.YELLOW));
				}
				stack = MenuIcons.of(item, Component.literal(milestone.name()).withStyle(ChatFormatting.GOLD), lore);
				stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
			}
			case LOCKED -> {
				long remaining = Math.max(0L, milestone.requiredTicks() - ticks);
				lore.add(Component.literal("Locked").withStyle(ChatFormatting.RED));
				lore.add(Component.literal("Remaining: " + formatPlaytime(remaining)).withStyle(ChatFormatting.GRAY));
				stack = MenuIcons.of(Items.GRAY_DYE, Component.literal(milestone.name()).withStyle(ChatFormatting.RED), lore);
			}
			default -> throw new IllegalStateException("Unexpected state: " + state);
		}
		return stack;
	}

	private void handleMilestoneClick(ServerPlayer viewer, ServerPlayer target, Milestone milestone, boolean self, ServerMenu.Handle menu) {
		if (!self) {
			return;
		}
		if (MejtaQoL.config() == null || !MejtaQoL.config().get(QolSettings.PLAYTIME_ENABLED)
				|| !MejtaQoL.config().get(QolSettings.PLAYTIME_MILESTONES_ENABLED)
				|| !MejtaCoreAPI.hasPermission(viewer, QolPermissions.PLAYTIME)) {
			menu.close();
			return;
		}
		UUID id = viewer.getUUID();
		boolean alreadyClaimed = prefs.hasClaimedMilestone(id, milestone.id());
		MilestoneState state = stateOf(milestone, playtimeTicks(viewer), alreadyClaimed);
		if (state == MilestoneState.LOCKED) {
			viewer.sendSystemMessage(Msg.error("You need " + milestone.hours() + "h of playtime to claim " + milestone.name() + "."));
			return;
		}
		if (state == MilestoneState.CLAIMED) {
			if (milestone.hasChatTag()) {
				MinecraftServer server = viewer.level().getServer();
				boolean equipped = MejtaCoreAPI.chat().chatTag(id).map(t -> t.equals(milestone.chatTag())).orElse(false);
				if (equipped) {
					MejtaCoreAPI.chat().setChatTag(server, id, null);
					viewer.sendSystemMessage(Msg.info("Unequipped chat tag."));
				} else {
					MejtaCoreAPI.chat().setChatTag(server, id, milestone.chatTag());
					viewer.sendSystemMessage(Msg.success("Equipped chat tag ").append(TextFormatter.format(milestone.chatTag()))
							.append(Msg.success(".")));
				}
				menu.refresh();
			}
			return;
		}
		if (claim(viewer, milestone)) {
			menu.refresh();
		}
	}

	/** Claims {@code milestone} for {@code player}, persisting the claim, equipping its chat tag, and running any command once. */
	public boolean claim(ServerPlayer player, Milestone milestone) {
		if (MejtaQoL.config() == null || !MejtaQoL.config().get(QolSettings.PLAYTIME_ENABLED)
				|| !MejtaQoL.config().get(QolSettings.PLAYTIME_MILESTONES_ENABLED)
				|| !MejtaCoreAPI.hasPermission(player, QolPermissions.PLAYTIME)) {
			return false;
		}
		UUID id = player.getUUID();
		if (playtimeTicks(player) < milestone.requiredTicks()) {
			return false;
		}
		if (!prefs.addClaimedMilestone(id, milestone.id())) {
			return false;
		}
		MinecraftServer server = player.level().getServer();
		if (milestone.hasChatTag()) {
			MejtaCoreAPI.chat().setChatTag(server, id, milestone.chatTag());
		}
		if (milestone.hasCommand()) {
			String cmd = formatCommand(milestone.command(), Players.name(player));
			if (!cmd.isEmpty()) {
				server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd);
			}
		}
		player.sendSystemMessage(Msg.success("Claimed playtime milestone: ").append(Msg.highlight(milestone.name())).append(Msg.success("!")));
		return true;
	}

	static List<Integer> milestoneSlots(int count, int rows) {
		if (count <= 5) {
			return List.of(11, 12, 13, 14, 15).subList(0, count);
		}
		List<Integer> slots = new ArrayList<>();
		for (int row = 1; row < rows - 1; row++) {
			for (int col = 1; col <= 7; col++) {
				slots.add(row * 9 + col);
			}
		}
		return slots;
	}

	static Item resolveItem(String id) {
		Identifier key = Identifier.tryParse(id == null ? "" : id);
		Item item = key == null ? null : BuiltInRegistries.ITEM.getOptional(key).orElse(null);
		return item == null || item == Items.AIR ? Items.EXPERIENCE_BOTTLE : item;
	}
}
