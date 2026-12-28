package dev.lscontracts;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Manual, fast pet swapper triggered from PetSwapScreen (keybind -> click or 1-9).
 * Never swaps on its own. Opens /pets hidden, flips pages if needed, clicks the chosen pet,
 * and closes the menu as soon as the server confirms.
 */
public final class PetSwap {
	private PetSwap() {}

	private static final Pattern TIER = Pattern.compile("\\s*\\[tier\\s*\\d+\\]|\\s*\\(level\\s*\\d+\\)|\\s*lvl\\.?\\s*\\d+");
	private static final Pattern EQUIPPED = Pattern.compile("you equipped (.+?)!\\s*$");
	private static final Pattern NEXT_NAME = Pattern.compile("(?:.*\\bnext page\\b.*|\\W*next\\W*|(?:go to )?page (\\d+)|[→»›>]+)");
	private static final int MAX_PAGES = 8;
	/** Fallback settle ticks when a page arrives via individual SetSlot packets rather than SetContent. */
	private static final int SETTLED_TICKS = 2;
	private static final long TIMEOUT_MS = 3_500;
	private static final long SWEEP_MS = 1_500;

	private enum Mode { SWAP, SCAN }
	private enum Stage { WAIT_MENU, WAIT_EQUIP }

	private static Mode mode;
	private static Stage stage;
	private static String target;
	private static boolean autoMode;
	private static long stageAt;
	private static boolean reclicked;
	private static int clickedSlot = -1;

	private static AbstractContainerMenu hidden;
	private static long sweepUntil;

	private static final List<List<String>> pagesSeen = new ArrayList<>();
	private static List<String> pageNow = List.of();
	private static int settled;

	/** Pet icons seen this session (for the picker UI). */
	private static final Map<String, ItemStack> icons = new HashMap<>();

	public static boolean busy() {
		return mode != null;
	}

