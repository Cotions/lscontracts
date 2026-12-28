package dev.lscontracts;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Compression-aware material math (Base -> Compressed -> Super -> Mega -> Ultra -> Omega, 64x per tier)
 * and live session mined-materials tracker.
 */
public final class Materials {
	private Materials() {}

	public static final long[] TIER_MULT = {
			1L,
			64L,
			64L * 64L,
			64L * 64L * 64L,
			64L * 64L * 64L * 64L,
			64L * 64L * 64L * 64L * 64L
	};
	private static final String[] PREFIXES = {
			"",
			"compressed ",
			"super compressed ",
			"mega compressed ",
			"ultra compressed ",
			"omega compressed "
	};
	private static final String[] SHORT_TIER = {"", "Comp", "Super", "Mega", "Ultra", "Omega"};
	private static final String[] TINY_TIER = {"", "C", "S", "M", "U", "O"};

	public record Parsed(String baseKey, String displayBase, int tier) {
		public long mult() {
			return TIER_MULT[tier];
		}
	}

	/** Parses "Mega Compressed Peppermint" -> (baseKey="peppermint", displayBase="Peppermint", tier=3). */
	public static Parsed parse(String rawName) {
		if (rawName == null) return new Parsed("", "", 0);
		String clean = rawName.replaceAll("§.", "").trim();
		String n = Text.norm(clean);
		for (int t = PREFIXES.length - 1; t >= 1; t--) {
			if (n.startsWith(PREFIXES[t])) {
				String baseKey = n.substring(PREFIXES[t].length()).trim();
				String disp = clean.length() > PREFIXES[t].length() ? clean.substring(PREFIXES[t].length()).trim() : baseKey;
				return new Parsed(baseKey, disp, t);
			}
		}
		return new Parsed(n, clean, 0);
	}

	/** Formats base units into the highest 1-2 compressed tiers, e.g. "2 Mega 14 Super" or "48 Super". */
	public static String formatUnits(long baseUnits) {
		if (baseUnits <= 0) return "0";
		for (int t = TIER_MULT.length - 1; t >= 1; t--) {
			if (baseUnits >= TIER_MULT[t]) {
				long major = baseUnits / TIER_MULT[t];
				long rem = (baseUnits % TIER_MULT[t]) / TIER_MULT[t - 1];
				if (rem > 0 && major < 100) {
					return major + " " + SHORT_TIER[t] + " " + rem + (t - 1 > 0 ? " " + SHORT_TIER[t - 1] : "");
				}
				return major + " " + SHORT_TIER[t];
			}
		}
		return Text.fmt(baseUnits);
	}

	/** Formats a rate in base units/hour into the nicest compressed tier, e.g. "1.8 Mega/h". */
	public static String formatRate(double perHour) {
		if (perHour < 1) return "0/h";
		for (int t = TIER_MULT.length - 1; t >= 1; t--) {
			if (perHour >= TIER_MULT[t]) {
				double v = perHour / TIER_MULT[t];
				return String.format(Locale.ROOT, v >= 100 ? "%.0f %s/h" : "%.1f %s/h", v, SHORT_TIER[t]);
			}
		}
		return Text.fmt(Math.round(perHour)) + "/h";
	}

	/** Compact single-tier format for the HUD card: "+5.4M", "+48S", "+35C". */
	public static String formatCompact(long baseUnits) {
		if (baseUnits <= 0) return "0";
		for (int t = TIER_MULT.length - 1; t >= 1; t--) {
			if (baseUnits >= TIER_MULT[t]) {
				double v = (double) baseUnits / TIER_MULT[t];
				return String.format(Locale.ROOT, v >= 10 ? "%.0f%s" : "%.1f%s", v, TINY_TIER[t]);
			}
		}
		return Text.fmt(baseUnits);
	}

	/** Compact rate for the HUD card: "10.2U/h", "8.6M/h". */
	public static String formatRateCompact(double perHour) {
		if (perHour < 1) return "0/h";
		for (int t = TIER_MULT.length - 1; t >= 1; t--) {
			if (perHour >= TIER_MULT[t]) {
				double v = perHour / TIER_MULT[t];
				return String.format(Locale.ROOT, v >= 10 ? "%.0f%s/h" : "%.1f%s/h", v, TINY_TIER[t]);
			}
		}
		return Text.fmt(Math.round(perHour)) + "/h";
	}

