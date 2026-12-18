package com.mejta.mejtamarket.price;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * Heuristic base prices for every item, used when an item is not in the admin price list.
 *
 * <p>The formula reads the item's ID, category flags (block, food, armour, tool/weapon), stack
 * size and rarity, so it also prices modded items. Common materials anchor the values (diamond
 * 100, emerald 40, gold 20, iron 12, copper 4, coal 4, oak log 2) and finished goods scale from
 * them (blocks of metal = 9 ingots, tools/armour by material and slot, food and mob drops by
 * kind). Uncategorised items fall back to a small value scaled by rarity and stack size.
 */
public final class BasePrices {
	/** What the game knows about an item, without the game. */
	public record Facts(String id, int maxStack, boolean block, boolean food, boolean armor, boolean tool, boolean weapon, String rarity) {
	}

	private static final double MIN_PRICE = 0.25;

	private BasePrices() {
	}

	/** Base price in whole units of the currency, rounded to two decimals. */
	public static BigDecimal wholeUnits(Facts facts) {
		double price = raw(facts);
		if (!Double.isFinite(price) || price <= 0) {
			price = 1.0;
		}
		BigDecimal rounded = BigDecimal.valueOf(Math.max(MIN_PRICE, price)).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
		return rounded.signum() <= 0 ? BigDecimal.valueOf(MIN_PRICE) : rounded;
	}

	private static double raw(Facts f) {
		String id = f.id() == null ? "" : f.id().toLowerCase(Locale.ROOT);
		String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
		double rarity = rarityFactor(f.rarity());
		double special = special(path);
		if (special > 0) {
			return special;
		}
		if (path.endsWith("_spawn_egg") || path.equals("spawn_egg")) {
			return 40.0 * Math.max(1.0, rarity);
		}
		if (path.contains("potion")) {
			return 20.0 * Math.max(1.0, rarity);
		}
		if (path.equals("tipped_arrow") || path.equals("spectral_arrow")) {
			return 3.0;
		}
		if (path.equals("enchanted_book")) {
			return 60.0;
		}

		double material = materialValue(path);
		double toolMaterial = toolMaterialValue(path, material);

		if (f.armor()) {
			double slot = armorFactor(path);
			if (slot > 0) {
				return Math.max(4.0, toolMaterial * slot);
			}
		}
		if (f.tool() || f.weapon()) {
			double tool = toolFactor(path);
			if (tool > 0) {
				return Math.max(2.0, toolMaterial * tool + 2.0);
			}
		}
		if (f.food()) {
			double food = foodValue(path, material, rarity);
			if (food > 0) {
				return food;
			}
		}
		if (path.contains("cooked_") || path.contains("roasted_")) {
			return 5.0;
		}
		if (path.contains("seeds") || path.equals("wheat_seeds") || path.equals("beetroot_seeds") || path.equals("pumpkin_seeds")
				|| path.equals("melon_seeds") || path.equals("torchflower_seeds") || path.equals("pitcher_pod")) {
			return 0.5;
		}
		if (path.contains("sapling") || path.endsWith("_propagule")) {
			return 1.5;
		}
		if (path.endsWith("_log") || path.endsWith("_stem") || path.endsWith("_wood") || path.endsWith("_hyphae")) {
			return 2.0;
		}
		if (path.endsWith("_planks") || path.equals("planks") || path.equals("stick")) {
			return 0.5;
		}
		if (path.endsWith("_slab") || path.endsWith("_stairs") || path.endsWith("_fence") || path.endsWith("_fence_gate")
				|| path.endsWith("_door") || path.endsWith("_trapdoor") || path.endsWith("_sign") || path.endsWith("_button")
				|| path.endsWith("_pressure_plate") || path.endsWith("_wall")) {
			return Math.max(0.5, material * 0.5);
		}

		if (f.block()) {
			return blockValue(path, material, rarity);
		}

		if (material > 0) {
			return material * Math.max(1.0, rarity);
		}
		double fallback = 2.0 * Math.max(1.0, rarity);
		if (f.maxStack() == 1) {
			fallback *= 4.0;
		}
		return fallback;
	}

