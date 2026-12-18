package com.mejta.mejtacore.permissions;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.UUID;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.permission.MejtaPermission;
import com.mejta.mejtacore.api.permission.PermissionService;
import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtacore.ranks.Ranks;

/**
 * {@link PermissionService} implementation supporting boolean permissions, wildcards, {@code -node} negations,
 * and numeric/string permission scaling ({@code getInt}, {@code getMinInt}, {@code getString}) across the rank
 * inheritance chain.
 */
public final class Permissions implements PermissionService {
	private static final Permissions INSTANCE = new Permissions();

	private Permissions() {
	}

	public static Permissions get() {
		return INSTANCE;
	}

	@Override
	public boolean has(ServerPlayer player, String node) {
		if (player == null || node == null || node.isBlank()) {
			return false;
		}
		String clean = node.trim().toLowerCase(Locale.ROOT);
		Optional<MejtaPermission> registered = PermissionRegistry.find(clean);
		if (registered.isPresent()) {
			return PermissionRegistry.check(player.permissions(), player.getUUID(), registered.get());
		}
		return PermissionRegistry.byRankNode(player.getUUID(), clean);
	}

	@Override
	public boolean has(ServerPlayer player, MejtaPermission permission) {
		if (player == null || permission == null) {
			return false;
		}
		return PermissionRegistry.check(player.permissions(), player.getUUID(), permission);
	}

	@Override
	public boolean has(UUID player, String node) {
		if (player == null || node == null || node.isBlank()) {
			return false;
		}
		return PermissionRegistry.byRankNode(player, node.trim().toLowerCase(Locale.ROOT));
	}

	@Override
	public boolean has(CommandSourceStack source, String node) {
		if (source == null || node == null || node.isBlank()) {
			return false;
		}
		ServerPlayer player = source.getPlayer();
		if (player != null) {
			return has(player, node);
		}
		String clean = node.trim().toLowerCase(Locale.ROOT);
		Optional<MejtaPermission> registered = PermissionRegistry.find(clean);
		return registered.map(p -> PermissionRegistry.check(source.permissions(), p)).orElse(true);
	}

	@Override
	public int getInt(ServerPlayer player, String prefix, int defaultValue) {
		return player == null ? defaultValue : getInt(player.getUUID(), prefix, defaultValue);
	}

	@Override
	public int getInt(UUID player, String prefix, int defaultValue) {
		return resolveInt(chainFor(player), prefix, true).orElse(defaultValue);
	}

	@Override
	public int getMinInt(ServerPlayer player, String prefix, int defaultValue) {
		return player == null ? defaultValue : getMinInt(player.getUUID(), prefix, defaultValue);
	}

	@Override
	public int getMinInt(UUID player, String prefix, int defaultValue) {
		return resolveInt(chainFor(player), prefix, false).orElse(defaultValue);
	}

	@Override
	public OptionalInt findInt(UUID player, String prefix) {
		return resolveInt(chainFor(player), prefix, true);
	}

	@Override
	public double getDouble(ServerPlayer player, String prefix, double defaultValue) {
		return player == null ? defaultValue : getDouble(player.getUUID(), prefix, defaultValue);
	}

	@Override
	public double getDouble(UUID player, String prefix, double defaultValue) {
		return resolveDouble(chainFor(player), prefix, true).orElse(defaultValue);
	}

	@Override
	public double getMinDouble(ServerPlayer player, String prefix, double defaultValue) {
		return player == null ? defaultValue : getMinDouble(player.getUUID(), prefix, defaultValue);
	}

	@Override
	public double getMinDouble(UUID player, String prefix, double defaultValue) {
		return resolveDouble(chainFor(player), prefix, false).orElse(defaultValue);
	}

	@Override
	public OptionalDouble findDouble(UUID player, String prefix) {
		return resolveDouble(chainFor(player), prefix, false);
	}

	@Override
	public String getString(ServerPlayer player, String prefix, String defaultValue) {
		return player == null ? defaultValue : getString(player.getUUID(), prefix, defaultValue);
	}

	@Override
	public String getString(UUID player, String prefix, String defaultValue) {
		return resolveString(chainFor(player), prefix).orElse(defaultValue);
	}

	private static List<Rank> chainFor(UUID player) {
		Rank rank = Ranks.get().rank(player);
		return Ranks.get().inheritanceChain(rank);
	}