	/** Formats progress toward a target amount at {@code targetTier}, e.g. "2.7 / 4" or "4 / 4". */
	public static String formatProgress(long haveBase, int needCount, int targetTier) {
		long unit = TIER_MULT[Math.max(0, Math.min(targetTier, TIER_MULT.length - 1))];
		long needBase = unit * needCount;
		if (haveBase >= needBase) return needCount + " / " + needCount;
		double haveAtTier = (double) haveBase / unit;
		if (targetTier == 0 || haveAtTier == Math.floor(haveAtTier)) {
			return (long) haveAtTier + " / " + needCount;
		}
		return String.format(Locale.ROOT, "%.1f / %d", haveAtTier, needCount);
	}

	// ---------- inventory & vault counting ----------

	/** Base units of every material currently in the player's inventory (main, hotbar, armor, offhand). */
	public static Map<String, Long> inventoryBaseUnits(Minecraft mc) {
		Map<String, Long> out = new HashMap<>();
		if (mc.player == null) return out;
		Inventory inv = mc.player.getInventory();
		int size = inv.getContainerSize();
		for (int i = 0; i < size; i++) {
			ItemStack st = inv.getItem(i);
			if (st.isEmpty()) continue;
			Parsed p = parse(st.getHoverName().getString());
			if (p.baseKey.isEmpty()) continue;
			out.merge(p.baseKey, (long) st.getCount() * p.mult(), Long::sum);
		}
		return out;
	}

	/** Base units of every material across all cached personal vaults. */
	public static Map<String, Long> vaultBaseUnits() {
		Map<String, Long> out = new HashMap<>();
		for (List<State.VaultItem> items : State.saved.vaults.values()) {
			for (State.VaultItem it : items) {
				if (it == null || it.name == null || it.count <= 0) continue;
				Parsed p = parse(it.name);
				if (p.baseKey.isEmpty()) continue;
				out.merge(p.baseKey, (long) it.count * p.mult(), Long::sum);
			}
		}
		return out;
	}

	/** Exact item count (by normalised full name, not compressed) in the player's inventory only. */
	public static int exactCountInv(Minecraft mc, String normFullName) {
		int total = 0;
		if (mc.player != null) {
			Inventory inv = mc.player.getInventory();
			int size = inv.getContainerSize();
			for (int i = 0; i < size; i++) {
				ItemStack st = inv.getItem(i);
				if (st.isEmpty()) continue;
				if (Text.norm(st.getHoverName().getString()).equals(normFullName)) total += st.getCount();
			}
		}
		return total;
	}

	/** Exact item count (by normalised full name, not compressed) across all cached personal vaults. */
	public static int exactCountVault(String normFullName) {
		int total = 0;
		for (List<State.VaultItem> items : State.saved.vaults.values()) {
			for (State.VaultItem it : items) {
				if (it != null && it.name != null && Text.norm(it.name).equals(normFullName)) total += it.count;
			}
		}
		return total;
	}

	/** Exact item count (by normalised full name, not compressed) across inventory + vaults. */
	public static int exactCount(Minecraft mc, String normFullName) {
		return exactCountInv(mc, normFullName) + exactCountVault(normFullName);
	}

	// ---------- session mined tracker ----------

	private static final long RATE_WINDOW_MS = 10 * 60_000L;
	/** Ignore inventory deltas for this long after any GUI screen closes (prevents /pv & /shop withdrawals counting). */
	private static final long SCREEN_GRACE_MS = 2_000L;

	private record Sample(long at, long delta) {}

	private static int tick;
	private static boolean seeded;
	private static long lastScreenAt;
	private static final Set<String> compressedSeen = new HashSet<>();
	private static final Map<String, String> displayNames = new HashMap<>();
	private static Map<String, Long> prevInv = null;
	private static final Map<String, Long> sessionMined = new HashMap<>();
	private static final Map<String, Long> lastMinedAt = new HashMap<>();
	private static final Map<String, Deque<Sample>> rateSamples = new HashMap<>();

	public record Row(String baseKey, String name, long sessionUnits, double perHour, long invUnits) {}

	public static void onJoin() {
		prevInv = null;
		seeded = false;
		lastScreenAt = System.currentTimeMillis();
	}

	public static void reset() {
		sessionMined.clear();
		lastMinedAt.clear();
		rateSamples.clear();
	}

