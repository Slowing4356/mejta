package com.mejta.mejtacrates.data;

import java.util.List;
import java.util.Optional;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import com.mejta.mejtacrates.util.ItemJson;

/**
 * Built-in tiered crate definitions ({@code common} -> {@code mythic}) seeded on first startup or via
 * {@code /crates admin seed}.
 *
 * <p>Each crate uses a ~1,000-weight curve so common supplies drop reliably while chase items sit at
 * 0.1%–0.6% with server-wide broadcasts on the rarest wins.
 */
public final class DefaultCrates {
	public record RewardSpec(double weight, String itemId, int count, long wholeMoney, boolean broadcast) {
		public static RewardSpec item(double weight, String itemId, int count) {
			return new RewardSpec(weight, itemId, count, 0, false);
		}

		public static RewardSpec chaseItem(double weight, String itemId, int count, boolean broadcast) {
			return new RewardSpec(weight, itemId, count, 0, broadcast);
		}

		public static RewardSpec money(double weight, long wholeMoney) {
			return new RewardSpec(weight, null, 0, wholeMoney, false);
		}

		public boolean isMoney() {
			return itemId == null;
		}
	}

	public record CrateSpec(String id, String name, String color, String iconItemId, List<RewardSpec> rewards) {
	}

	private static final List<CrateSpec> SPECS = List.of(
			// 1. Common Crate — 24 rewards, total weight = 1000
			new CrateSpec("common", "Common Crate", "GRAY", "minecraft:chest", List.of(
					RewardSpec.item(85, "minecraft:oak_log", 32),
					RewardSpec.item(85, "minecraft:cobblestone", 64),
					RewardSpec.item(75, "minecraft:coal", 24),
					RewardSpec.item(70, "minecraft:torch", 32),
					RewardSpec.item(70, "minecraft:bread", 16),
					RewardSpec.item(65, "minecraft:cooked_beef", 12),
					RewardSpec.item(55, "minecraft:wheat_seeds", 32),
					RewardSpec.item(50, "minecraft:bone_meal", 24),
					RewardSpec.item(45, "minecraft:sugar_cane", 16),
					RewardSpec.item(45, "minecraft:white_wool", 24),
					RewardSpec.item(45, "minecraft:glass", 32),
					RewardSpec.item(40, "minecraft:terracotta", 32),
					RewardSpec.item(38, "minecraft:bricks", 24),
					RewardSpec.item(40, "minecraft:arrow", 32),
					RewardSpec.item(35, "minecraft:leather", 12),
					RewardSpec.item(40, "minecraft:copper_ingot", 16),
					RewardSpec.item(32, "minecraft:iron_ingot", 8),
					RewardSpec.item(26, "minecraft:lantern", 8),
					RewardSpec.item(20, "minecraft:experience_bottle", 8),
					RewardSpec.money(25, 50),
					// Rare chase (1.4% combined)
					RewardSpec.chaseItem(5, "minecraft:diamond", 1, false),
					RewardSpec.chaseItem(4, "minecraft:saddle", 1, false),
					RewardSpec.chaseItem(3, "minecraft:name_tag", 1, false),
					RewardSpec.chaseItem(2, "minecraft:golden_apple", 1, true))),

			// 2. Adventurer Crate — 25 rewards, total weight = 1000
			new CrateSpec("adventurer", "Adventurer Crate", "GREEN", "minecraft:barrel", List.of(
					RewardSpec.item(80, "minecraft:iron_ingot", 16),
					RewardSpec.item(75, "minecraft:gold_ingot", 12),
					RewardSpec.item(70, "minecraft:lapis_lazuli", 24),
					RewardSpec.item(65, "minecraft:redstone", 32),
					RewardSpec.item(60, "minecraft:quartz", 24),
					RewardSpec.item(65, "minecraft:cooked_porkchop", 16),
					RewardSpec.item(55, "minecraft:golden_carrot", 12),
					RewardSpec.item(55, "minecraft:gunpowder", 16),
					RewardSpec.item(50, "minecraft:amethyst_shard", 16),
					RewardSpec.item(45, "minecraft:glow_ink_sac", 12),
					RewardSpec.item(45, "minecraft:honey_bottle", 8),
					RewardSpec.item(45, "minecraft:slime_ball", 12),
					RewardSpec.item(40, "minecraft:prismarine_shard", 16),
					RewardSpec.item(40, "minecraft:ender_pearl", 8),
					RewardSpec.item(35, "minecraft:lead", 4),
					RewardSpec.item(30, "minecraft:compass", 2),
					RewardSpec.item(25, "minecraft:spyglass", 1),
					RewardSpec.item(20, "minecraft:phantom_membrane", 4),
					RewardSpec.item(16, "minecraft:blaze_rod", 4),
					RewardSpec.item(35, "minecraft:experience_bottle", 16),
					RewardSpec.money(35, 150),
					// Rare chase (1.4% combined)
					RewardSpec.chaseItem(6, "minecraft:diamond", 2, false),
					RewardSpec.chaseItem(4, "minecraft:golden_apple", 1, false),
					RewardSpec.chaseItem(3, "minecraft:nautilus_shell", 1, false),
					RewardSpec.chaseItem(1, "minecraft:totem_of_undying", 1, true))),

			// 3. Explorer Crate — 26 rewards, total weight = 1000
			new CrateSpec("explorer", "Explorer Crate", "AQUA", "minecraft:compass", List.of(
					RewardSpec.item(80, "minecraft:emerald", 12),
					RewardSpec.item(70, "minecraft:obsidian", 16),
					RewardSpec.item(65, "minecraft:glowstone", 16),
					RewardSpec.item(60, "minecraft:amethyst_block", 12),
					RewardSpec.item(65, "minecraft:prismarine_crystals", 16),
					RewardSpec.item(60, "minecraft:sea_lantern", 12),
					RewardSpec.item(55, "minecraft:honey_block", 8),
					RewardSpec.item(55, "minecraft:sculk", 16),
					RewardSpec.item(50, "minecraft:magma_cream", 12),
					RewardSpec.item(48, "minecraft:crying_obsidian", 8),
					RewardSpec.item(48, "minecraft:wind_charge", 16),
					RewardSpec.item(45, "minecraft:diamond", 4),
					RewardSpec.item(38, "minecraft:ender_eye", 4),
					RewardSpec.item(35, "minecraft:ghast_tear", 4),
					RewardSpec.item(32, "minecraft:name_tag", 2),
					RewardSpec.item(30, "minecraft:saddle", 1),
					RewardSpec.item(25, "minecraft:trial_key", 2),
					RewardSpec.item(18, "minecraft:shulker_shell", 2),
					RewardSpec.item(16, "minecraft:golden_apple", 2),
					RewardSpec.item(40, "minecraft:experience_bottle", 32),
					RewardSpec.money(35, 350),
					RewardSpec.money(20, 750),
					// Rare chase (1.0% combined)
					RewardSpec.chaseItem(4, "minecraft:ancient_debris", 1, false),
					RewardSpec.chaseItem(3, "minecraft:heart_of_the_sea", 1, true),
					RewardSpec.chaseItem(2, "minecraft:sniffer_egg", 1, true),
					RewardSpec.chaseItem(1, "minecraft:enchanted_golden_apple", 1, true))),

			// 4. Heroic Crate — 26 rewards, total weight = 1000
			new CrateSpec("heroic", "Heroic Crate", "LIGHT_PURPLE", "minecraft:amethyst_cluster", List.of(
					RewardSpec.item(85, "minecraft:iron_block", 8),
					RewardSpec.item(80, "minecraft:gold_block", 6),
					RewardSpec.item(75, "minecraft:sea_lantern", 24),
					RewardSpec.item(70, "minecraft:crying_obsidian", 16),
					RewardSpec.item(70, "minecraft:gilded_blackstone", 16),
					RewardSpec.item(65, "minecraft:emerald_block", 4),
					RewardSpec.item(55, "minecraft:diamond_block", 2),
					RewardSpec.item(55, "minecraft:sponge", 6),
					RewardSpec.item(50, "minecraft:dragon_breath", 8),
					RewardSpec.item(50, "minecraft:golden_apple", 4),
					RewardSpec.item(45, "minecraft:breeze_rod", 8),
					RewardSpec.item(40, "minecraft:shulker_shell", 4),
					RewardSpec.item(35, "minecraft:ender_chest", 2),
					RewardSpec.item(30, "minecraft:end_crystal", 2),
					RewardSpec.item(28, "minecraft:ominous_trial_key", 2),
					RewardSpec.item(22, "minecraft:netherite_scrap", 2),
					RewardSpec.item(18, "minecraft:ancient_debris", 2),
					RewardSpec.item(45, "minecraft:experience_bottle", 64),
					RewardSpec.money(40, 1000),
					RewardSpec.money(25, 2500),
					// Rare chase (1.7% combined)
					RewardSpec.chaseItem(6, "minecraft:shulker_box", 1, false),
					RewardSpec.chaseItem(4, "minecraft:totem_of_undying", 1, false),
					RewardSpec.chaseItem(3, "minecraft:netherite_ingot", 1, true),
					RewardSpec.chaseItem(2, "minecraft:trident", 1, true),
					RewardSpec.chaseItem(1, "minecraft:nether_star", 1, true),
					RewardSpec.chaseItem(1, "minecraft:elytra", 1, true))),

			// 5. Mythic Crate — 26 rewards, total weight = 1000
			new CrateSpec("mythic", "Mythic Crate", "GOLD", "minecraft:nether_star", List.of(
					RewardSpec.item(80, "minecraft:emerald_block", 8),
					RewardSpec.item(80, "minecraft:diamond_block", 4),
					RewardSpec.item(80, "minecraft:gold_block", 12),
					RewardSpec.item(75, "minecraft:gilded_blackstone", 32),
					RewardSpec.item(70, "minecraft:sponge", 12),
					RewardSpec.item(65, "minecraft:dragon_breath", 16),
					RewardSpec.item(60, "minecraft:golden_apple", 8),
					RewardSpec.item(55, "minecraft:breeze_rod", 16),
					RewardSpec.item(50, "minecraft:shulker_shell", 8),
					RewardSpec.item(45, "minecraft:ominous_trial_key", 4),
					RewardSpec.item(40, "minecraft:netherite_scrap", 4),
					RewardSpec.item(35, "minecraft:ancient_debris", 4),
					RewardSpec.item(30, "minecraft:shulker_box", 2),
					RewardSpec.item(25, "minecraft:totem_of_undying", 2),
					RewardSpec.item(22, "minecraft:netherite_upgrade_smithing_template", 1),
					RewardSpec.item(35, "minecraft:end_crystal", 4),
					RewardSpec.item(45, "minecraft:experience_bottle", 64),
					RewardSpec.money(45, 2500),
					RewardSpec.money(30, 5000),
					RewardSpec.money(15, 10000),
					// Ultra-rare chase (1.8% combined)
					RewardSpec.chaseItem(6, "minecraft:netherite_ingot", 1, false),
					RewardSpec.chaseItem(4, "minecraft:wither_skeleton_skull", 1, false),
					RewardSpec.chaseItem(3, "minecraft:enchanted_golden_apple", 1, true),
					RewardSpec.chaseItem(2, "minecraft:beacon", 1, true),
					RewardSpec.chaseItem(2, "minecraft:elytra", 1, true),
					RewardSpec.chaseItem(1, "minecraft:heavy_core", 1, true))));

