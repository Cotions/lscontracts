package dev.lscontracts;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Boss spawn / kill timers from the server's [Bosses] chat lines. */
public final class Bosses {
	private Bosses() {}

	public static final class Boss {
		public final String name;
		public String area;
		/** Seconds from kill to next spawn (learned from what we see, default from past logs). */
		public int respawnSec;
		public boolean alive;
		/** When it spawned (if alive) or was killed (if dead); 0 = not seen yet this session. */
		public long since;
		/** Bosses that take turns (Heaven archangels): the other one's key, else null. */
		public String partner;
		/** For a pair: this one spawns next. */
		public boolean nextUp;
		/** Pair timer read from the world, but we can't tell which of the two it is. */
		public boolean whichUnknown;
		/** Its spawn is only announced to players in its area, so once the timer ends we assume it's up. */
		public boolean silentSpawn;

		Boss(String name, String area, int respawnSec) {
			this.name = name;
			this.area = area;
			this.respawnSec = respawnSec;
		}
	}

	/** Known bosses, in display order. Respawn times measured from your logs (median kill-to-spawn). */
	public static final Map<String, Boss> BOSSES = new LinkedHashMap<>();
	/** Health (0..1) from the boss bar at the top of the screen, while you're near a boss. */
	public static final Map<Boss, Float> HP = new java.util.HashMap<>();

	/** Built-in respawn times, by key. */
	private static final Map<String, Integer> DEFAULTS = new java.util.HashMap<>();

	static {
		add("Witch Queen", "Overworld", 120);
		add("Black Widow", "Deepmines", 180);
		add("Sunken Admiral", "Beach", 300);
		add("Archangel Michael", "Heaven", 300);
		add("Archangel Lucifer", "Heaven", 300);
		add("Fire Dragon", "Volcano", 600);
		add("Glacial Golem", "Frozen", 600);
		add("Krampus", "Christmas", 600);
		BOSSES.get(key("Glacial Golem")).silentSpawn = true;
		pair("Archangel Michael", "Archangel Lucifer");
	}

	/** Bosses learned in earlier sessions (not built in), so their row and area exist before they spawn again. */
	public static void loadExtra() {
		for (var e : State.saved.extraBosses.entrySet()) {
			if (e.getKey() == null || e.getValue() == null || BOSSES.containsKey(key(e.getKey()))) continue;
			Boss b = new Boss(e.getKey(), e.getValue(), 300);
			Integer learned = State.saved.bossRespawnSec.get(key(e.getKey()));
			if (learned != null) b.respawnSec = learned;
			BOSSES.put(key(e.getKey()), b);
		}
	}

	/** Area of a learned boss that isn't in one of the built-in areas, or null. */
	public static String newArea() {
		for (Boss b : BOSSES.values()) {
			if (DEFAULTS.containsKey(key(b.name))) continue;
			String a = b.area.toLowerCase(Locale.ROOT);
			if (!List.of("overworld", "deepmines", "beach", "heaven", "volcano", "frozen").contains(a)) return b.area;
		}
		return null;
	}

	private static void pair(String a, String b) {
		BOSSES.get(key(a)).partner = key(b);
		BOSSES.get(key(b)).partner = key(a);
	}

	/** For a pair only one row is shown: the alive one, else the one up next, else the first. */
	public static boolean showRow(Boss b) {
		if (b.partner == null) return true;
		Boss p = BOSSES.get(b.partner);
		if (b.alive) return true;
		if (p.alive) return false;
		if (b.nextUp) return true;
		if (p.nextUp) return false;
		return BOSSES.values().stream().filter(x -> x == b || x == p).findFirst().get() == b;
	}

	private static void add(String name, String area, int sec) {
		BOSSES.put(key(name), new Boss(name, area, sec));
		DEFAULTS.put(key(name), sec);
	}

	private static String key(String name) {
		return name.toLowerCase(Locale.ROOT).trim();
	}