	private static double special(String path) {
		return switch (path) {
			case "elytra" -> 600.0;
			case "totem_of_undying" -> 250.0;
			case "nether_star" -> 500.0;
			case "dragon_egg" -> 1000.0;
			case "beacon" -> 300.0;
			case "heavy_core" -> 150.0;
			case "enchanted_golden_apple" -> 250.0;
			case "golden_apple" -> 50.0;
			case "netherite_ingot" -> 400.0;
			case "netherite_scrap" -> 40.0;
			case "ancient_debris" -> 30.0;
			case "netherite_upgrade_smithing_template" -> 250.0;
			case "command_block", "chain_command_block", "repeating_command_block", "barrier", "bedrock", "structure_block",
					"jigsaw", "debug_stick", "command_block_minecart", "light" -> 500.0;
			case "enchanted_book" -> 60.0;
			case "name_tag" -> 20.0;
			case "saddle" -> 30.0;
			case "lead" -> 10.0;
			case "trident" -> 80.0;
			case "mace" -> 150.0;
			case "spawner", "trial_spawner", "vault" -> 250.0;
			case "budding_amethyst" -> 100.0;
			case "amethyst_cluster" -> 24.0;
			case "echo_shard" -> 30.0;
			case "dragon_breath" -> 25.0;
			case "end_crystal" -> 60.0;
			case "conduit" -> 120.0;
			case "lodestone" -> 80.0;
			case "respawn_anchor" -> 100.0;
			case "crying_obsidian" -> 30.0;
			case "golden_carrot" -> 15.0;
			case "glistering_melon_slice" -> 20.0;
			case "experience_bottle" -> 10.0;
			case "honey_block" -> 18.0;
			case "honeycomb" -> 4.0;
			case "honey_bottle" -> 6.0;
			case "bookshelf" -> 15.0;
			case "enchanting_table" -> 80.0;
			case "anvil", "chipped_anvil", "damaged_anvil" -> 60.0;
			case "smithing_table" -> 30.0;
			case "grindstone" -> 15.0;
			case "brewing_stand" -> 25.0;
			case "cauldron" -> 20.0;
			case "compass" -> 15.0;
			case "recovery_compass" -> 60.0;
			case "clock" -> 25.0;
			case "spyglass" -> 30.0;
			case "brush" -> 15.0;
			case "shears" -> 8.0;
			case "flint_and_steel" -> 6.0;
			case "fishing_rod" -> 6.0;
			case "carrot_on_a_stick" -> 10.0;
			case "warped_fungus_on_a_stick" -> 20.0;
			case "shield" -> 12.0;
			case "bow" -> 15.0;
			case "crossbow" -> 25.0;
			case "arrow" -> 1.0;
			case "firework_rocket" -> 2.0;
			case "firework_star" -> 6.0;
			case "turtle_helmet" -> 30.0;
			case "turtle_egg" -> 30.0;
			case "sniffer_egg" -> 80.0;
			case "egg", "blue_egg", "brown_egg" -> 1.0;
			case "pufferfish" -> 6.0;
			case "cake" -> 10.0;
			case "cookie" -> 3.0;
			case "pumpkin_pie" -> 8.0;
			case "mushroom_stew", "beetroot_soup" -> 6.0;
			case "rabbit_stew" -> 8.0;
			case "suspicious_stew" -> 8.0;
			case "bread" -> 4.0;
			case "poisonous_potato" -> 2.0;
			case "fermented_spider_eye" -> 6.0;
			case "redstone_block" -> 27.0;
			case "lapis_block" -> 45.0;
			case "coal_block" -> 36.0;
			case "quartz_block", "smooth_quartz" -> 16.0;
			case "amethyst_block" -> 54.0;
			case "raw_iron" -> 8.0;
			case "raw_gold" -> 15.0;
			case "raw_copper" -> 3.0;
			case "iron_bars" -> 6.0;
			case "chain" -> 5.0;
			case "bucket" -> 3.0;
			case "water_bucket", "milk_bucket", "powder_snow_bucket" -> 5.0;
			case "lava_bucket" -> 15.0;
			case "cod_bucket", "salmon_bucket", "tropical_fish_bucket" -> 8.0;
			case "pufferfish_bucket", "tadpole_bucket" -> 10.0;
			case "axolotl_bucket" -> 20.0;
			default -> 0.0;
		};
	}