	/** Starts a manual swap to {@code petKey} (lowercase, no tier). */
	public static void swapTo(String petKey) {
		AutoPet.onManualSwap();
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.getConnection() == null) return;
		String key = petKey(petKey);
		if (key.isEmpty()) return;
		if (State.saved.petEquipped && key.equals(State.saved.petName)) {
			overlay(mc, "Already wearing " + nice(key));
			return;
		}
		if (SilentRefresh.inCombat()) {
			overlay(mc, "Can't swap pets in combat");
			return;
		}
		autoMode = false;
		begin(mc, Mode.SWAP, key);
	}

	/** Starts an automatic swap initiated by AutoPet. */
	static void autoSwapTo(String petKey) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.getConnection() == null) {
			AutoPet.onSwapFinished(false, "not connected");
			return;
		}
		String key = petKey(petKey);
		if (key.isEmpty()) {
			AutoPet.onSwapFinished(false, "empty pet");
			return;
		}
		if (State.saved.petEquipped && key.equals(State.saved.petName)) {
			AutoPet.onSwapFinished(true, null);
			return;
		}
		autoMode = true;
		begin(mc, Mode.SWAP, key);
	}

	/** Silently scans every page of /pets to populate the picker list. */
	public static void scanAll() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.getConnection() == null) return;
		if (SilentRefresh.inCombat()) {
			overlay(mc, "Can't open /pets in combat");
			return;
		}
		autoMode = false;
		begin(mc, Mode.SCAN, null);
	}

	private static void begin(Minecraft mc, Mode m, String pet) {
		closeHidden(mc, false);
		mode = m;
		target = pet;
		stage = Stage.WAIT_MENU;
		stageAt = System.currentTimeMillis();
		reclicked = false;
		clickedSlot = -1;
		pagesSeen.clear();
		pageNow = List.of();
		settled = 0;
		CommandGate.send("pets");
	}

	/** Ordered list for the picker: pinned pets first, then the rest alphabetically. */
	public static List<String> orderedPets() {
		List<String> out = new ArrayList<>();
		for (String p : State.saved.pinnedPets) {
			if (State.saved.knownPets.contains(p) && !out.contains(p)) out.add(p);
		}
		List<String> rest = new ArrayList<>();
		for (String p : State.saved.knownPets) {
			if (!out.contains(p)) rest.add(p);
		}
		rest.sort(Comparator.naturalOrder());
		out.addAll(rest);
		return out;
	}

	public static boolean isPinned(String key) {
		return State.saved.pinnedPets.contains(key);
	}

	public static void togglePin(String key) {
		if (State.saved.pinnedPets.contains(key)) State.saved.pinnedPets.remove(key);
		else State.saved.pinnedPets.add(key);
		State.save();
	}

	public static ItemStack icon(String key) {
		ItemStack st = icons.get(key);
		return st == null ? ItemStack.EMPTY : st;
	}

	// ---------------------------------------------------------------- packet hooks

	/** Called (game thread) on handleOpenScreen HEAD. True = keep /pets hidden. */
	public static boolean onOpenScreen(MenuType<?> type, int containerId, Component title) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return false;
		boolean pets = isPetsMenuTitle(Text.norm(title.getString()));
		if (pets && mode != null && (stage == Stage.WAIT_MENU || stage == Stage.WAIT_EQUIP)) {
			hidden = type.create(containerId, mc.player.getInventory());
			mc.player.containerMenu = hidden;
			return true;
		}
		if (pets && System.currentTimeMillis() < sweepUntil) {
			ClientPacketListener conn = mc.getConnection();
			if (conn != null) conn.send(new ServerboundContainerClosePacket(containerId));
			return true;
		}
		hidden = null;
		return false;
	}

	/**
	 * Called (game thread) on handleContainerContent TAIL so hidden.slots is already populated.
	 * Reacts immediately (0-tick delay) when the server sends a full page snapshot.
	 */
	public static void onContent(int containerId) {
		if (mode == null || stage != Stage.WAIT_MENU || hidden == null || hidden.containerId != containerId) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.gameMode == null) return;
		processPage(mc, hidden, true);
	}

	// ---------------------------------------------------------------- tick & chat

	public static void tick(Minecraft mc) {
		if (mode == null) return;
		if (mc.player == null || mc.gameMode == null) {
			stop(mc, false);
			return;
		}
		long now = System.currentTimeMillis();
		if (stage == Stage.WAIT_MENU && hidden != null) {
			processPage(mc, hidden, false);
		}
		if (mode != null && now - stageAt > TIMEOUT_MS) {
			if (mode == Mode.SCAN && !pagesSeen.isEmpty()) {
				finishScan(mc, false);
			} else {
				String why = stage == Stage.WAIT_EQUIP ? "no equip reply"
						: pagesSeen.isEmpty() ? "/pets didn't open" : "next page didn't load";
				fail(mc, why);
			}
		}
	}

	/** Called from ChatWatcher with normalized text. */
	public static void onChat(String n) {
		Minecraft mc = Minecraft.getInstance();
		if (n.contains("you can't use commands in combat")) {
			if (mode != null && stage == Stage.WAIT_MENU && hidden == null) {
				boolean wasAuto = autoMode;
				if (!wasAuto) overlay(mc, "Can't swap pets in combat");
				stop(mc, false);
				if (wasAuto) AutoPet.onSwapFinished(false, "in combat");
			}
			return;
		}
		Matcher m = EQUIPPED.matcher(n);
		if (m.find()) {
			String key = petKey(m.group(1));
			if (isValidPetKey(key)) remember(List.of(key));
			if (mode == Mode.SWAP && target != null && key.equals(target)) {
				boolean wasAuto = autoMode;
				if (!wasAuto) overlay(mc, "Swapped to " + nice(target));
				stop(mc, true);
				if (wasAuto) AutoPet.onSwapFinished(true, null);
			}
			return;
		}
		if (n.contains("you unequipped your pet")) {
			if (mode == Mode.SWAP && stage == Stage.WAIT_EQUIP && !reclicked && clickedSlot >= 0 && hidden != null && mc.player != null && mc.gameMode != null) {
				reclicked = true;
				mc.gameMode.handleContainerInput(hidden.containerId, clickedSlot, 0, ContainerInput.PICKUP, mc.player);
				stageAt = System.currentTimeMillis();
			}
		}
	}

	public static void onJoin() {
		hidden = null;
		mode = null;
		stage = null;
		target = null;
		sweepUntil = 0;
		pagesSeen.clear();
		pageNow = List.of();
		settled = 0;
	}

	// ---------------------------------------------------------------- page scanning & clicking

	/**
	 * Inspects the current hidden /pets page.
	 * When {@code fromContent} is true, the server just sent a full SetContent packet:
	 * click the target pet (or Next Page if present) right away with zero tick delay.
	 */
	private static void processPage(Minecraft mc, AbstractContainerMenu menu, boolean fromContent) {
		Slot found = null;
		List<String> seen = new ArrayList<>();
		for (Slot slot : menu.slots) {
			if (slot.container instanceof Inventory) continue;
			ItemStack st = slot.getItem();
			String key = extractPetKey(st);
			if (key == null) continue;
			seen.add(key);
			icons.put(key, st.copy());
			if (mode == Mode.SWAP && found == null && key.equals(target)) found = slot;
		}
		if (seen.isEmpty()) return;

		if (found != null) {
			remember(seen);
			if (equippedLore(found.getItem())) {
				State.saved.petName = target;
				State.saved.petEquipped = true;
				State.save();
				boolean wasAuto = autoMode;
				if (!wasAuto) overlay(mc, "Already wearing " + nice(target));
				stop(mc, true);
				if (wasAuto) AutoPet.onSwapFinished(true, null);
				return;
			}
			clickedSlot = found.index;
			mc.gameMode.handleContainerInput(menu.containerId, found.index, 0, ContainerInput.PICKUP, mc.player);
			stage = Stage.WAIT_EQUIP;
			stageAt = System.currentTimeMillis();
			return;
		}

		// Target not on this page (or we are scanning all pages).
		boolean sameAsLast = !pagesSeen.isEmpty() && seen.equals(pagesSeen.getLast());
		if (sameAsLast) return; // still looking at the old page while waiting for the next one

		Slot next = findNextPage(menu, pagesSeen.size() + 2);
		if (fromContent) {
			// Full SetContent packet arrived: if Next Page is already here, flip immediately!
			if (next == null) {
				// Might be the last page; let 1-2 ticks pass in case a button arrives via SetSlot.
				pageNow = seen;
				settled = 1;
				return;
			}
		} else {
			settled = seen.equals(pageNow) ? settled + 1 : 1;
			pageNow = seen;
			if (settled < SETTLED_TICKS) return;
		}

		remember(seen);
		boolean loop = pagesSeen.contains(seen);
		pagesSeen.add(seen);
		if (loop || next == null || pagesSeen.size() >= MAX_PAGES) {
			if (mode == Mode.SCAN) finishScan(mc, !loop && next == null);
			else fail(mc, nice(target) + " wasn't found in /pets");
			return;
		}
		settled = 0;
		pageNow = List.of();
		stageAt = System.currentTimeMillis();
		mc.gameMode.handleContainerInput(menu.containerId, next.index, 0, ContainerInput.PICKUP, mc.player);
	}

	private static Slot findNextPage(AbstractContainerMenu menu, int wantedPage) {
		for (Slot slot : menu.slots) {
			if (slot.container instanceof Inventory || slot.getItem().isEmpty()) continue;
			String name = Text.norm(slot.getItem().getHoverName().getString());
			if (name.isEmpty()) continue;
			if (isNextPage(name, loreText(slot.getItem()), wantedPage)) return slot;
		}
		return null;
	}

	static boolean isNextPage(String name, String lore, int wanted) {
		Matcher m = NEXT_NAME.matcher(name);
		if (m.matches()) return m.group(1) == null || Integer.parseInt(m.group(1)) == wanted;
		return lore.contains("next page");
	}

	private static void finishScan(Minecraft mc, boolean complete) {
		if (complete) {
			List<String> all = new ArrayList<>();
			for (List<String> page : pagesSeen) {
				for (String p : page) if (!all.contains(p)) all.add(p);
			}
			if (!all.isEmpty()) {
				State.saved.knownPets.clear();
				State.saved.knownPets.addAll(all);
				State.save();
			}
		}
		int count = State.saved.knownPets.size();
		overlay(mc, "Saved " + count + (count == 1 ? " pet" : " pets"));
		stop(mc, true);
		if (Ui.screen(mc) instanceof PetSwapScreen s) s.refresh();
	}

	private static void fail(Minecraft mc, String why) {
		boolean wasAuto = autoMode;
		if (!wasAuto) overlay(mc, "Pet swap failed: " + why);
		stop(mc, true);
		if (wasAuto) AutoPet.onSwapFinished(false, why);
	}

	private static void stop(Minecraft mc, boolean sweep) {
		closeHidden(mc, sweep);
		mode = null;
		stage = null;
		target = null;
		autoMode = false;
	}

	private static void closeHidden(Minecraft mc, boolean sweep) {
		if (sweep) sweepUntil = System.currentTimeMillis() + SWEEP_MS;
		if (hidden == null) return;
		AbstractContainerMenu menu = hidden;
		hidden = null;
		if (mc.player == null || mc.player.containerMenu != menu) return;
		ClientPacketListener conn = mc.getConnection();
		if (conn != null) conn.send(new ServerboundContainerClosePacket(menu.containerId));
		mc.player.containerMenu = mc.player.inventoryMenu;
	}

	// ---------------------------------------------------------------- learning from manual /pets

	/** True only for the player's /pets menu, not /petlist, pet shops, eggs, crates, or trails. */
	public static boolean isPetsMenuTitle(String title) {
		if (!title.contains("pet")) return false;
		if (title.contains("list") || title.contains("shop") || title.contains("egg")
				|| title.contains("crate") || title.contains("trail") || title.contains("index")
				|| title.contains("info")) return false;
		return true;
	}

	/** Called by MenuReader while the player has /pets open manually. Read-only. */
	public static void learnFromMenu(AbstractContainerMenu menu) {
		List<String> seen = new ArrayList<>();
		for (Slot slot : menu.slots) {
			if (slot.container instanceof Inventory) continue;
			ItemStack st = slot.getItem();
			String key = extractOwnedPetKey(st);
			if (key == null) continue;
			seen.add(key);
			icons.put(key, st.copy());
		}
		if (!seen.isEmpty()) remember(seen);
	}

	private static void remember(List<String> pets) {
		boolean changed = false;
		for (String p : pets) {
			if (!State.saved.knownPets.contains(p)) {
				State.saved.knownPets.add(p);
				changed = true;
			}
		}
		if (changed) State.save();
	}

	// ---------------------------------------------------------------- item & text helpers

	/** Extracts a valid pet key from a /pets slot, or null for menu buttons / fillers. */
	static String extractPetKey(ItemStack st) {
		if (st.isEmpty()) return null;
		String itemId = st.getItem().toString();
		if (itemId.contains("glass_pane") || itemId.contains("barrier") || itemId.contains("arrow")) return null;
		String key = petKey(st.getHoverName().getString());
		if (!isValidPetKey(key)) return null;
		if (key.endsWith(" pet")) return key;
		String lore = loreText(st);
		if ((lore.contains("equip") || lore.contains("unequip")) && (lore.contains("tier") || lore.contains("level") || lore.contains("pet"))) {
			return key;
		}
		return null;
	}

	/** Stricter check for manually opened menus: requires equip/unequip lore so unowned pets in /petlist are never saved. */
	static String extractOwnedPetKey(ItemStack st) {
		String key = extractPetKey(st);
		if (key == null) return null;
		String lore = loreText(st);
		if (!lore.contains("equip") && !lore.contains("unequip")) return null;
		return key;
	}

	static boolean isValidPetKey(String key) {
		if (key == null || key.isEmpty()) return false;
		if (key.equals("pet trails") || key.equals("rename pet") || key.startsWith("pets collected")) return false;
		if (key.contains("next page") || key.contains("previous page") || key.contains("prev page")) return false;
		if (key.equals("close") || key.equals("back") || key.contains("unequip")) return false;
		return true;
	}

	private static boolean equippedLore(ItemStack st) {
		ItemLore lore = st.get(DataComponents.LORE);
		if (lore == null) return false;
		for (Component line : lore.lines()) {
			String l = Text.norm(line.getString());
			if (l.contains("unequip") || l.equals("equipped") || l.contains("currently equipped")) return true;
		}
		return false;
	}

	private static String loreText(ItemStack st) {
		ItemLore lore = st.get(DataComponents.LORE);
		if (lore == null) return "";
		StringBuilder b = new StringBuilder();
		for (Component line : lore.lines()) b.append(Text.norm(line.getString())).append('\n');
		return b.toString();
	}

	/** "Halo Pet [Tier 2]" -> "halo pet". */
	public static String petKey(String name) {
		return TIER.matcher(Text.norm(name)).replaceAll("").trim();
	}

	/** "halo pet" -> "Halo Pet". */
	public static String nice(String key) {
		if (key == null || key.isEmpty()) return "-";
		StringBuilder b = new StringBuilder();
		for (String w : key.split(" ")) {
			if (w.isEmpty()) continue;
			if (!b.isEmpty()) b.append(' ');
			b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
		}
		return b.toString();
	}

	private static void overlay(Minecraft mc, String msg) {
		if (mc.player != null) mc.player.sendOverlayMessage(Component.literal(msg));
	}
}
