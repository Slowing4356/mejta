package com.mejta.mejtacore.queue;

import java.util.Optional;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.NameAndId;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.chat.TextFormatter;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.core.CoreSettings;
import com.mejta.mejtacore.logging.MejtaLog;
import com.mejta.mejtacore.permissions.PermissionRegistry;

/**
 * Priority Queue ({@code mejtacore.queue.priority}): reserves configurable soft slots above {@code max-players} for
 * supporters (e.g. Nitro) and staff.
 */
public final class PriorityQueue {
	private static volatile ConfigHandle config;

	private PriorityQueue() {
	}

	public static void register(ConfigHandle coreConfig) {
		config = coreConfig;
	}

	/**
	 * Whether a joining player may use one of the reserved priority slots above {@code maxPlayers}.
	 */
	public static boolean allowPrioritySlot(MinecraftServer server, NameAndId profile, int onlineCount, int maxPlayers) {
		ConfigHandle c = config;
		if (c == null || !c.get(CoreSettings.QUEUE_PRIORITY_ENABLED)) {
			return false;
		}
		int reserved = c.get(CoreSettings.QUEUE_PRIORITY_SLOTS);
		boolean hasPriority = server != null && profile != null
				&& MejtaCoreAPI.hasPermission(server, profile, PermissionRegistry.QUEUE_PRIORITY);
		boolean allowed = canEnterOverflow(onlineCount, maxPlayers, reserved, hasPriority);
		if (allowed && profile != null) {
			MejtaLog.CORE.info("[queue] Priority slot granted to {} ({}/{}+{})",
					profile.name(), onlineCount + 1, maxPlayers, reserved);
		}
		return allowed;
	}

	/** Pure rule check for unit tests. */
	public static boolean canEnterOverflow(int onlineCount, int maxPlayers, int reservedSlots, boolean hasPriority) {
		return hasPriority && reservedSlots > 0 && onlineCount < maxPlayers + reservedSlots;
	}

	/** Optional custom disconnect message when a non-priority player is turned away because the server is full. */
	public static Optional<Component> fullMessage() {
		ConfigHandle c = config;
		if (c == null || !c.get(CoreSettings.QUEUE_PRIORITY_ENABLED)) {
			return Optional.empty();
		}
		String msg = c.get(CoreSettings.QUEUE_PRIORITY_FULL_MSG);
		return msg == null || msg.isBlank() ? Optional.empty() : Optional.of(TextFormatter.format(msg));
	}
}
