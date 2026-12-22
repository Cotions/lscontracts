package dev.lscontracts;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Credits, XP and blocks you make: last minute, 10 minutes, hour and this session.
 * Counted from what the server tells you: the "+558XP (...) • +16.74☀" bar for each block, and chat lines.
 * No game classes, so it can be tested alone.
 */
public final class Money {
	private Money() {}

	/** One line on the money screen: how often it happened and what it paid. */
	public static final class Source {
		public long count;
		public double credits;
	}

	/** Counted in the per-hour numbers. */
	public static final Map<String, Source> earned = new LinkedHashMap<>();
	/** One-offs (sales, crates, quests...): listed, but they would make the per-hour numbers meaningless. */
	public static final Map<String, Source> extra = new LinkedHashMap<>();
	/** Everything that went off (Serendipity, pets, tool passives...) -> times. */
	public static final Map<String, Long> triggers = new LinkedHashMap<>();

	public static final String MINING = "Mining", FORGE = "Forge Pet";

	// ---------- rolling hour, one slot per second ----------
	private static final int SLOTS = 3600;
	private static final double[] credits = new double[SLOTS];
	private static final long[] blocks = new long[SLOTS], xp = new long[SLOTS], slotSecond = new long[SLOTS];
	private static long startedAt, blockTotal, xpTotal;
	private static double creditTotal;
	/** Last block's own payout. */
	public static double lastCredits;
	public static long lastXp;

	private static int slot(long now) {
		if (startedAt == 0) startedAt = now;
		long sec = now / 1000;
		int i = (int) (sec % SLOTS);
		if (slotSecond[i] != sec) { // left over from an hour ago
			slotSecond[i] = sec;
			credits[i] = 0;
			blocks[i] = 0;
			xp[i] = 0;
		}
		return i;
	}

	/** Totals over a stretch of time; perHour() scales them. */
	public record Window(double credits, long blocks, long xp, double seconds) {
		public double creditsPerHour() {
			return credits * 3600 / seconds;
		}

		public double xpPerHour() {
			return xp * 3600 / seconds;
		}

		public double blocksPerMinute() {
			return blocks * 60 / seconds;
		}
	}

	/** The last this many seconds (at most an hour). Started later than that: only the time since the start counts. */
	public static Window last(int seconds, long now) {
		long sec = now / 1000;
		double c = 0;
		long b = 0, x = 0;
		for (int i = 0; i < SLOTS; i++) {
			if (slotSecond[i] <= sec - seconds || slotSecond[i] > sec) continue;
			c += credits[i];
			b += blocks[i];
			x += xp[i];
		}
		return new Window(c, b, x, Math.min(seconds, elapsed(now)));
	}

	public static Window session(long now) {
		return new Window(creditTotal, blockTotal, xpTotal, elapsed(now));
	}

	/** Seconds since the first thing counted (at least 10, so the first block doesn't read as millions per hour). */
	private static double elapsed(long now) {
		return startedAt == 0 ? 10 : Math.max(10, (now - startedAt) / 1000.0);
	}

	public static boolean started() {
		return startedAt != 0;
	}

	public static void reset() {
		earned.clear();
		extra.clear();
		triggers.clear();
		Arrays.fill(slotSecond, 0);
		startedAt = blockTotal = xpTotal = 0;
		creditTotal = lastCredits = 0;
		lastXp = 0;
		lastPetBar = "";
	}

	// ---------- counting ----------

	private static void addEarned(String source, double amount, int times, long now) {
		if (amount <= 0) return;
		credits[slot(now)] += amount;
		creditTotal += amount;
		Source s = earned.computeIfAbsent(source, k -> new Source());
		s.count += times;
		s.credits += amount;
	}

	private static void addExtra(String source, double amount) {
		if (amount <= 0) return;
		Source s = extra.computeIfAbsent(source, k -> new Source());
		s.count++;
		s.credits += amount;
	}

	private static void addXp(long amount, long now) {
		if (amount <= 0) return;
		xp[slot(now)] += amount;
		xpTotal += amount;
	}

	private static void trigger(String name) {
		triggers.merge(name, 1L, Long::sum);
	}

	public static void onBlock(long now) {
		blocks[slot(now)]++;
		blockTotal++;
	}

	// ---------- the bar ----------

	private static final Pattern CREDITS = Pattern.compile("\\+\\s*([0-9][0-9,.]*[kmb]?)\\s*☀");
	private static final Pattern XP = Pattern.compile("\\+\\s*([0-9][0-9,.]*[kmb]?)\\s*xp\\b");

	/** One "+XP • +☀" bar, normalised. mined = you broke a block (false: AFK station, mob). */
	public static void onBar(String n, long xpGained, boolean mined, long now) {
		addXp(xpGained, now);
		Matcher m = CREDITS.matcher(n);
		double amount = m.find() ? num(m.group(1)) : 0;
		lastXp = xpGained;
		lastCredits = Math.max(0, amount);
		addEarned(mined ? MINING : "AFK / mobs", amount, 1, now);
	}

	/** "Forge Pet forged +8,000☀" on the action bar. Other pets are expected to follow the same shape. */
	private static final Pattern PET_BAR = Pattern.compile("^(?:[^a-z0-9+]+ )?((?!you |your )[a-z]+(?: [a-z]+)? pet) [a-z]");
	/** The same text this soon after is the server re-sending it, not another hit (hits often pay the same amount). */
	private static final long RESEND_MS = 250;
	private static String lastPetBar = "";
	private static long lastPetBarAt;