	private static final List<String> IDS = SPECS.stream().map(CrateSpec::id).toList();

	private DefaultCrates() {
	}

	/** Ordered IDs of the 5 built-in tiered crates (worst -> best). */
	public static List<String> ids() {
		return IDS;
	}

	/** Pure structural specs for all 5 default crates, usable without a running registry. */
	public static List<CrateSpec> specs() {
		return SPECS;
	}

	/**
	 * Builds all 5 default crates. When {@code registries} is non-null, item stacks are encoded using the
	 * live Minecraft item codec; when {@code null} (pure unit tests), lightweight item JSON is used instead.
	 */
	public static List<Crate> buildAll(HolderLookup.Provider registries, int economyFractionDigits) {
		long unit = pow10(Math.max(0, economyFractionDigits));
		return SPECS.stream().map(spec -> buildCrate(spec, registries, unit)).toList();
	}

	private static Crate buildCrate(CrateSpec spec, HolderLookup.Provider registries, long moneyUnit) {
		JsonElement icon = encodeItem(registries, spec.iconItemId(), 1);
		List<Reward> rewards = spec.rewards().stream().map(r -> buildReward(r, registries, moneyUnit)).toList();
		return new Crate(spec.id(), spec.name(), spec.color(), Optional.of(icon), Optional.empty(), rewards);
	}

