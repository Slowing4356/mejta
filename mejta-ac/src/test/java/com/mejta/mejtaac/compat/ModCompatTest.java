package com.mejta.mejtaac.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import com.mejta.mejtaac.check.interaction.BlockReachCheck;
import com.mejta.mejtaac.check.movement.SpeedCheck;

/** Unit tests for FallingTree and CarryOn runtime compatibility helpers. */
class ModCompatTest {

	// ---------------------------------------------------------------- FallingTree

	@Test
	void fallingTreeExemptsLogsAndLeavesWithAxeWhenLoaded() {
		assertTrue(FallingTreeCompat.isTreeFellExempt(true, true, true, true, false));
		assertTrue(FallingTreeCompat.isTreeFellExempt(true, true, false, true, true));
		assertTrue(FallingTreeCompat.isTreeFellExempt(true, true, true, true, true));
	}

	@Test
	void fallingTreeDoesNotExemptStoneOrOresOrNonAxeNuker() {
		// Stone / diamond ore / obsidian while holding an axe: still checked strictly
		assertFalse(FallingTreeCompat.isTreeFellExempt(true, true, false, true, false));
		// Log nuker without an axe: still checked strictly
		assertFalse(FallingTreeCompat.isTreeFellExempt(true, true, true, false, false));
		// Already-removed block without an axe: not directly exempt
		assertFalse(FallingTreeCompat.isTreeFellExempt(true, true, false, false, true));
	}

	@Test
	void fallingTreeRespectsConfigAndModPresence() {
		assertFalse(FallingTreeCompat.isTreeFellExempt(false, true, true, true, false));
		assertFalse(FallingTreeCompat.isTreeFellExempt(true, false, true, true, false));
		assertFalse(FallingTreeCompat.isTreeFellExempt(false, false, true, true, true));
	}

	@Test
	void fallingTreeGraceWindowExemptsCascadingTreeBlocksButNeverOres() {
		assertTrue(FallingTreeCompat.isGraceExempt(true, true, true, false, FallingTreeCompat.GRACE_TICKS));
		assertTrue(FallingTreeCompat.isGraceExempt(true, true, false, true, 1));
		// Grace expired
		assertFalse(FallingTreeCompat.isGraceExempt(true, true, true, false, 0));
		// Stone / diamond ore / obsidian during active grace window: NEVER exempt
		assertFalse(FallingTreeCompat.isGraceExempt(true, true, false, false, FallingTreeCompat.GRACE_TICKS));
		// Config disabled or mod not loaded
		assertFalse(FallingTreeCompat.isGraceExempt(false, true, true, false, FallingTreeCompat.GRACE_TICKS));
		assertFalse(FallingTreeCompat.isGraceExempt(true, false, true, false, FallingTreeCompat.GRACE_TICKS));
	}

	// ---------------------------------------------------------------- CarryOn

	@Test
	void carryOnGraceWindowActivatesOnStartAndEndTransitions() {
		CarryOnCompat.State state = new CarryOnCompat.State();

		// Not carrying: no grace
		assertFalse(CarryOnCompat.updateTick(state, true, true, false));
		assertFalse(state.isCarrying());
		assertEquals(0, state.graceTicksRemaining());

		// Pick up block/entity: GRACE_TICKS ticks of transition grace
		for (int i = 0; i < CarryOnCompat.GRACE_TICKS; i++) {
			assertTrue(CarryOnCompat.updateTick(state, true, true, true), "tick " + i + " should be in grace");
		}
		// Grace expires while steadily carrying
		assertFalse(CarryOnCompat.updateTick(state, true, true, true));
		assertTrue(state.isCarrying());
		assertEquals(0, state.graceTicksRemaining());

		// Drop block/entity: GRACE_TICKS ticks of transition grace again
		for (int i = 0; i < CarryOnCompat.GRACE_TICKS; i++) {
			assertTrue(CarryOnCompat.updateTick(state, true, true, false), "drop tick " + i + " should be in grace");
		}
		// Grace expires after drop completes
		assertFalse(CarryOnCompat.updateTick(state, true, true, false));
		assertFalse(state.isCarrying());
		assertEquals(0, state.graceTicksRemaining());
	}

