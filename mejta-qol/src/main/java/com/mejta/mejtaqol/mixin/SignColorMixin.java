package com.mejta.mejtaqol.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.chat.TextFormatter;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;

/** Applies color codes (and hex/gradients when permitted) to sign lines for players with {@code mejtaqol.sign.color}. */
@Mixin(SignBlockEntity.class)
public abstract class SignColorMixin {
	@Inject(method = "setMessages", at = @At("RETURN"), cancellable = true)
	private void mejtaqol$formatSignLines(
			Player player,
			List<FilteredText> lines,
			SignText text,
			CallbackInfoReturnable<SignText> cir) {
		if (!(player instanceof ServerPlayer serverPlayer)) {
			return;
		}
		if (MejtaQoL.config() == null || !MejtaQoL.config().get(QolSettings.SIGN_COLOR_ENABLED)) {
			return;
		}
		if (!MejtaCoreAPI.hasPermission(serverPlayer, QolPermissions.SIGN_COLOR)) {
			return;
		}
		boolean allowHex = MejtaCoreAPI.permissions().has(serverPlayer, "mejtacore.chat.hex");
		boolean allowGradient = MejtaCoreAPI.permissions().has(serverPlayer, "mejtacore.chat.gradient");
		SignText result = cir.getReturnValue();
		int count = Math.min(lines.size(), SignText.LINES);
		for (int i = 0; i < count; i++) {
			FilteredText line = lines.get(i);
			Style existingStyle = text.getMessage(i, serverPlayer.isTextFilteringEnabled()).getStyle();
			if (serverPlayer.isTextFilteringEnabled()) {
				Component formatted = TextFormatter.format(line.filteredOrEmpty(), true, allowHex, allowGradient);
				if (!existingStyle.isEmpty()) {
					formatted = Component.empty().setStyle(existingStyle).append(formatted);
				}
				result = result.setMessage(i, formatted);
			} else {
				Component rawFormatted = TextFormatter.format(line.raw(), true, allowHex, allowGradient);
				Component filteredFormatted = TextFormatter.format(line.filteredOrEmpty(), true, allowHex, allowGradient);
				if (!existingStyle.isEmpty()) {
					rawFormatted = Component.empty().setStyle(existingStyle).append(rawFormatted);
					filteredFormatted = Component.empty().setStyle(existingStyle).append(filteredFormatted);
				}
				result = result.setMessage(i, rawFormatted, filteredFormatted);
			}
		}
		cir.setReturnValue(result);
	}
}
