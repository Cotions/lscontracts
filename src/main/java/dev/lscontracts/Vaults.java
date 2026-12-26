package dev.lscontracts;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Remembers what's in your own player vaults when you open them (/pv N). Read-only. */
public final class Vaults {
	private Vaults() {}

	private static final Pattern TITLE_NUM = Pattern.compile("(?:\\bpv\\b|vault|page)\\s*[#:|\\-]?\\s*(\\d{1,3})");
	private static final Pattern CMD = Pattern.compile("^(?:pv|playervault|playervaults|vault)\\s+(\\d{1,3})\\b");
	private static int lastCommandVault = -1;
	private static long lastCommandAt;
	/** "/pv 1 someone" opens another player's vault: never save that one. */
	private static boolean lastCommandOther;

	/** Remember "/pv N" you typed, in case the menu title has no number. */
	public static void onCommand(String command) {
		if (!LsContracts.onLightSkies()) return;
		String c = command.trim().toLowerCase(Locale.ROOT);
		Matcher m = CMD.matcher(c);
		if (m.find()) {
			lastCommandOther = c.split("\\s+").length > 2;
			lastCommandVault = Integer.parseInt(m.group(1));
			lastCommandAt = System.currentTimeMillis();
		}
	}

	public static boolean isVaultTitle(String n) {
		return n.contains("vault") || n.startsWith("pv ") || n.equals("pv") || n.startsWith("pv#");
	}

	/** Number of the vault with this (normalised) menu title, or -1. */
	static int number(String title) {
		Matcher m = TITLE_NUM.matcher(title);
		if (m.find()) return Integer.parseInt(m.group(1));
		return lastCommandVault > 0 && System.currentTimeMillis() - lastCommandAt < 60_000 ? lastCommandVault : -1;
	}

	/** How many vaults you have. Until "Find my PVs" was used: up to the highest one you've opened. */
	static int count() {
		Integer n = State.saved.pvCount.get(Relics.me());
		if (n != null) return n;
		int max = 1;
		for (int v : State.saved.vaults.keySet()) max = Math.max(max, v);
		return max;
	}

	static boolean countKnown() {
		return State.saved.pvCount.containsKey(Relics.me());
	}

	/** The server said you don't have this one (your rank ended?). */
	static void missing(int num) {
		if (!countKnown() || num > count()) return;
		State.saved.pvCount.put(Relics.me(), num - 1);
		State.save();
	}

	/** Called every few ticks while a vault menu is open. Returns true if something changed. */
	public static boolean read(String title, AbstractContainerScreen<?> cs) {
		if (lastCommandOther && System.currentTimeMillis() - lastCommandAt < 120_000) return false;
		int num = number(title);
		if (num <= 0) return false;
		Integer count = State.saved.pvCount.get(Relics.me());
		boolean more = count != null && num > count; // better rank than when you used "Find my PVs"
		if (more) State.saved.pvCount.put(Relics.me(), num);

		List<State.VaultItem> items = new ArrayList<>();
		for (Slot slot : cs.getMenu().slots) {
			if (slot.container instanceof Inventory) continue;
			ItemStack st = slot.getItem();
			if (st.isEmpty()) continue;
			State.VaultItem v = new State.VaultItem();
			v.id = BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
			v.name = st.getHoverName().getString().replaceAll("§.", "").trim();
			v.count = st.getCount();
			v.max = st.getMaxStackSize();
			v.key = v.id + "|" + Integer.toHexString(st.getComponentsPatch().toString().hashCode());
			items.add(v);
		}
		List<State.VaultItem> old = State.saved.vaults.get(num);
		State.saved.vaultsSeenAt.put(num, System.currentTimeMillis());
		if (old != null && same(old, items)) return more;
		State.saved.vaults.put(num, items);
		return true;
	}

	private static boolean same(List<State.VaultItem> a, List<State.VaultItem> b) {
		if (a.size() != b.size()) return false;
		for (int i = 0; i < a.size(); i++) {
			if (!a.get(i).key.equals(b.get(i).key) || a.get(i).count != b.get(i).count) return false;
		}
		return true;
	}

	/** One search result: an item in one vault (stacks added up). */
	public record Hit(int vault, State.VaultItem item, int total, int stacks) {}

	public static List<Hit> search(String query) {
		String q = Text.norm(query);
		List<Hit> out = new ArrayList<>();
		if (q.isEmpty()) return out;
		for (var e : State.saved.vaults.entrySet()) {
			Map<String, Hit> byKey = new LinkedHashMap<>();
			for (State.VaultItem v : e.getValue()) {
				if (!Text.norm(v.name).contains(q) && !v.id.contains(q.replace(' ', '_'))) continue;
				Hit h = byKey.get(v.key);
				byKey.put(v.key, h == null ? new Hit(e.getKey(), v, v.count, 1) : new Hit(e.getKey(), v, h.total + v.count, h.stacks + 1));
			}
			out.addAll(byKey.values());
		}
		return out;
	}

	/** Same item with 2+ part-full stacks across your vaults: could be merged to free slots. */
	public record Merge(State.VaultItem item, Map<Integer, Integer> perVault, int partial, int freed) {}

	public static List<Merge> merges() {
		Map<String, List<int[]>> partials = new LinkedHashMap<>(); // key -> {vault, count}
		Map<String, State.VaultItem> sample = new LinkedHashMap<>();
		for (var e : State.saved.vaults.entrySet()) {
			for (State.VaultItem v : e.getValue()) {
				if (v.max <= 1 || v.count >= v.max) continue;
				partials.computeIfAbsent(v.key, k -> new ArrayList<>()).add(new int[] {e.getKey(), v.count});
				sample.putIfAbsent(v.key, v);
			}
		}
		List<Merge> out = new ArrayList<>();
		for (var e : partials.entrySet()) {
			List<int[]> l = e.getValue();
			if (l.size() < 2) continue;
			State.VaultItem v = sample.get(e.getKey());
			int sum = 0;
			Map<Integer, Integer> per = new java.util.TreeMap<>();
			for (int[] p : l) {
				sum += p[1];
				per.merge(p[0], p[1], Integer::sum);
			}
			int freed = l.size() - (sum + v.max - 1) / v.max;
			if (freed > 0) out.add(new Merge(v, per, l.size(), freed));
		}
		out.sort((a, b) -> b.freed - a.freed);
		return out;
	}
}