	private static Reward buildReward(RewardSpec spec, HolderLookup.Provider registries, long moneyUnit) {
		Reward reward = spec.isMoney()
				? Reward.ofMoney(spec.weight(), spec.wholeMoney() * moneyUnit)
				: Reward.ofItem(spec.weight(), encodeItem(registries, spec.itemId(), spec.count()));
		return spec.broadcast() ? reward.withBroadcast(Optional.of(true)) : reward;
	}

	private static JsonElement encodeItem(HolderLookup.Provider registries, String itemId, int count) {
		if (registries != null) {
			return RegistryEncoder.encode(registries, itemId, count);
		}
		JsonObject obj = new JsonObject();
		obj.addProperty("id", itemId);
		obj.addProperty("count", count);
		return obj;
	}

	private static long pow10(int digits) {
		long out = 1;
		for (int i = 0; i < digits; i++) {
			out *= 10;
		}
		return out;
	}

	/** Isolated so pure unit tests calling {@link DefaultCrates#buildAll(HolderLookup.Provider, int)} with null never touch MC registries. */
	private static final class RegistryEncoder {
		private static JsonElement encode(HolderLookup.Provider registries, String itemId, int count) {
			Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(itemId));
			if (item == Items.AIR) {
				throw new IllegalStateException("Unknown default crate item: " + itemId);
			}
			return ItemJson.encode(registries, new ItemStack(item, count));
		}
	}
}
