package dev.lscontracts;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Reads the /contracts and /clan pursuits menus while the player has them open.
 * Read-only: never clicks or sends anything.
 */
public final class MenuReader {
	private MenuReader() {}

	private enum Kind { CONTRACTS, PURSUITS }

	private static Screen lastScreen;
	private static int openTicks;
	private static boolean dirty;

	public static void tick(Minecraft mc) {
		Screen screen = Ui.screen(mc);
		if (screen != lastScreen) {
			if (dirty) {
				State.save();
				dirty = false;
			}
			lastScreen = screen;
			openTicks = 0;
		}
		if (!(screen instanceof AbstractContainerScreen<?> cs)) return;
		openTicks++;
		// Server fills the slots right after the menu opens; give it a moment, then re-read a few times a second.
		if (openTicks < 4 || openTicks % 5 != 0) return;

		String title = Text.norm(screen.getTitle().getString());
		Kind kind;
		if (title.contains("pursuit")) kind = Kind.PURSUITS;
		else if (title.contains("contract")) kind = Kind.CONTRACTS;
		else {
			if (title.contains("warp") || title.contains("dimension")) readWarps(cs);
			else if (title.contains("quest")) Christmas.learnFromQuestsMenu(cs.getMenu());
			else if (PetSwap.isPetsMenuTitle(title)) PetSwap.learnFromMenu(cs.getMenu());
			else if (AutoBooster.isBoostersMenuTitle(title)) AutoBooster.learnFromMenu(cs.getMenu());
			else if (Vaults.isVaultTitle(title)) { if (Vaults.read(title, cs)) dirty = true; }
			else ShopTracker.learnFromMenu(cs);
			return;
		}

		List<ItemStack> stacks = new ArrayList<>();
		for (Slot slot : cs.getMenu().slots) {
			if (!(slot.container instanceof Inventory)) stacks.add(slot.getItem());
		}
		apply(kind == Kind.CONTRACTS, stacks);
	}

	/** Parses menu items and replaces the cached list. Also used by the hidden pursuit refresh. */
	public static void apply(boolean contracts, List<ItemStack> stacks) {
		Kind kind = contracts ? Kind.CONTRACTS : Kind.PURSUITS;
		boolean anyItem = false;
		List<Entry> found = new ArrayList<>();
		for (ItemStack stack : stacks) {
			if (stack.isEmpty()) continue;
			anyItem = true;
			Entry e = parse(stack, kind);
			if (e != null) found.add(e);
		}
		if (!anyItem) return; // menu not filled yet

		List<Entry> target = kind == Kind.CONTRACTS ? State.saved.contracts : State.saved.pursuits;
		for (Entry e : found) e.pursuit = kind == Kind.PURSUITS;
		State.rebase(found);
		if (!same(target, found)) {
			target.clear();
			target.addAll(found);
			dirty = true;
		} else {
			State.rebase(target); // fresh server numbers: drop local estimate
		}
		if (kind == Kind.CONTRACTS) State.saved.contractsSyncedAt = System.currentTimeMillis();
		else State.saved.pursuitsSyncedAt = System.currentTimeMillis();
	}