	/**
	 * Evaluates a boolean node against a rank inheritance chain (ordered most-specific rank first).
	 * Returns {@code Boolean.TRUE} if granted, {@code Boolean.FALSE} if explicitly negated ({@code -node}),
	 * or {@code null} if not mentioned in the chain.
	 */
	public static Boolean matchRankNode(List<Rank> chain, String node) {
		String target = node.toLowerCase(Locale.ROOT);
		for (Rank rank : chain) {
			// Exact match / exact negation on this rank has priority over wildcards on this rank
			Boolean exact = null;
			Boolean wildcard = null;
			for (String raw : rank.permissions()) {
				boolean negated = raw.startsWith("-");
				String pattern = negated ? raw.substring(1) : raw;
				if (pattern.equals(target)) {
					exact = !negated;
				} else if (matchesWildcard(pattern, target)) {
					if (wildcard == null || !negated) {
						wildcard = !negated;
					}
				}
			}
			if (exact != null) {
				return exact;
			}
			if (wildcard != null) {
				return wildcard;
			}
		}
		return null;
	}

	private static boolean matchesWildcard(String pattern, String target) {
		if (pattern.equals("*")) {
			return true;
		}
		if (pattern.endsWith(".*")) {
			String base = pattern.substring(0, pattern.length() - 1); // keeps trailing dot
			return target.startsWith(base);
		}
		return false;
	}

	/**
	 * Walks the inheritance chain from child to root. The first rank defining any {@code <prefix>.<int>} node
	 * determines the value (child overrides parent). If a single rank has multiple matching nodes, {@code preferMax}
	 * picks the highest (or lowest when false).
	 */
	public static OptionalInt resolveInt(List<Rank> chain, String prefix, boolean preferMax) {
		if (prefix == null || prefix.isBlank()) {
			return OptionalInt.empty();
		}
		String dotPrefix = prefix.trim().toLowerCase(Locale.ROOT);
		if (!dotPrefix.endsWith(".")) {
			dotPrefix = dotPrefix + ".";
		}
		for (Rank rank : chain) {
			boolean found = false;
			int best = preferMax ? Integer.MIN_VALUE : Integer.MAX_VALUE;
			for (String perm : rank.permissions()) {
				if (perm.startsWith("-") || !perm.startsWith(dotPrefix)) {
					continue;
				}
				String suffix = perm.substring(dotPrefix.length());
				if (suffix.indexOf('.') >= 0) {
					continue;
				}
				try {
					int value = Integer.parseInt(suffix);
					if (!found || (preferMax ? value > best : value < best)) {
						best = value;
						found = true;
					}
				} catch (NumberFormatException ignored) {
					// non-numeric sibling node (e.g. mejtaqol.teleport.warmup.short)
				}
			}
			if (found) {
				return OptionalInt.of(best);
			}
		}
		return OptionalInt.empty();
	}

	/**
	 * Walks the inheritance chain from child to root. The first rank defining any {@code <prefix>.<double>} node
	 * (including decimals with a dot such as {@code 0.75} or integers such as {@code 2}) determines the value.
	 */
	public static OptionalDouble resolveDouble(List<Rank> chain, String prefix, boolean preferMax) {
		if (prefix == null || prefix.isBlank()) {
			return OptionalDouble.empty();
		}
		String dotPrefix = prefix.trim().toLowerCase(Locale.ROOT);
		if (!dotPrefix.endsWith(".")) {
			dotPrefix = dotPrefix + ".";
		}
		for (Rank rank : chain) {
			boolean found = false;
			double best = preferMax ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
			for (String perm : rank.permissions()) {
				if (perm.startsWith("-") || !perm.startsWith(dotPrefix)) {
					continue;
				}
				String suffix = perm.substring(dotPrefix.length());
				if (suffix.isEmpty()) {
					continue;
				}
				try {
					double value = Double.parseDouble(suffix);
					if (Double.isFinite(value) && (!found || (preferMax ? value > best : value < best))) {
						best = value;
						found = true;
					}
				} catch (NumberFormatException ignored) {
					// non-numeric sibling node (e.g. mejtaqol.teleport.warmup.short)
				}
			}
			if (found) {
				return OptionalDouble.of(best);
			}
		}
		return OptionalDouble.empty();
	}

	/**
	 * Walks the inheritance chain from child to root and returns the suffix of the first matching
	 * {@code <prefix>.<value>} node.
	 */
	public static Optional<String> resolveString(List<Rank> chain, String prefix) {
		if (prefix == null || prefix.isBlank()) {
			return Optional.empty();
		}
		String dotPrefix = prefix.trim().toLowerCase(Locale.ROOT);
		if (!dotPrefix.endsWith(".")) {
			dotPrefix = dotPrefix + ".";
		}
		for (Rank rank : chain) {
			for (String perm : rank.permissions()) {
				if (perm.startsWith("-") || !perm.startsWith(dotPrefix)) {
					continue;
				}
				String suffix = perm.substring(dotPrefix.length());
				if (!suffix.isEmpty() && suffix.indexOf('.') < 0) {
					return Optional.of(suffix);
				}
			}
		}
		return Optional.empty();
	}
}
