package com.mejta.mejtacorpse;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import com.mejta.mejtacorpse.data.CorpseRecord;

/**
 * Pure distance, cardinal direction, Recovery Compass HUD formatting, and clickable death coordinate
 * formatting helpers for MejtaCorpse.
 */
public final class CompassTracker {
	private static final String[] CARDINALS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

	private CompassTracker() {
	}

	/** 3D Euclidean distance in blocks, rounded to the nearest whole block. */
	public static int distanceBlocks(double x1, double y1, double z1, double x2, double y2, double z2) {
		double dx = x2 - x1;
		double dy = y2 - y1;
		double dz = z2 - z1;
		return (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
	}

	/**
	 * 8-way Minecraft cardinal direction from {@code (fromX, fromZ)} to {@code (toX, toZ)}.
	 * In Minecraft, {@code -Z} is North, {@code +X} is East, {@code +Z} is South, {@code -X} is West.
	 */
	public static String cardinalDirection(double fromX, double fromZ, double toX, double toZ) {
		double dx = toX - fromX;
		double dz = toZ - fromZ;
		if (dx * dx + dz * dz < 1e-6) {
			return "HERE";
		}
		double degrees = (Math.toDegrees(Math.atan2(dx, -dz)) + 360.0) % 360.0;
		int sector = (int) Math.floor((degrees + 22.5) / 45.0) % 8;
		return CARDINALS[sector];
	}

	/** Short dimension label without the {@code minecraft:} prefix. */
	public static String shortDimension(String dimension) {
		return dimension != null && dimension.startsWith("minecraft:") ? dimension.substring(10) : String.valueOf(dimension);
	}

	/** Plain space-separated integer block coordinates suitable for clipboard copy: {@code "120 64 -45"}. */
	public static String copyableCoords(CorpseRecord corpse) {
		return (long) Math.floor(corpse.x()) + " " + (long) Math.floor(corpse.y()) + " " + (long) Math.floor(corpse.z());
	}

	/**
	 * Finds the nearest {@link CorpseRecord.State#ACTIVE} corpse in {@code dimension}; if none are in
	 * that dimension, falls back to the most recently created active corpse in any dimension.
	 */
	public static Optional<CorpseRecord> findNearestActive(List<CorpseRecord> corpses, String dimension, double x, double y, double z) {
		CorpseRecord nearestInDim = null;
		double bestDistSq = Double.POSITIVE_INFINITY;
		CorpseRecord newestOther = null;
		for (CorpseRecord c : corpses) {
			if (c.state() != CorpseRecord.State.ACTIVE) {
				continue;
			}
			if (c.dimension().equals(dimension)) {
				double dx = c.x() - x;
				double dy = c.y() - y;
				double dz = c.z() - z;
				double d2 = dx * dx + dy * dy + dz * dz;
				if (d2 < bestDistSq) {
					bestDistSq = d2;
					nearestInDim = c;
				}
			} else if (newestOther == null || c.createdMillis() > newestOther.createdMillis()) {
				newestOther = c;
			}
		}
		return Optional.ofNullable(nearestInDim != null ? nearestInDim : newestOther);
	}

	/** Returns the player's most recently created active corpse across all dimensions. */
	public static Optional<CorpseRecord> findLatestActive(List<CorpseRecord> corpses) {
		return corpses.stream()
				.filter(c -> c.state() == CorpseRecord.State.ACTIVE)
				.max(Comparator.comparingLong(CorpseRecord::createdMillis));
	}

	/** Formats the Recovery Compass action-bar HUD component. */
	public static MutableComponent formatHud(CorpseRecord corpse, String playerDimension, double px, double py, double pz) {
		long bx = (long) Math.floor(corpse.x());
		long by = (long) Math.floor(corpse.y());
		long bz = (long) Math.floor(corpse.z());
		String coordPart = " (X: " + bx + ", Y: " + by + ", Z: " + bz + ")";
		if (corpse.dimension().equals(playerDimension)) {
			int dist = distanceBlocks(px, py, pz, corpse.x(), corpse.y(), corpse.z());
			String dir = cardinalDirection(px, pz, corpse.x(), corpse.z());
			String bearing = dir.equals("HERE") ? dist + "m" : dist + "m " + dir;
			return Component.literal("Corpse: ").withStyle(ChatFormatting.GOLD)
					.append(Component.literal(bearing).withStyle(ChatFormatting.AQUA))
					.append(Component.literal(coordPart).withStyle(ChatFormatting.GRAY));
		}
		return Component.literal("Corpse in ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(shortDimension(corpse.dimension())).withStyle(ChatFormatting.AQUA))
				.append(Component.literal(coordPart).withStyle(ChatFormatting.GRAY));
	}

	/**
	 * Formats the coordinates portion of a corpse message. When {@code clickable} is true, the
	 * coordinates carry a hover tooltip and click-to-copy clipboard action.
	 */
	public static MutableComponent formatCoords(CorpseRecord corpse, boolean clickable) {
		String text = CorpseManager.where(corpse);
		if (!clickable) {
			return Component.literal(text).withStyle(ChatFormatting.GOLD);
		}
		String copy = copyableCoords(corpse);
		return Component.literal(text).withStyle(style -> style
				.withColor(ChatFormatting.GOLD)
				.withClickEvent(new ClickEvent.CopyToClipboard(copy))
				.withHoverEvent(new HoverEvent.ShowText(Component.literal("Click to copy coordinates"))));
	}

	/** Clickable {@code [Coords]} button that copies {@code "x y z"} to the player's clipboard. */
	public static MutableComponent coordsButton(CorpseRecord corpse) {
		String copy = copyableCoords(corpse);
		return Component.literal("[Coords]").withStyle(style -> style
				.withColor(ChatFormatting.AQUA)
				.withClickEvent(new ClickEvent.CopyToClipboard(copy))
				.withHoverEvent(new HoverEvent.ShowText(Component.literal("Click to copy coordinates: " + copy))));
	}
}
