package com.mejta.mejtaac.compat;

import java.lang.reflect.Method;

import org.jspecify.annotations.Nullable;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Runtime compatibility with the CarryOn mod (zero compile-time dependency).
 *
 * <p>CarryOn applies and removes movement-speed modifiers / Slowness when picking up or placing
 * blocks and entities, and allows sneak + empty-hand pickup/placement interactions that can sit
 * slightly beyond strict vanilla block reach tolerances. This helper detects carrying state safely
 * via cached reflection (with vanilla passenger/Slowness fallbacks) and provides:
 * <ul>
 *   <li>a {@value #GRACE_TICKS}-tick transition window whenever carrying starts or ends so
 *       {@code movement.speed} resets during client-server attribute latency;</li>
 *   <li>a configurable reach tolerance bonus for {@code interaction.block_reach} while carrying,
 *       in the transition grace window, or attempting a sneak + empty-hand {@code use_on_block}
 *       pickup.</li>
 * </ul>
 */
public final class CarryOnCompat {
	public static final String MOD_ID = "carryon";
	/** Client ticks after carrying starts or ends during which speed predictions are reset. */
	public static final int GRACE_TICKS = 15;

	private static final String DATA_MANAGER_CLASS = "tschipp.carryon.common.carry.CarryOnDataManager";

	private static volatile Boolean modLoaded;
	private static volatile boolean reflectionInitialized;
	private static volatile @Nullable Method getCarryOnDataMethod;
	private static volatile @Nullable Method isCarryingMethod;

	/** Per-player CarryOn transition state. */
	public static final class State {
		boolean wasCarrying;
		int graceTicks;

		public void reset() {
			wasCarrying = false;
			graceTicks = 0;
		}

		public boolean isCarrying() {
			return wasCarrying;
		}

		public int graceTicksRemaining() {
			return graceTicks;
		}
	}

	private CarryOnCompat() {
	}

	/** Whether CarryOn is loaded in the current Fabric runtime. */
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

	/**
	 * Advances the per-player CarryOn state by one client tick.
	 *
	 * @return {@code true} if the player is inside a CarryOn start/end transition grace window
	 *         and {@code movement.speed} should treat this tick as untrusted
	 */
	public static boolean onClientTick(ServerPlayer player, State state, boolean enabled) {
		if (!enabled || !isModLoaded()) {
			state.reset();
			return false;
		}
		boolean carryingNow = isCarrying(player, state.wasCarrying);
		return updateTick(state, true, true, carryingNow);
	}

	/**
	 * Pure tick transition helper for unit testing.
	 *
	 * @return {@code true} while the player is in the transition grace window (speed untrusted)
	 */
	static boolean updateTick(State state, boolean enabled, boolean modLoaded, boolean carryingNow) {
		if (!enabled || !modLoaded) {
			state.reset();
			return false;
		}
		if (carryingNow != state.wasCarrying) {
			state.wasCarrying = carryingNow;
			state.graceTicks = GRACE_TICKS;
		} else if (state.graceTicks > 0) {
			state.graceTicks--;
		}
		return state.graceTicks > 0;
	}

	/**
	 * Extra block-reach tolerance for CarryOn pickup/placement interactions.
	 */
	public static double reachBonus(ServerPlayer player, State state, boolean enabled, String action,
			double configuredBonus) {
		if (!enabled || !isModLoaded() || configuredBonus <= 0.0) {
			return 0.0;
		}
		boolean carrying = state.wasCarrying || isCarrying(player, state.wasCarrying);
		boolean sneakingEmpty = player.isShiftKeyDown() && player.getMainHandItem().isEmpty();
		return reachBonus(true, true, carrying, state.graceTicks, sneakingEmpty, action, configuredBonus);
	}

	/**
	 * Pure block-reach bonus helper for unit testing.
	 */
	static double reachBonus(boolean enabled, boolean modLoaded, boolean carrying, int graceTicksRemaining,
			boolean sneakingWithEmptyHand, String action, double configuredBonus) {
		if (!enabled || !modLoaded || configuredBonus <= 0.0) {
			return 0.0;
		}
		boolean pickupAttempt = sneakingWithEmptyHand && "use_on_block".equals(action);
		if (carrying || graceTicksRemaining > 0 || pickupAttempt) {
			return configuredBonus;
		}
		return 0.0;
	}

	/**
	 * Detects whether {@code player} is currently carrying a block or entity via CarryOn:
	 * <ol>
	 *   <li>Non-player passenger on the player;</li>
	 *   <li>Cached reflection against CarryOn's {@code CarryOnDataManager.getCarryOnData(player).isCarrying()};</li>
	 *   <li>Fallback heuristic when reflection is unavailable: Slowness effect while both hands are
	 *       empty and the player is sneaking or was already carrying.</li>
	 * </ol>
	 */
	public static boolean isCarrying(ServerPlayer player, boolean previouslyCarrying) {
		if (hasNonPlayerPassenger(player)) {
			return true;
		}
		Boolean reflected = checkCarryOnReflection(player);
		if (reflected != null) {
			return reflected;
		}
		return player.hasEffect(MobEffects.SLOWNESS)
				&& player.getMainHandItem().isEmpty()
				&& player.getOffhandItem().isEmpty()
				&& (player.isShiftKeyDown() || previouslyCarrying);
	}

	private static boolean hasNonPlayerPassenger(ServerPlayer player) {
		for (Entity passenger : player.getPassengers()) {
			if (!(passenger instanceof Player)) {
				return true;
			}
		}
		return false;
	}

	private static @Nullable Boolean checkCarryOnReflection(ServerPlayer player) {
		if (!reflectionInitialized) {
			initReflection();
		}
		Method getData = getCarryOnDataMethod;
		Method isCarrying = isCarryingMethod;
		if (getData == null || isCarrying == null) {
			return null;
		}
		try {
			Object data = getData.invoke(null, player);
			if (data == null) {
				return Boolean.FALSE;
			}
			Object result = isCarrying.invoke(data);
			return result instanceof Boolean b ? b : Boolean.FALSE;
		} catch (Throwable t) {
			return null;
		}
	}

	private static synchronized void initReflection() {
		if (reflectionInitialized) {
			return;
		}
		try {
			Class<?> manager = Class.forName(DATA_MANAGER_CLASS);
			Method getData = manager.getMethod("getCarryOnData", Player.class);
			Class<?> dataClass = getData.getReturnType();
			Method carrying = dataClass.getMethod("isCarrying");
			getCarryOnDataMethod = getData;
			isCarryingMethod = carrying;
		} catch (Throwable ignored) {
			getCarryOnDataMethod = null;
			isCarryingMethod = null;
		} finally {
			reflectionInitialized = true;
		}
	}
}