	private static double materialValue(String path) {
		// Ordered from most specific / valuable to least.
		if (hasWord(path, "netherite")) return 400.0;
		if (hasWord(path, "diamond")) return 100.0;
		if (hasWord(path, "emerald")) return 40.0;
		if (hasWord(path, "gold") || hasWord(path, "golden")) return 20.0;
		if (hasWord(path, "iron")) return 12.0;
		if (hasWord(path, "copper")) return 4.0;
		if (hasWord(path, "lapis")) return 5.0;
		if (hasWord(path, "redstone")) return 3.0;
		if (hasWord(path, "amethyst")) return 6.0;
		if (hasWord(path, "quartz")) return 4.0;
		if (hasWord(path, "coal")) return 4.0;
		if (hasWord(path, "charcoal")) return 3.0;
		if (hasWord(path, "obsidian")) return 15.0;
		if (hasWord(path, "glowstone")) return 4.0;
		if (hasWord(path, "blaze")) return 20.0;
		if (hasWord(path, "ender")) return 15.0;
		if (hasWord(path, "prismarine")) return 4.0;
		if (hasWord(path, "nautilus")) return 25.0;
		if (hasWord(path, "sculk")) return 6.0;
		if (hasWord(path, "echo")) return 30.0;
		if (hasWord(path, "slime")) return 8.0;
		if (hasWord(path, "magma")) return 6.0;
		if (hasWord(path, "ghast")) return 20.0;
		if (hasWord(path, "phantom")) return 8.0;
		if (hasWord(path, "shulker")) return 20.0;
		if (hasWord(path, "breeze")) return 20.0;
		if (hasWord(path, "leather")) return 4.0;
		if (hasWord(path, "bone")) return 2.0;
		if (hasWord(path, "string")) return 2.0;
		if (hasWord(path, "gunpowder")) return 5.0;
		if (hasWord(path, "feather")) return 1.5;
		if (hasWord(path, "clay")) return 1.0;
		if (hasWord(path, "brick")) return 2.0;
		if (hasWord(path, "ice")) return 1.0;
		if (hasWord(path, "snow")) return 0.5;
		if (hasWord(path, "sand")) return 0.5;
		if (hasWord(path, "gravel")) return 0.5;
		if (hasWord(path, "dirt")) return 0.25;
		if (hasWord(path, "mud")) return 0.5;
		if (hasWord(path, "cobblestone")) return 0.5;
		if (hasWord(path, "cobbled")) return 0.5;
		if (hasWord(path, "stone") || hasWord(path, "deepslate") || hasWord(path, "andesite") || hasWord(path, "diorite")
				|| hasWord(path, "granite") || hasWord(path, "tuff") || hasWord(path, "basalt") || hasWord(path, "blackstone")) {
			return 1.0;
		}
		if (hasAnyWood(path)) return 2.0;
		if (hasWord(path, "bamboo")) return 0.5;
		if (hasWord(path, "cactus")) return 2.0;
		if (hasWord(path, "sugar")) return 2.0;
		if (hasWord(path, "pumpkin")) return 3.0;
		if (hasWord(path, "melon")) return 0.5;
		if (hasWord(path, "wheat")) return 1.5;
		if (hasWord(path, "carrot")) return 1.5;
		if (hasWord(path, "potato")) return 1.5;
		if (hasWord(path, "beetroot")) return 1.5;
		if (hasWord(path, "kelp")) return 0.5;
		if (hasWord(path, "apple")) return 3.0;
		if (hasWord(path, "egg")) return 1.0;
		return 0.0;
	}

	private static double toolMaterialValue(String path, double material) {
		if (material > 0) {
			return material;
		}
		if (hasWord(path, "wooden") || hasWord(path, "wood")) return 2.0;
		if (hasWord(path, "stone")) return 4.0;
		if (hasWord(path, "copper")) return 4.0;
		if (hasWord(path, "iron")) return 12.0;
		if (hasWord(path, "golden") || hasWord(path, "gold")) return 20.0;
		if (hasWord(path, "diamond")) return 100.0;
		if (hasWord(path, "netherite")) return 400.0;
		return 6.0;
	}

