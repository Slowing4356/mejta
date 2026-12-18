package com.mejta.mejtacore.api.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

/**
 * Parses rich chat text with legacy {@code &} formatting codes, hex colors ({@code &#RRGGBB} or {@code <#RRGGBB>}),
 * and multi-stop gradients ({@code <gradient:#RRGGBB:#RRGGBB>text</gradient>}).
 *
 * <p>Permission-gated chat parsing passes flags so players only use styles they have permission for
 * ({@code mejtacore.chat.color}, {@code mejtacore.chat.hex}, {@code mejtacore.chat.gradient}).
 *
 * @since API version 9
 */
public final class TextFormatter {
	private static final Pattern GRADIENT_TAG = Pattern.compile(
			"<gradient:((?:#[0-9a-fA-F]{6})(?::#[0-9a-fA-F]{6})+)>(.*?)</gradient>",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

	private TextFormatter() {
	}

	/** Parses with all formatting enabled (for server configs, prefixes, templates). */
	public static MutableComponent format(String text) {
		return format(text, true, true, true);
	}

	/** Parses {@code text} allowing only the enabled style features. */
	public static MutableComponent format(String text, boolean allowColor, boolean allowHex, boolean allowGradient) {
		if (text == null || text.isEmpty()) {
			return Component.empty();
		}
		if (!allowColor && !allowHex && !allowGradient) {
			return Component.literal(text);
		}
		if (!allowGradient) {
			return parseInline(text, Style.EMPTY, allowColor, allowHex);
		}
		MutableComponent out = Component.empty();
		Matcher matcher = GRADIENT_TAG.matcher(text);
		int last = 0;
		while (matcher.find()) {
			if (matcher.start() > last) {
				out.append(parseInline(text.substring(last, matcher.start()), Style.EMPTY, allowColor, allowHex));
			}
			int[] stops = parseStops(matcher.group(1));
			String inner = matcher.group(2);
			out.append(applyGradient(inner, stops, allowColor));
			last = matcher.end();
		}
		if (last < text.length()) {
			out.append(parseInline(text.substring(last), Style.EMPTY, allowColor, allowHex));
		}
		return out;
	}

	/** Parses a {@code #RRGGBB} hex string into an RGB int, or {@code -1} if invalid. */
	public static int parseHexColor(String hex) {
		if (hex == null) {
			return -1;
		}
		String s = hex.trim();
		if (s.startsWith("#")) {
			s = s.substring(1);
		}
		if (s.length() != 6) {
			return -1;
		}
		try {
			return Integer.parseInt(s, 16) & 0xFFFFFF;
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	/** Closest vanilla {@link ChatFormatting} color for scoreboard team color fallback. */
	public static ChatFormatting nearestChatColor(int rgb) {
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		ChatFormatting best = ChatFormatting.WHITE;
		long bestDist = Long.MAX_VALUE;
		for (ChatFormatting cf : ChatFormatting.values()) {
			Integer color = cf.getColor();
			if (color == null) {
				continue;
			}
			int cr = (color >> 16) & 0xFF;
			int cg = (color >> 8) & 0xFF;
			int cb = color & 0xFF;
			long dr = r - cr;
			long dg = g - cg;
			long db = b - cb;
			long dist = dr * dr + dg * dg + db * db;
			if (dist < bestDist) {
				bestDist = dist;
				best = cf;
			}
		}
		return best;
	}

	/** Strips formatting tags and legacy codes, returning plain readable text. */
	public static String strip(String text) {
		if (text == null || text.isEmpty()) {
			return "";
		}
		return format(text, true, true, true).getString();
	}

	private static int[] parseStops(String stopsStr) {
		String[] parts = stopsStr.split(":");
		int[] out = new int[parts.length];
		for (int i = 0; i < parts.length; i++) {
			int rgb = parseHexColor(parts[i]);
			out[i] = rgb < 0 ? 0xFFFFFF : rgb;
		}
		return out;
	}

	private static MutableComponent applyGradient(String inner, int[] stops, boolean allowFormatting) {
		// Extract characters with any active format flags (&l, &o, &n, &m, &k) inside the gradient
		record StyledChar(String ch, boolean bold, boolean italic, boolean underline, boolean strike, boolean obf) {
		}
		List<StyledChar> chars = new ArrayList<>();
		boolean bold = false, italic = false, underline = false, strike = false, obf = false;
		for (int i = 0; i < inner.length(); i++) {
			char c = inner.charAt(i);
			if (allowFormatting && c == '&' && i + 1 < inner.length()) {
				char next = Character.toLowerCase(inner.charAt(i + 1));
				if (next == '&') {
					chars.add(new StyledChar("&", bold, italic, underline, strike, obf));
					i++;
					continue;
				}
				switch (next) {
					case 'l' -> { bold = true; i++; continue; }
					case 'o' -> { italic = true; i++; continue; }
					case 'n' -> { underline = true; i++; continue; }
					case 'm' -> { strike = true; i++; continue; }
					case 'k' -> { obf = true; i++; continue; }
					case 'r' -> { bold = italic = underline = strike = obf = false; i++; continue; }
					default -> { /* fall through */ }
				}
			}
			int cp = inner.codePointAt(i);
			int len = Character.charCount(cp);
			chars.add(new StyledChar(inner.substring(i, i + len), bold, italic, underline, strike, obf));
			i += len - 1;
		}

		MutableComponent out = Component.empty();
		int total = chars.size();
		if (total == 0) {
			return out;
		}
		for (int i = 0; i < total; i++) {
			float t = total == 1 ? 0f : (float) i / (float) (total - 1);
			int rgb = interpolate(stops, t);
			StyledChar sc = chars.get(i);
			Style style = Style.EMPTY.withColor(TextColor.fromRgb(rgb));
			if (sc.bold()) style = style.withBold(true);
			if (sc.italic()) style = style.withItalic(true);
			if (sc.underline()) style = style.withUnderlined(true);
			if (sc.strike()) style = style.withStrikethrough(true);
			if (sc.obf()) style = style.withObfuscated(true);
			out.append(Component.literal(sc.ch()).withStyle(style));
		}
		return out;
	}

	static int interpolate(int[] stops, float t) {
		if (stops.length == 0) {
			return 0xFFFFFF;
		}
		if (stops.length == 1 || t <= 0f) {
			return stops[0];
		}
		if (t >= 1f) {
			return stops[stops.length - 1];
		}
		float scaled = t * (stops.length - 1);
		int idx = Math.min(stops.length - 2, (int) Math.floor(scaled));
		float local = scaled - idx;
		int c1 = stops[idx];
		int c2 = stops[idx + 1];
		int r = Math.round(((c1 >> 16) & 0xFF) + (((c2 >> 16) & 0xFF) - ((c1 >> 16) & 0xFF)) * local);
		int g = Math.round(((c1 >> 8) & 0xFF) + (((c2 >> 8) & 0xFF) - ((c1 >> 8) & 0xFF)) * local);
		int b = Math.round((c1 & 0xFF) + ((c2 & 0xFF) - (c1 & 0xFF)) * local);
		return ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
	}

	private static MutableComponent parseInline(String text, Style initialStyle, boolean allowColor, boolean allowHex) {
		MutableComponent out = Component.empty();
		Style style = initialStyle;
		StringBuilder run = new StringBuilder();
		int len = text.length();
		for (int i = 0; i < len; i++) {
			char c = text.charAt(i);
			// <#RRGGBB>
			if (allowHex && c == '<' && i + 8 < len && text.charAt(i + 1) == '#' && text.charAt(i + 8) == '>') {
				int rgb = parseHexColor(text.substring(i + 1, i + 8));
				if (rgb >= 0) {
					flush(out, run, style);
					style = Style.EMPTY.withColor(TextColor.fromRgb(rgb));
					i += 8;
					continue;
				}
			}
			// &#RRGGBB
			if (allowHex && c == '&' && i + 7 < len && text.charAt(i + 1) == '#') {
				int rgb = parseHexColor(text.substring(i + 1, i + 8));
				if (rgb >= 0) {
					flush(out, run, style);
					style = Style.EMPTY.withColor(TextColor.fromRgb(rgb));
					i += 7;
					continue;
				}
			}
			// Legacy & codes
			if (allowColor && c == '&' && i + 1 < len) {
				char next = Character.toLowerCase(text.charAt(i + 1));
				if (next == '&') {
					run.append('&');
					i++;
					continue;
				}
				ChatFormatting format = ChatFormatting.getByCode(next);
				if (format != null) {
					flush(out, run, style);
					style = format == ChatFormatting.RESET ? Style.EMPTY
							: format.isColor() ? Style.EMPTY.withColor(format) : style.applyFormat(format);
					i++;
					continue;
				}
			}
			run.append(c);
		}
		flush(out, run, style);
		return out;
	}

	private static void flush(MutableComponent out, StringBuilder run, Style style) {
		if (!run.isEmpty()) {
			out.append(Component.literal(run.toString()).withStyle(style));
			run.setLength(0);
		}
	}

	/** Formats playtime ticks into a human-readable string like {@code 12h 34m} or {@code 45m}. */
	public static String formatPlaytime(long ticks) {
		long totalMinutes = Math.max(0L, ticks) / (20L * 60L);
		long hours = totalMinutes / 60L;
		long minutes = totalMinutes % 60L;
		if (hours > 0) {
			return String.format(Locale.ROOT, "%dh %dm", hours, minutes);
		}
		return String.format(Locale.ROOT, "%dm", minutes);
	}
}