	/** True = this bar was a pet going off (counted, unless it's only a re-send). */
	public static boolean onPetBar(String n, long now) {
		Matcher m = PET_BAR.matcher(n);
		if (!m.find()) return false;
		boolean resend = n.equals(lastPetBar) && now - lastPetBarAt < RESEND_MS;
		lastPetBar = n;
		lastPetBarAt = now;
		if (resend) return true;
		String pet = title(m.group(1));
		trigger(pet);
		addEarned(pet, sum(n), 1, now);
		Matcher x = XP.matcher(n);
		if (x.find()) addXp(Math.round(num(x.group(1))), now);
		return true;
	}

	// ---------- chat ----------

	private static final Pattern SUN = Pattern.compile("([0-9][0-9,.]*[kmb]?)\\s*☀");
	private static final Pattern PROC = Pattern.compile("^\\[lightskies\\] • ([a-z' ]{3,30})! .*\\+[\\d,.]+[kmb]?☀");
	private static final Pattern PET = Pattern.compile("^\\[lightskies\\] • ((?!you |your )[a-z]+(?: [a-z]+)? pet) (?:dug|found|granted|forged|gave|triggered)\\b");
	private static final Pattern SALE = Pattern.compile("^\\[ls auction\\] • (?:\\S+ has purchased your .+ for|you've made) ([\\d,.]+[kmb]?)☀");
	private static final Pattern CRATE = Pattern.compile("^\\[ls crates\\] • you won (.+) from an? ");
	private static final Pattern CRATE_SUN = Pattern.compile("(?:(\\d+)x )?([\\d,.]+[kmb]?)☀");
	private static final Pattern BOUNTY = Pattern.compile("^\\[ls bounty\\] ▸ (\\S+) has claimed the ([\\d,.]+[kmb]?)☀ bounty of");
	private static final Pattern ARTIFACT = Pattern.compile("^\\[lightskies\\] • you found an? .+ with your ([a-z' ]+ artifact)!");

	/** Every chat line, normalised, before the chat filter. me = your name. */
	public static void onChat(String n, String me, long now) {
		if (n.startsWith("[lightskies] • serendipity granted you")) {
			trigger("Serendipity");
			return;
		}
		if (n.startsWith("•")) { // reward lists of your own advancements and quests
			if (n.startsWith("• +")) addExtra("Milestones", sum(n));
			else if (n.startsWith("• received: +")) addExtra("Quests", sum(n));
			return;
		}
		if (!n.startsWith("[")) return;
		Matcher m;
		if ((m = PROC.matcher(n)).find()) paid(title(m.group(1)), n, now);
		else if (n.startsWith("[bosses] • treasure! ")) paid("Boss treasure", n, now);
		else if (n.startsWith("[ls relics] • found a relic")) paid("Relics", n, now);
		else if (n.startsWith("[ls events] • you earned ")) addEarned("Events", first(n), 1, now);
		else if (n.startsWith("[ls combat] • you have killed ")) paid("Player kills", n, now);
		else if ((m = PET.matcher(n)).find()) trigger(title(m.group(1)));
		else if ((m = ARTIFACT.matcher(n)).find()) trigger(title(m.group(1)));
		else if ((m = SALE.matcher(n)).find()) addExtra("Auction sales", num(m.group(1)));
		else if ((m = CRATE.matcher(n)).find()) {
			double total = 0;
			Matcher c = CRATE_SUN.matcher(m.group(1));
			while (c.find()) total += (c.group(1) == null ? 1 : Integer.parseInt(c.group(1))) * num(c.group(2));
			addExtra("Crates", total);
		} else if ((m = BOUNTY.matcher(n)).find()) {
			if (m.group(1).equalsIgnoreCase(me)) addExtra("Bounties", num(m.group(2)));
		} else if (n.startsWith("[lightskies] • you have claimed your day ") || n.startsWith("[lightskies] • you have auto-claimed your day ")) {
			addExtra("Daily reward", sum(n));
		} else if (n.startsWith("[lightskies] • duplicate pet. you have been given ")) addExtra("Duplicate pets", first(n));
		else if (n.startsWith("[prestige] • you received:")) addExtra("Prestige", first(n));
	}

	private static void paid(String source, String n, long now) {
		trigger(source);
		addEarned(source, sum(n), 1, now);
		Matcher x = XP.matcher(n);
		if (x.find()) addXp(Math.round(num(x.group(1))), now);
	}

	private static double sum(String n) {
		double t = 0;
		Matcher m = CREDITS.matcher(n);
		while (m.find()) t += Math.max(0, num(m.group(1)));
		return t;
	}

	private static double first(String n) {
		Matcher m = SUN.matcher(n);
		return m.find() ? num(m.group(1)) : 0;
	}

	/** Like Text.num but keeps decimals ("16.74"). 0 on failure. */
	static double num(String s) {
		s = s.replace(",", "");
		double mult = switch (s.charAt(s.length() - 1)) {
			case 'k' -> 1e3;
			case 'm' -> 1e6;
			case 'b' -> 1e9;
			default -> 1;
		};
		try {
			return Double.parseDouble(mult == 1 ? s : s.substring(0, s.length() - 1)) * mult;
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	/** 950, 12.3k, 4.56M */
	public static String fmt(double v) {
		if (v < 100 && v != Math.rint(v)) return String.format(Locale.ROOT, "%.2f", v);
		if (v < 10_000) return String.format(Locale.ROOT, "%,d", Math.round(v));
		if (v < 999_950) return String.format(Locale.ROOT, "%.1fk", v / 1e3);
		if (v < 999_995_000) return String.format(Locale.ROOT, "%.2fM", v / 1e6);
		return String.format(Locale.ROOT, "%.2fB", v / 1e9);
	}

	private static String title(String s) {
		StringBuilder b = new StringBuilder();
		for (String w : s.trim().split(" ")) {
			if (b.length() > 0) b.append(' ');
			b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
		}
		return b.toString();
	}
}