	/** Seeds known mineable compressed material names from cached vaults and shop recipes. */
	private static void seedKnownMaterials() {
		seeded = true;
		for (List<State.VaultItem> items : State.saved.vaults.values()) {
			for (State.VaultItem it : items) {
				if (it == null || it.name == null) continue;
				Parsed p = parse(it.name);
				if (p.tier >= 1 && !p.baseKey.isEmpty()) {
					compressedSeen.add(p.baseKey);
					displayNames.putIfAbsent(p.baseKey, p.displayBase);
				}
			}
		}
		for (ShopTracker.Recipe r : State.saved.shopRecipes.values()) {
			if (r == null || r.items == null) continue;
			for (ShopTracker.Cost c : r.items) {
				if (c == null || c.name == null) continue;
				Parsed p = parse(c.name);
				if (p.tier >= 1 && !p.baseKey.isEmpty()) {
					compressedSeen.add(p.baseKey);
					displayNames.putIfAbsent(p.baseKey, p.displayBase);
				}
			}
		}
	}

	public static void tick(Minecraft mc) {
		if (mc.player == null) {
			prevInv = null;
			return;
		}
		if (!seeded) seedKnownMaterials();
		long now = System.currentTimeMillis();
		boolean screenOpen = Ui.screen(mc) != null;
		if (screenOpen) {
			lastScreenAt = now;
		}
		// While a screen is open or just closed, re-baseline every tick so /pv or /shop moves never leak into deltas.
		boolean inGrace = screenOpen || (now - lastScreenAt < SCREEN_GRACE_MS);
		if (!inGrace && tick++ % 5 != 0) return;

		Map<String, Long> cur = new HashMap<>();
		Inventory inv = mc.player.getInventory();
		int size = inv.getContainerSize();
		for (int i = 0; i < size; i++) {
			ItemStack st = inv.getItem(i);
			if (st.isEmpty()) continue;
			Parsed p = parse(st.getHoverName().getString());
			if (p.baseKey.isEmpty()) continue;
			if (p.tier >= 1) {
				compressedSeen.add(p.baseKey);
				displayNames.putIfAbsent(p.baseKey, p.displayBase);
			}
			cur.merge(p.baseKey, (long) st.getCount() * p.mult(), Long::sum);
		}

		// Count gains only when no screen was open recently AND you're actively mining or at an AFK mining station.
		if (prevInv != null && !inGrace && Trackers.recentlyEarnedMiningXp(5_000L)) {
			for (var e : cur.entrySet()) {
				String k = e.getKey();
				if (!compressedSeen.contains(k)) continue;
				long prev = prevInv.getOrDefault(k, 0L);
				long delta = e.getValue() - prev;
				if (delta > 0) {
					sessionMined.merge(k, delta, Long::sum);
					lastMinedAt.put(k, now);
					Deque<Sample> q = rateSamples.computeIfAbsent(k, x -> new ArrayDeque<>());
					q.addLast(new Sample(now, delta));
					while (!q.isEmpty() && now - q.peekFirst().at > RATE_WINDOW_MS) q.removeFirst();
				}
			}
		}
		prevInv = cur;
	}

	/** Top recently mined compressed materials this session (up to {@code limit}). */
	public static List<Row> top(int limit) {
		if (sessionMined.isEmpty()) return List.of();
		long now = System.currentTimeMillis();
		List<String> keys = new ArrayList<>(sessionMined.keySet());
		keys.sort(Comparator.comparingLong((String k) -> lastMinedAt.getOrDefault(k, 0L)).reversed());
		List<Row> out = new ArrayList<>();
		for (int i = 0; i < Math.min(limit, keys.size()); i++) {
			String k = keys.get(i);
			long total = sessionMined.getOrDefault(k, 0L);
			double rate = ratePerHour(k, now);
			long inv = prevInv != null ? prevInv.getOrDefault(k, 0L) : 0L;
			out.add(new Row(k, displayNames.getOrDefault(k, k), total, rate, inv));
		}
		return out;
	}

	private static double ratePerHour(String key, long now) {
		Deque<Sample> q = rateSamples.get(key);
		if (q == null || q.isEmpty()) return 0;
		while (!q.isEmpty() && now - q.peekFirst().at > RATE_WINDOW_MS) q.removeFirst();
		if (q.isEmpty()) return 0;
		long sum = 0;
		for (Sample s : q) sum += s.delta;
		long spanMs = Math.max(30_000L, now - q.peekFirst().at);
		return sum * 3_600_000.0 / spanMs;
	}
}
