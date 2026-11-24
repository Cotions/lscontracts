package dev.lscontracts;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Loose text matching for server text that uses small-caps and legacy colour codes. */
public final class Text {
	private Text() {}

	private static final String SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀѕꜱᴛᴜᴠᴡʏᴢ";
	private static final String PLAIN = "abcdefghijklmnopqrsstuvwyz";
	private static final Pattern LEGACY = Pattern.compile("§.");
	private static final Pattern FRACTION = Pattern.compile("([0-9][0-9,.]*\\s*[kmb]?)\\s*/\\s*([0-9][0-9,.]*\\s*[kmb]?)");

	/** Lower-case, small caps to ASCII, legacy colour codes removed, whitespace collapsed. */
	public static String norm(String s) {
		if (s == null) return "";
		s = LEGACY.matcher(s).replaceAll("");
		StringBuilder b = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			int idx = SMALL.indexOf(c);
			b.append(idx >= 0 ? PLAIN.charAt(idx) : c);
		}
		return b.toString().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
	}

	/** Parses "14,592", "2k", "1.25m". Returns -1 on failure. */
	public static long num(String s) {
		if (s == null) return -1;
		s = s.trim().toLowerCase(Locale.ROOT).replace(",", "").replace(" ", "");
		if (s.isEmpty()) return -1;
		double mult = 1;
		char last = s.charAt(s.length() - 1);
		if (last == 'k') mult = 1e3;
		else if (last == 'm') mult = 1e6;
		else if (last == 'b') mult = 1e9;
		if (mult != 1) s = s.substring(0, s.length() - 1);
		try {
			return Math.round(Double.parseDouble(s) * mult);
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	/** True when the number string was abbreviated (k/m/b), so it is not exact. */
	public static boolean abbreviated(String s) {
		return s != null && s.trim().toLowerCase(Locale.ROOT).matches(".*[0-9.][kmb]$");
	}

	/** Finds "a/b" in a normalised line. Returns {a, b} or null. */
	public static long[] fraction(String normLine) {
		Matcher m = FRACTION.matcher(normLine);
		if (!m.find()) return null;
		long a = num(m.group(1)), b = num(m.group(2));
		if (a < 0 || b <= 0) return null;
		return new long[] {a, b};
	}

	public static String fmt(long n) {
		return String.format(Locale.ROOT, "%,d", n);
	}
}
