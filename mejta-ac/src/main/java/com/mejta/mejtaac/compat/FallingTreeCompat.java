package com.mejta.mejtaac.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Runtime compatibility with the FallingTree mod (zero compile-time dependency).
 *
 * <p>When FallingTree fells a tree in one break (or cascades through logs and leaves, including
 * modded trees such as Regions Unexplored that tag their blocks in {@code minecraft:logs} /
 * {@code minecraft:leaves}), vanilla break-time accounting can see an already-removed block or
 * instant cascading breaks. Only tree blocks broken with an axe (or cascading tree/air blocks
 * within a short grace window after a felled log) are exempted from {@code interaction.fast_break},
 * so nuker cheats on stone, ores, obsidian or non-axe log breaks remain strictly detected.
 */
public final class FallingTreeCompat {
	public static final String MOD_ID = "fallingtree";
	/** Client ticks after a felled tree break in which cascading log/leaf/air breaks stay exempt. */
	public static final int GRACE_TICKS = 10;

	private static volatile Boolean modLoaded;

	private FallingTreeCompat() {
	}

	/** Whether FallingTree is loaded in the current Fabric runtime. */
	public static boolean isModLoaded() {
		Boolean cached = modLoaded;
		if (cached != null) {
			return cached;
		}
		boolean loaded;
		try {
			loaded = FabricLoader.getInstance().isModLoaded(MOD_ID);
		} catch (Throwable t) {
			loaded = false;
		}
		modLoaded = loaded;
		return loaded;
	}

	/** Whether {@code state} is a log or leaf block (covers vanilla and modded trees via tags). */
	public static boolean isTreeBlock(BlockState state) {
		return state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES);
	}

	/** Whether the player's main hand currently holds an axe. */
	public static boolean isHoldingAxe(ServerPlayer player) {
		ItemStack mainHand = player.getMainHandItem();
		return mainHand.is(ItemTags.AXES) || mainHand.getItem() instanceof AxeItem;
	}

	/**
	 * Pure decision helper for FallingTree {@code interaction.fast_break} exemption.
	 *
	 * @param enabled             whether {@code compat.fallingtree.enabled} is on
	 * @param modLoaded           whether FallingTree is loaded
	 * @param isLogOrLeaf         whether the target block is tagged as a log or leaf
	 * @param holdingAxe          whether the player is holding an axe
	 * @param blockAlreadyRemoved whether the block at the target position is already air
	 * @return {@code true} if this break should be exempt from {@code interaction.fast_break}
	 */
	static boolean isTreeFellExempt(boolean enabled, boolean modLoaded, boolean isLogOrLeaf,
			boolean holdingAxe, boolean blockAlreadyRemoved) {
		return enabled && modLoaded && holdingAxe && (isLogOrLeaf || blockAlreadyRemoved);
	}

	/**
	 * Pure decision helper for cascading breaks during the post-fell grace window. Still requires
	 * the block to be a log/leaf or already removed so nuking stone, ores or obsidian during the
	 * grace window is never exempted.
	 */
	static boolean isGraceExempt(boolean enabled, boolean modLoaded, boolean isLogOrLeaf,
			boolean blockAlreadyRemoved, int graceTicksRemaining) {
		return enabled && modLoaded && graceTicksRemaining > 0 && (isLogOrLeaf || blockAlreadyRemoved);
	}

	/**
	 * Runtime check combining direct axe tree-felling and the short cascading grace window.
	 */
	public static boolean shouldExemptBreak(boolean enabled, ServerPlayer player, BlockState state,
			int graceTicksRemaining) {
		if (!enabled || !isModLoaded()) {
			return false;
		}
		boolean isTree = isTreeBlock(state);
		boolean isAir = state.isAir();
		if (isTreeFellExempt(true, true, isTree, isHoldingAxe(player), isAir)) {
			return true;
		}
		return isGraceExempt(true, true, isTree, isAir, graceTicksRemaining);
	}
}
