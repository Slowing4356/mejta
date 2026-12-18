package com.mejta.mejtaqol.cosmetic;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;

/** {@code /hat}: wears the item in the player's main hand on their head, swapping with any existing helmet. */
public final class HatCommand {
	private HatCommand() {
	}

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "hat", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.HAT_ENABLED, QolPermissions.HAT))
				.executes(c -> execute(c.getSource().getPlayerOrException())));
	}

	public static int execute(ServerPlayer player) {
		ItemStack hand = player.getMainHandItem();
		if (hand.isEmpty()) {
			player.sendSystemMessage(Msg.error("Hold an item in your main hand to wear it as a hat."));
			return 0;
		}
		ItemStack currentHelmet = player.getItemBySlot(EquipmentSlot.HEAD);
		if (!currentHelmet.isEmpty() && !player.isCreative()
				&& EnchantmentHelper.has(currentHelmet, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE)) {
			player.sendSystemMessage(Msg.error("Your current helmet has Curse of Binding and cannot be removed."));
			return 0;
		}
		ItemStack newHat = hand.copy();
		ItemStack oldHelmet = currentHelmet.copy();
		player.setItemSlot(EquipmentSlot.HEAD, newHat);
		player.setItemInHand(InteractionHand.MAIN_HAND, oldHelmet);
		player.getInventory().setChanged();
		player.sendSystemMessage(Msg.success("Enjoy your new hat!"));
		return 1;
	}
}