	// Normalised text (small caps to ASCII, lower case).
	private static final Pattern SPAWN = Pattern.compile("^\\[bosses\\] • (.+?) has spawned in the (.+?)!");
	private static final Pattern SLAIN = Pattern.compile("^(.+?) has been slain!");
	/** "[RARE FIND] • name has found a Spectral Gem from Witch Queen! (...)": loot means that boss just died. */
	private static final Pattern BOSS_LOOT = Pattern.compile("^\\[rare find\\] • \\S+ has found .+? from (.+?)! \\(");
	/** Several people get loot from one kill: only the first line counts as the kill. */
	private static final long SAME_KILL_MS = 90_000;

	/** Returns true if the message was a boss line. original = un-normalised text, for display names. */
	public static boolean onChat(String n, String original) {
		n = n.replace("micheal", "michael");
		Matcher m = SPAWN.matcher(n);
		if (m.find()) {
			Boss b = get(m.group(1), original, m.group(2));
			if (!b.alive && b.since > 0) learn(b, (System.currentTimeMillis() - b.since) / 1000);
			b.alive = true;
			b.nextUp = false;
			b.whichUnknown = false;
			b.since = System.currentTimeMillis();
			if (b.partner != null) {
				Boss p = BOSSES.get(b.partner);
				p.nextUp = false;
				p.whichUnknown = false;
			}
			WorldTimers.onSpawnMessage(b.area);
			return true;
		}
		m = SLAIN.matcher(n);
		if (m.find()) {
			Boss b = BOSSES.get(key(m.group(1)));
			if (b == null) return false; // only bosses we've seen spawn (avoids other "slain" lines)
			killed(b, System.currentTimeMillis());
			return true;
		}
		m = BOSS_LOOT.matcher(n);
		if (m.find()) {
			// Someone got loot from a boss: it was just killed (other bosses' "slain" lines only reach people nearby).
			Boss b = BOSSES.get(key(m.group(1)));
			long now = System.currentTimeMillis();
			if (b != null && (b.alive || now - b.since > SAME_KILL_MS)) killed(b, now);
			return false; // still a normal rare find line for everything else
		}
		if (n.startsWith("[bosses] • rewards:")) {
			// Loot from a boss means you took part: counts toward "Kill N bosses" (estimate).
			State.add(TaskType.BOSSES, 1);
			return true;
		}
		return false;
	}

	private static void killed(Boss b, long now) {
		b.alive = false;
		b.whichUnknown = false;
		b.since = now;
		if (b.partner != null) {
			// They take turns: the other one spawns next, timed from this kill.
			Boss p = BOSSES.get(b.partner);
			p.alive = false;
			p.nextUp = true;
			p.whichUnknown = false;
			p.since = now;
			b.nextUp = false;
		}
	}

	/** True if this rare find line's loot came from a known boss ("... from Witch Queen!"). */
	public static boolean isBossLoot(String n) {
		Matcher m = BOSS_LOOT.matcher(n.replace("micheal", "michael"));
		return m.find() && BOSSES.containsKey(key(m.group(1)));
	}

	private static Boss get(String normName, String original, String normArea) {
		Boss b = BOSSES.get(key(normName));
		if (b == null) {
			String pretty = prettyFrom(original, normName);
			b = new Boss(pretty, cap(normArea), 300);
			BOSSES.put(key(normName), b);
			State.saved.extraBosses.put(pretty, b.area); // remember it next time the game starts
		}
		// Built-in bosses keep their known timer; saved learned times only fill in for new bosses.
		Integer learned = State.saved.bossRespawnSec.get(key(normName));
		if (learned != null && !DEFAULTS.containsKey(key(normName))) b.respawnSec = learned;
		return b;
	}

	/** Smooths the learned respawn time; ignores odd gaps (restarts, missed spawns, being away). */
	private static void learn(Boss b, long sec) {
		String k = key(b.name);
		boolean builtin = DEFAULTS.containsKey(k);
		// For a newly discovered future boss, accept its first observed kill-to-spawn gap (1m..60m)
		// instead of rejecting it for being outside ±15% of the guessed 5m default.
		if (!builtin && !State.saved.bossRespawnSec.containsKey(k)) {
			if (sec < 60 || sec > 3600) return;
			b.respawnSec = Math.max(60, (int) Math.round(sec / 30.0) * 30);
			State.saved.bossRespawnSec.put(k, b.respawnSec);
			State.save();
			return;
		}
		Integer def = DEFAULTS.get(k);
		int ref = def != null ? def : b.respawnSec;
		if (sec < ref * 0.85 || sec > ref * 1.15) return;
		b.respawnSec = (int) Math.round(b.respawnSec * 0.7 + sec * 0.3);
		State.saved.bossRespawnSec.put(k, b.respawnSec);
		State.save();
	}

