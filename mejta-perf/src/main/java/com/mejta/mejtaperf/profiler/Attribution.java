package com.mejta.mejtaperf.profiler;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Works out which mod each sample's time belongs to. A sample is charged to the innermost frame that belongs
 * to a mod other than Minecraft and Java: if a mod's code is anywhere on the stack, the time is spent on its
 * behalf, even when the innermost frames are vanilla code it called. Samples with no such frame are charged
 * to Minecraft (or Java, for threads outside the game).
 *
 * <p>A frame belongs to a mod when its class does, or when it is a mixin handler that the mod injected into
 * another class: Fabric names those {@code handler$<id>$<modid>$<method>} (and similarly for
 * redirects, modifiers and wrappers).
 */
public final class Attribution {
	public static final String MINECRAFT = "minecraft";
	public static final String JAVA = "java";
	public static final String CHUNKSMITH = "chunksmith";
	public static final String UNLOADED_ACTIVITY = "unloadedactivity";
	public static final double WORLDGEN_SPIKE_THRESHOLD = 0.25;

	/** Warning produced when Chunksmith or UnloadedActivity accounts for &gt;= 25% of busy samples. */
	public record WorldgenSpike(long chunksmithSamples, double chunksmithShare,
			long unloadedActivitySamples, double unloadedActivityShare, String message) {
	}

	private static final Pattern MIXIN_METHOD = Pattern.compile("^[a-zA-Z]+\\$[a-z0-9]+\\$([a-z][a-z0-9_-]*)\\$.+");

	private final Function<String, String> classOwner;
	private final Set<String> modIds;
	private final Map<String, String> frameCache = new HashMap<>();

	/**
	 * @param classOwner the mod ID owning a class name, or {@code null} when unknown; called at most once per class
	 * @param modIds every installed mod ID, to recognise mixin handlers
	 */
	public Attribution(Function<String, String> classOwner, Set<String> modIds) {
		Map<String, String> classCache = new HashMap<>();
		this.classOwner = name -> classCache.computeIfAbsent(name, n -> {
			String owner = classOwner.apply(n);
			return owner != null ? canonicalOwner(owner) : fallbackOwner(n, modIds);
		});
		this.modIds = modIds;
	}

	/** The mod a frame ({@code class.method}) belongs to. */
	public String ownerOfFrame(String frame) {
		return frameCache.computeIfAbsent(frame, f -> {
			int dot = f.lastIndexOf('.');
			String cls = dot < 0 ? f : f.substring(0, dot);
			String method = dot < 0 ? "" : f.substring(dot + 1);
			Matcher m = MIXIN_METHOD.matcher(method);
			if (m.matches()) {
				String mixinOwner = m.group(1);
				String canonical = canonicalOwner(mixinOwner);
				if (modIds.contains(mixinOwner) || CHUNKSMITH.equals(canonical) || UNLOADED_ACTIVITY.equals(canonical)) {
					return canonical;
				}
			}
			return classOwner.apply(stripHidden(cls));
		});
	}

	/** Normalises known aliases (e.g. {@code unloaded-activity} / {@code unloaded_activity}) to canonical mod IDs. */
	public static String canonicalOwner(String owner) {
		if (owner == null) {
			return null;
		}
		String norm = owner.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
		if (norm.equals(CHUNKSMITH)) {
			return CHUNKSMITH;
		}
		if (norm.equals(UNLOADED_ACTIVITY)) {
			return UNLOADED_ACTIVITY;
		}
		return owner;
	}

	/** {@code Foo$$Lambda/0x1234} and similar generated classes belong to {@code Foo}. */
	static String stripHidden(String cls) {
		int lambda = cls.indexOf("$$Lambda");
		if (lambda > 0) {
			return cls.substring(0, lambda);
		}
		int slash = cls.indexOf('/');
		return slash > 0 ? cls.substring(0, slash) : cls;
	}