	@Test
	void carryOnTransitionPreventsSpeedFalseFlag() {
		CarryOnCompat.State carryState = new CarryOnCompat.State();
		SpeedCheck.State speedState = new SpeedCheck.State();

		// During the transition window, speed ticks are untrusted and never flag
		for (int i = 0; i < CarryOnCompat.GRACE_TICKS; i++) {
			boolean untrusted = CarryOnCompat.updateTick(carryState, true, true, true);
			assertTrue(untrusted);
			assertTrue(SpeedCheck.onClientTick(speedState, 0.5, 0.546, 0.08, false, untrusted).isEmpty());
		}
		assertFalse(speedState.violating());
	}

	@Test
	void carryOnRespectsConfigAndModPresenceForTransitions() {
		CarryOnCompat.State state = new CarryOnCompat.State();
		assertTrue(CarryOnCompat.updateTick(state, true, true, true));
		assertTrue(state.isCarrying());

		// Disabling config resets state and stops grace
		assertFalse(CarryOnCompat.updateTick(state, false, true, true));
		assertFalse(state.isCarrying());
		assertEquals(0, state.graceTicksRemaining());

		// Mod not loaded never activates grace
		assertFalse(CarryOnCompat.updateTick(state, true, false, true));
		assertFalse(state.isCarrying());
	}

	@Test
	void carryOnReachBonusAppliesDuringCarryGraceAndPickupOnly() {
		double bonus = 0.75;
		// Carrying
		assertEquals(bonus, CarryOnCompat.reachBonus(true, true, true, 0, false, "use_on_block", bonus));
		// In transition grace window
		assertEquals(bonus, CarryOnCompat.reachBonus(true, true, false, 5, false, "use_on_block", bonus));
		// Sneak + empty hand pickup attempt on use_on_block
		assertEquals(bonus, CarryOnCompat.reachBonus(true, true, false, 0, true, "use_on_block", bonus));

		// Not carrying, no grace, start_destroy even while sneaking with empty hand -> no bonus
		assertEquals(0.0, CarryOnCompat.reachBonus(true, true, false, 0, true, "start_destroy", bonus));
		// Not carrying, no grace, not sneaking -> no bonus
		assertEquals(0.0, CarryOnCompat.reachBonus(true, true, false, 0, false, "use_on_block", bonus));
		// Config disabled or mod not loaded -> no bonus
		assertEquals(0.0, CarryOnCompat.reachBonus(false, true, true, 10, true, "use_on_block", bonus));
		assertEquals(0.0, CarryOnCompat.reachBonus(true, false, true, 10, true, "use_on_block", bonus));
		assertEquals(0.0, CarryOnCompat.reachBonus(true, true, true, 10, true, "use_on_block", 0.0));
	}

	@Test
	void carryOnReachBonusPreventsBlockReachFalseFlagOnPickup() {
		Vec3 eye = new Vec3(0, 1.62, 0);
		// Block whose nearest face is ~5.0 blocks away (beyond 4.5 + 0.1 vanilla tolerance, within +0.75 CarryOn bonus)
		AABB block = new AABB(0, 1, 5.0, 1, 2, 6.0);
		// Without CarryOn bonus: flagged
		assertTrue(BlockReachCheck.evaluate(List.of(eye), block, 4.5, 0.1, "use_on_block").isPresent());
		// With CarryOn bonus during sneak+empty-hand pickup: allowed
		double tolerance = 0.1 + CarryOnCompat.reachBonus(true, true, false, 0, true, "use_on_block", 0.75);
		assertTrue(BlockReachCheck.evaluate(List.of(eye), block, 4.5, tolerance, "use_on_block").isEmpty());
	}
}