	/** Current respawn time (seconds) for bosses in this area. */
	public static int areaRespawnSec(String area) {
		for (Boss b : BOSSES.values()) if (b.area.equalsIgnoreCase(area)) return b.respawnSec;
		return 300;
	}

	/** Manually sets the respawn time (seconds) for all bosses in this area. */
	public static void setAreaRespawnSec(String area, int sec) {
		for (Boss b : BOSSES.values()) {
			if (!b.area.equalsIgnoreCase(area)) continue;
			b.respawnSec = sec;
			State.saved.bossRespawnSec.put(key(b.name), sec);
		}
		State.save();
	}

	private static String prettyFrom(String original, String normName) {
		String o = original.replaceAll("§.", "");
		int i = o.toLowerCase(Locale.ROOT).indexOf(normName);
		return i >= 0 ? o.substring(i, i + normName.length()) : cap(normName);
	}

	private static String cap(String s) {
		StringBuilder b = new StringBuilder();
		for (String w : s.split(" ")) {
			if (w.isEmpty()) continue;
			if (b.length() > 0) b.append(' ');
			b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
		}
		return b.toString();
	}

	/** Known boss whose name appears in normalised text (also "michael"/"micheal"/"lucifer" alone). */
	public static Boss find(String n) {
		String t = n.replace("micheal", "michael");
		for (Boss b : BOSSES.values()) if (t.contains(key(b.name))) return b;
		for (Boss b : BOSSES.values()) {
			String k = key(b.name);
			String last = k.substring(k.lastIndexOf(' ') + 1);
			if (k.startsWith("archangel ") && t.contains(last)) return b;
		}
		return null;
	}

	/** Timer at a spot we know belongs to this area (the floating text has no boss name). */
	public static void fromAreaTimer(String area, long leftSec, long now) {
		Boss pick = null, first = null;
		for (Boss b : BOSSES.values()) {
			if (!b.area.equalsIgnoreCase(area)) continue;
			if (first == null) first = b;
			if (b.nextUp) pick = b;
		}
		if (first == null) return;
		boolean guessed = pick == null && first.partner != null;
		if (pick == null) pick = first;
		fromWorldTimer(pick, leftSec, now);
		pick.whichUnknown = guessed;
	}

	/** Exact countdown read from the floating timer at the spawn. */
	public static void fromWorldTimer(Boss b, long leftSec, long now) {
		if (!DEFAULTS.containsKey(key(b.name)) && leftSec > b.respawnSec && leftSec <= 3600) {
			b.respawnSec = (int) ((leftSec + 59) / 60) * 60;
			State.saved.bossRespawnSec.put(key(b.name), b.respawnSec);
			State.save();
		}
		b.alive = false;
		b.since = now - (b.respawnSec - leftSec) * 1000;
		if (b.partner != null) {
			b.nextUp = true;
			BOSSES.get(b.partner).nextUp = false;
			BOSSES.get(b.partner).alive = false;
		}
	}

	public static boolean areaShown(String area) {
		for (String h : State.saved.hiddenBossAreas) if (h.equalsIgnoreCase(area)) return false;
		return true;
	}

	public static void toggleArea(String area) {
		if (areaShown(area)) State.saved.hiddenBossAreas.add(area);
		else State.saved.hiddenBossAreas.removeIf(h -> h.equalsIgnoreCase(area));
		State.save();
	}

	/** "Spawning soon" flash for this area's boss. */
	public static boolean alertOn(String area) {
		for (String h : State.saved.mutedBossAreas) if (h.equalsIgnoreCase(area)) return false;
		return true;
	}

	public static void toggleAlert(String area) {
		if (alertOn(area)) State.saved.mutedBossAreas.add(area);
		else State.saved.mutedBossAreas.removeIf(h -> h.equalsIgnoreCase(area));
		State.save();
	}

	public static String mmss(long sec) {
		if (sec < 0) sec = 0;
		return String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60);
	}
}