	/** By package when the class's file is unknown: Java's own, Minecraft's, or a package segment that is a mod ID. */
	static String fallbackOwner(String cls, Set<String> modIds) {
		if (cls.startsWith("java.") || cls.startsWith("jdk.") || cls.startsWith("sun.") || cls.startsWith("com.sun.")) {
			return JAVA;
		}
		if (cls.startsWith("net.minecraft.") || cls.startsWith("com.mojang.")) {
			return MINECRAFT;
		}
		String[] parts = cls.split("\\.");
		for (int i = parts.length - 2; i >= 0; i--) {
			String part = parts[i];
			if (modIds.contains(part) && !part.equals(MINECRAFT) && !part.equals(JAVA)) {
				return canonicalOwner(part);
			}
			String norm = part.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
			if (norm.equals(CHUNKSMITH) || norm.contains(CHUNKSMITH)) {
				return CHUNKSMITH;
			}
			if (norm.equals(UNLOADED_ACTIVITY) || norm.contains(UNLOADED_ACTIVITY)) {
				return UNLOADED_ACTIVITY;
			}
		}
		return "unknown";
	}

	/**
	 * Checks whether {@code chunksmith} or {@code unloadedactivity} accounts for at least 25% of busy
	 * samples, returning a structured warning advising staff to pause or throttle background worldgen or
	 * unloaded chunk simulation.
	 */
	public static Optional<WorldgenSpike> detectWorldgenSpike(Map<String, Long> byMod, long busySamples) {
		if (busySamples <= 0 || byMod == null || byMod.isEmpty()) {
			return Optional.empty();
		}
		long cs = byMod.getOrDefault(CHUNKSMITH, 0L);
		long ua = byMod.getOrDefault(UNLOADED_ACTIVITY, 0L);
		boolean csSpike = cs * 4L >= busySamples;
		boolean uaSpike = ua * 4L >= busySamples;
		if (!csSpike && !uaSpike) {
			return Optional.empty();
		}
		double csShare = cs / (double) busySamples;
		double uaShare = ua / (double) busySamples;
		List<String> culprits = new ArrayList<>();
		if (csSpike) {
			culprits.add(String.format(Locale.ROOT, "chunksmith %.1f%%", csShare * 100));
		}
		if (uaSpike) {
			culprits.add(String.format(Locale.ROOT, "unloadedactivity %.1f%%", uaShare * 100));
		}
		String message = "Background worldgen/unloaded-chunk spike (" + String.join(", ", culprits)
				+ " of busy samples). Pause or throttle Chunksmith background worldgen or UnloadedActivity simulation.";
		return Optional.of(new WorldgenSpike(cs, csShare, ua, uaShare, message));
	}

	public static Optional<WorldgenSpike> detectWorldgenSpike(ProfileReport.Summary summary) {
		return summary == null ? Optional.empty() : detectWorldgenSpike(summary.byMod(), summary.busy());
	}

	static boolean isVanilla(String owner) {
		return owner.equals(MINECRAFT) || owner.equals(JAVA) || owner.equals("unknown") || owner.equals("fabricloader")
				|| owner.equals("mixinextras");
	}

	/** Samples per mod over the whole tree, most first. {@code skip} removes subtrees (for example idle samples). */
	public Map<String, Long> byMod(CallTree tree, java.util.function.Predicate<List<String>> skip) {
		Map<String, Long> totals = new HashMap<>();
		walk(tree.root(), new java.util.ArrayList<>(), null, totals, skip);
		Map<String, Long> sorted = new LinkedHashMap<>();
		totals.entrySet().stream()
				.sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
				.forEach(e -> sorted.put(e.getKey(), e.getValue()));
		return sorted;
	}

	private void walk(CallTree.Node node, List<String> path, String charged, Map<String, Long> totals,
			java.util.function.Predicate<List<String>> skip) {
		String current = charged;
		boolean pushed = false;
		if (!node.frame().equals("<root>")) {
			path.add(node.frame());
			pushed = true;
			String owner = ownerOfFrame(node.frame());
			if (!isVanilla(owner)) {
				current = owner;
			} else if (current == null || isVanilla(current)) {
				// Minecraft beats Java: a JDK call made by the game is the game's time.
				current = current != null && current.equals(MINECRAFT) ? MINECRAFT : owner.equals(MINECRAFT) ? MINECRAFT : JAVA;
			}
		}
		if (node.self() > 0 && !skip.test(path)) {
			totals.merge(current == null ? JAVA : current, node.self(), Long::sum);
		}
		for (CallTree.Node child : node.children()) {
			walk(child, path, current, totals, skip);
		}
		if (pushed) {
			path.remove(path.size() - 1);
		}
	}
}
