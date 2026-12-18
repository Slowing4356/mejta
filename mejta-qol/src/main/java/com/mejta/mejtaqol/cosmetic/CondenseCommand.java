package com.mejta.mejtaqol.cosmetic;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;

/**
 * {@code /condense}: compacts plain reversible 9x/4x crafting materials in the player's main inventory
 * (slots 0..35) into their storage blocks, leaving renamed or custom-component stacks untouched.
 */
public final class CondenseCommand {
	private static final int MAIN_INVENTORY_SIZE = 36;

	private CondenseCommand() {
	}

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "condense", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.CONDENSE_ENABLED, QolPermissions.CONDENSE))
				.executes(c -> execute(c.getSource().getPlayerOrException())));
	}

	public static int execute(ServerPlayer player) {
		Inventory inv = player.getInventory();
		Map<String, Integer> counts = new HashMap<>();
		for (int i = 0; i < MAIN_INVENTORY_SIZE; i++) {
			ItemStack stack = inv.getItem(i);
			if (stack.isEmpty() || !stack.getComponentsPatch().isEmpty()) {
				continue;
			}
			String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
			if (CondenseRecipes.forInput(id).isPresent()) {
				counts.merge(id, stack.getCount(), Integer::sum);
			}
		}

		CondenseRecipes.Summary summary = CondenseRecipes.plan(counts);
		if (summary.totalBlocksProduced() == 0) {
			player.sendSystemMessage(Msg.info("Nothing in your inventory could be condensed."));
			return 0;
		}

		int condensedItems = 0;
		int createdBlocks = 0;
		for (CondenseRecipes.Conversion conv : summary.conversions()) {
			Item inputItem = BuiltInRegistries.ITEM.getValue(Identifier.parse(conv.recipe().inputId()));
			Item outputItem = BuiltInRegistries.ITEM.getValue(Identifier.parse(conv.recipe().outputId()));
			if (inputItem == Items.AIR || outputItem == Items.AIR) {
				continue;
			}
			int toRemove = conv.itemsConsumed();
			for (int i = 0; i < MAIN_INVENTORY_SIZE && toRemove > 0; i++) {
				ItemStack stack = inv.getItem(i);
				if (stack.isEmpty() || stack.getItem() != inputItem || !stack.getComponentsPatch().isEmpty()) {
					continue;
				}
				int take = Math.min(stack.getCount(), toRemove);
				stack.shrink(take);
				if (stack.isEmpty()) {
					inv.setItem(i, ItemStack.EMPTY);
				}
				toRemove -= take;
			}
			int remainingOut = conv.blocksProduced();
			int maxStack = outputItem.getDefaultMaxStackSize();
			while (remainingOut > 0) {
				int batch = Math.min(remainingOut, maxStack);
				ItemStack outStack = new ItemStack(outputItem, batch);
				if (!inv.add(outStack) && !outStack.isEmpty()) {
					player.drop(outStack, false);
				}
				remainingOut -= batch;
			}
			condensedItems += conv.itemsConsumed();
			createdBlocks += conv.blocksProduced();
		}

		inv.setChanged();
		String blockWord = createdBlocks == 1 ? "block" : "blocks";
		player.sendSystemMessage(Msg.success("Condensed " + condensedItems + " items into " + createdBlocks + " " + blockWord + "."));
		return createdBlocks;
	}
}