	private static double armorFactor(String path) {
		if (path.contains("helmet") || path.contains("cap") || path.endsWith("_hat")) return 4.0;
		if (path.contains("chestplate") || path.contains("tunic") || path.contains("robe")) return 7.0;
		if (path.contains("leggings") || path.contains("pants")) return 6.0;
		if (path.contains("boots")) return 3.0;
		if (path.contains("horse_armor") || path.contains("wolf_armor") || path.contains("harness")) return 5.0;
		return 4.0;
	}

	private static double toolFactor(String path) {
		if (path.endsWith("pickaxe") || path.endsWith("_pickaxe")) return 3.0;
		if (path.endsWith("axe") || path.endsWith("_axe")) return 3.0;
		if (path.endsWith("shovel") || path.endsWith("_shovel")) return 2.0;
		if (path.endsWith("hoe") || path.endsWith("_hoe")) return 2.0;
		if (path.endsWith("sword") || path.endsWith("_sword")) return 2.5;
		if (path.endsWith("spear") || path.endsWith("_spear")) return 3.0;
		if (path.endsWith("mace")) return 12.0;
		return 3.0;
	}

	private static double foodValue(String path, double material, double rarity) {
		if (path.equals("golden_apple") || path.equals("enchanted_golden_apple")) {
			return path.startsWith("enchanted") ? 250.0 : 50.0;
		}
		if (path.contains("cooked") || path.contains("roasted") || path.contains("steak")) {
			return 5.0;
		}
		if (path.contains("soup") || path.contains("stew")) {
			return 6.0;
		}
		if (path.contains("pie") || path.contains("cake")) {
			return 8.0;
		}
		if (path.contains("cookie")) {
			return 3.0;
		}
		if (path.contains("bread")) {
			return 4.0;
		}
		if (path.contains("apple")) {
			return 3.0;
		}
		if (path.contains("melon")) {
			return 0.5;
		}
		if (path.contains("berries")) {
			return 2.0;
		}
		if (path.contains("carrot") || path.contains("potato") || path.contains("beetroot")) {
			return 1.5;
		}
		if (path.contains("beef") || path.contains("pork") || path.contains("mutton") || path.contains("chicken")
				|| path.contains("rabbit") || path.contains("cod") || path.contains("salmon")) {
			return 4.0;
		}
		if (path.equals("rotten_flesh")) {
			return 0.5;
		}
		if (path.equals("spider_eye")) {
			return 3.0;
		}
		if (material > 0) {
			return Math.max(0.5, material * 0.5);
		}
		return 2.0 * Math.max(1.0, rarity);
	}

	private static double blockValue(String path, double material, double rarity) {
		if (material <= 0) {
			return 1.5 * Math.max(1.0, rarity);
		}
		if (path.endsWith("_block") || path.equals("block")) {
			return material * 9.0;
		}
		if (path.contains("bricks") || path.contains("tiles")) {
			return material * 4.0;
		}
		if (path.endsWith("_ore")) {
			return material;
		}
		return material * Math.max(1.0, rarity);
	}

	private static double rarityFactor(String rarity) {
		if (rarity == null) {
			return 1.0;
		}
		return switch (rarity.toUpperCase(Locale.ROOT)) {
			case "UNCOMMON" -> 1.5;
			case "RARE" -> 3.0;
			case "EPIC" -> 8.0;
			default -> 1.0;
		};
	}

	private static boolean hasAnyWood(String path) {
		for (String wood : new String[] {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak",
				"crimson", "warped"}) {
			if (hasWord(path, wood)) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasWord(String path, String word) {
		int from = 0;
		while (true) {
			int at = path.indexOf(word, from);
			if (at < 0) {
				return false;
			}
			boolean left = at == 0 || path.charAt(at - 1) == '_';
			int end = at + word.length();
			boolean right = end == path.length() || path.charAt(end) == '_';
			if (left && right) {
				return true;
			}
			from = at + 1;
		}
	}
}
