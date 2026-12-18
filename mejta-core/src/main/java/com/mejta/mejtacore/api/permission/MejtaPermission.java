package com.mejta.mejtacore.api.permission;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import net.minecraft.server.permissions.PermissionLevel;

/**
 * A named server permission backed by Minecraft's operator levels and MejtaCore's configurable rank system.
 *
 * <pre>{@code
 * public static final MejtaPermission ALERTS = MejtaPermission.of("myaddon.alerts", PermissionLevel.MODERATORS)
 *     .describedAs("Receive alerts in chat");
 * }</pre>
 *
 * Declare permissions on the addon definition ({@code AddonDefinition.Builder#permissions}). Server
 * owners can change the required operator level in {@code config/mejta/mejtacore.permissions.json}, grant nodes
 * by minimum rank in {@code config/mejta/mejtacore.rankperms.json}, or attach nodes directly to ranks in
 * {@code config/mejta/mejtacore.json}.
 *
 * <p>The node must start with the owning addon's ID followed by a dot, e.g. {@code myaddon.alerts}.
 */
public final class MejtaPermission {
	/** Permission nodes: lowercase letters, digits, {@code _}, {@code -} and {@code .}; max 64 chars. */
	public static final Pattern NODE_PATTERN = Pattern.compile("[a-z][a-z0-9_-]*(\\.[a-z0-9_-]+)+");

	private final String node;
	private final PermissionLevel defaultLevel;
	private final String description;
	private final String defaultRankId;

	private MejtaPermission(String node, PermissionLevel defaultLevel, String description, String defaultRankId) {
		this.node = node;
		this.defaultLevel = defaultLevel;
		this.description = description;
		this.defaultRankId = defaultRankId;
	}

	/**
	 * @param node         e.g. {@code myaddon.alerts}
	 * @param defaultLevel operator level required unless the server owner overrides it
	 */
	public static MejtaPermission of(String node, PermissionLevel defaultLevel) {
		Objects.requireNonNull(node, "node");
		Objects.requireNonNull(defaultLevel, "defaultLevel");
		if (node.length() > 64 || !NODE_PATTERN.matcher(node).matches()) {
			throw new IllegalArgumentException("Invalid permission node '" + node + "': must look like 'addonid.name'");
		}
		return new MejtaPermission(node, defaultLevel, "", null);
	}

	/** Returns a copy with the given description (shown in the permissions config). */
	public MejtaPermission describedAs(String description) {
		return new MejtaPermission(node, defaultLevel, Objects.requireNonNull(description, "description"), defaultRankId);
	}

	/**
	 * Returns a copy that every player of {@code rankId} or higher has by default (e.g. {@code "basic"}, {@code "plus"},
	 * {@code "nitro"}). {@code null}, empty, or {@code "off"} means no rank grants it by default.
	 *
	 * @since API version 9
	 */
	public MejtaPermission grantedFrom(String rankId) {
		if (rankId == null) {
			return new MejtaPermission(node, defaultLevel, description, null);
		}
		String clean = rankId.trim().toLowerCase(Locale.ROOT);
		if (clean.isEmpty() || clean.equals("off")) {
			return new MejtaPermission(node, defaultLevel, description, null);
		}
		return new MejtaPermission(node, defaultLevel, description, clean);
	}

	public String node() {
		return node;
	}

	/** The part before the first dot: the ID of the addon that owns this permission. */
	public String owner() {
		return node.substring(0, node.indexOf('.'));
	}

	public PermissionLevel defaultLevel() {
		return defaultLevel;
	}

	public String description() {
		return description;
	}

	/** The lowest rank ID that has this node by default, or {@code null} if no rank does. @since API version 9 */
	public String defaultRankId() {
		return defaultRankId;
	}

	@Override
	public boolean equals(Object o) {
		return o instanceof MejtaPermission other && other.node.equals(node);
	}

	@Override
	public int hashCode() {
		return node.hashCode();
	}

	@Override
	public String toString() {
		return "MejtaPermission[" + node + " >= " + defaultLevel.getSerializedName() + "]";
	}
}
