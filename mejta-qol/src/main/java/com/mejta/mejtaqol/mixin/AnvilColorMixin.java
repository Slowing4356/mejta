package com.mejta.mejtaqol.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.chat.TextFormatter;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;

/** Applies color codes (and hex/gradients when permitted) to anvil-renamed items for players with {@code mejtaqol.anvil.color}. */
@Mixin(AnvilMenu.class)
public abstract class AnvilColorMixin extends ItemCombinerMenu {
	@Shadow
	private String itemName;

	protected AnvilColorMixin(
			MenuType<?> menuType,
			int containerId,
			Inventory inventory,
			ContainerLevelAccess access,
			ItemCombinerMenuSlotDefinition slotDefinition) {
		super(menuType, containerId, inventory, access, slotDefinition);
	}

	@Inject(method = "createResult", at = @At("TAIL"))
	private void mejtaqol$formatAnvilResultName(CallbackInfo ci) {
		if (!(this.player instanceof ServerPlayer serverPlayer)) {
			return;
		}
		if (this.itemName == null || this.itemName.isBlank()) {
			return;
		}
		if (this.itemName.indexOf('&') < 0 && this.itemName.indexOf('<') < 0) {
			return;
		}
		if (MejtaQoL.config() == null || !MejtaQoL.config().get(QolSettings.ANVIL_COLOR_ENABLED)) {
			return;
		}
		if (!MejtaCoreAPI.hasPermission(serverPlayer, QolPermissions.ANVIL_COLOR)) {
			return;
		}
		ItemStack result = this.resultSlots.getItem(0);
		if (result.isEmpty()) {
			return;
		}
		boolean allowHex = MejtaCoreAPI.permissions().has(serverPlayer, "mejtacore.chat.hex");
		boolean allowGradient = MejtaCoreAPI.permissions().has(serverPlayer, "mejtacore.chat.gradient");
		Component formatted = TextFormatter.format(this.itemName, true, allowHex, allowGradient)
				.withStyle(style -> style.withItalic(false));
		result.set(DataComponents.CUSTOM_NAME, formatted);
	}
}