	/**
	 * Remembers warp entries from the /warp menu so the warp key can list them. Read-only.
	 * A warp we already know stays in the list when the menu doesn't offer it (the dimension you're in can be
	 * shown differently), and so do the warps that unlock before one you have (see State.fillWarps).
	 */
	private static void readWarps(AbstractContainerScreen<?> cs) {
		List<String[]> found = new ArrayList<>();
		List<String> lockedCmds = new ArrayList<>();
		for (Slot slot : cs.getMenu().slots) {
			if (slot.container instanceof Inventory) continue;
			ItemStack st = slot.getItem();
			if (st.isEmpty()) continue;
			String id = st.getItem().toString();
			if (id.contains("glass_pane") || id.contains("barrier") || id.contains("arrow")) continue;
			String name = st.getHoverName().getString().replaceAll("§.", "").trim();
			String n = Text.norm(name);
			if (n.isEmpty() || n.contains("close") || n.contains("back") || n.contains("next") || n.contains("previous")) continue;
			if (isAccessItem(n)) continue;
			// Prefer a "/warp x" hint in the lore; else the item name.
			String cmd = null;
			for (String l : lore(st)) {
				java.util.regex.Matcher m = java.util.regex.Pattern.compile("/warp ([a-z0-9_\\-]+)").matcher(Text.norm(l));
				if (m.find()) { cmd = m.group(1); break; }
			}
			if (cmd == null) cmd = n.replaceAll("[^a-z0-9_\\- ]", "").trim().replace(' ', '_');
			if (cmd.isEmpty()) continue;
			// Skip warps you haven't unlocked.
			boolean locked = false;
			for (String l : lore(st)) if (Text.norm(l).contains("not unlocked")) locked = true;
			if (locked) lockedCmds.add(cmd);
			else found.add(new String[] {name, cmd});
		}
		if (found.isEmpty()) return;
		List<String[]> old = State.saved.warps;
		for (int i = 0; i < old.size(); i++) {
			String[] w = old.get(i);
			if (lockedCmds.contains(w[1]) || isAccessItem(Text.norm(w[0])) || found.stream().anyMatch(f -> f[1].equals(w[1]))) continue;
			found.add(Math.min(i, found.size()), w);
		}
		State.fillWarps(found);
		boolean same = old.size() == found.size();
		for (int i = 0; same && i < old.size(); i++) same = old.get(i)[1].equals(found.get(i)[1]) && old.get(i)[0].equals(found.get(i)[0]);
		if (!same) {
			State.saved.warps = found;
			dirty = true;
			LsContracts.LOG.info("[lscontracts] warps: {}, locked: {}", found.stream().map(f -> f[1]).toList(), lockedCmds);
		}
	}

	/** "Deepmines Access" in the NPC's "Deepmines Warp" shop: something you buy, not a warp. */
	private static boolean isAccessItem(String n) {
		return n.endsWith(" access");
	}

	public static void saveIfDirty() {
		if (dirty) {
			State.save();
			dirty = false;
		}
	}

	private static boolean same(List<Entry> a, List<Entry> b) {
		if (a.size() != b.size()) return false;
		for (int i = 0; i < a.size(); i++) {
			Entry x = a.get(i), y = b.get(i);
			if (x.progress != y.progress || x.goal != y.goal || !x.task.equals(y.task) || !x.name.equals(y.name)) return false;
		}
		return true;
	}

	static List<String> lore(ItemStack stack) {
		ItemLore lore = stack.get(DataComponents.LORE);
		List<String> out = new ArrayList<>();
		if (lore == null) return out;
		for (Component c : lore.lines()) out.add(c.getString());
		return out;
	}

	private static Entry parse(ItemStack stack, Kind kind) {
		List<String> lines = lore(stack);
		Entry e = new Entry();
		e.name = stack.getHoverName().getString().replaceAll("§.", "").trim();
		boolean hasProgress = false;
		StringBuilder rewards = new StringBuilder();
		boolean inRewards = false, inObjective = false;
		for (String raw : lines) {
			String clean = raw.replaceAll("§.", "").trim();
			String n = Text.norm(clean);
			if (n.startsWith("progress:")) {
				long[] f = Text.fraction(n);
				if (f != null) {
					e.progress = f[0];
					e.goal = f[1];
					hasProgress = true;
				}
				inRewards = inObjective = false;
			} else if (n.startsWith("task:")) {
				e.task = clean.substring(clean.indexOf(':') + 1).trim();
				inRewards = inObjective = false;
			} else if (n.startsWith("objective:")) {
				String rest = clean.substring(clean.indexOf(':') + 1).trim();
				if (!rest.isEmpty()) e.task = rest;
				inObjective = rest.isEmpty();
				inRewards = false;
			} else if (n.startsWith("rewards:") || n.startsWith("points:")) {
				String rest = n.substring(n.indexOf(':') + 1).trim();
				rewards.append(rest).append(' ');
				inRewards = rest.isEmpty();
				inObjective = false;
			} else if (inObjective && !n.isEmpty()) {
				e.task = clean.replaceFirst("^[•·\\-*\\s]+", "");
				inObjective = false;
			} else if (inRewards && !n.isEmpty()) {
				rewards.append(n.replaceFirst("^[•·\\-*\\s]+", "")).append(' ');
			} else if (n.isEmpty()) {
				inRewards = inObjective = false;
			}
		}
		if (!hasProgress || e.task.isEmpty()) return null;
		e.rewards = rewards.toString().trim();
		TaskType byName = TaskType.guess(Text.norm(e.name));
		e.type = kind == Kind.CONTRACTS && byName != TaskType.OTHER ? byName : TaskType.guess(Text.norm(e.task));
		return e;
	}
}
