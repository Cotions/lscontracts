package dev.lscontracts;

import dev.lscontracts.mixin.BossHealthOverlayAccessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.LerpingBossEvent;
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
 * Automatic personal booster toggle (off by default, configured under Boosters in settings).
 *
 * Supports both single-booster players and higher-rank players who can run one of each booster type
 * simultaneously (e.g. Fortune + XP + Credits + Celestial):
 * - Activates your selected mining boosters when you break real mine blocks, or your mob boosters when you
 *   hit/kill mobs, by opening /booster hidden and clicking the matching booster slot(s).
 * - Cancels unwanted boosters via "/booster cancel" (when stopping all) or clicking the specific
 *   "Cancel <Type> Booster" dye inside /booster (when keeping other active types running).
 * - Automatically pauses all active personal boosters after {@code State.saved.boosterIdleSec}s of idle.
 */
public final class AutoBooster {
	private AutoBooster() {}

	private static final Pattern MULT = Pattern.compile("^multiplier:\\s*([0-9]+(?:\\.[0-9]+)?x)\\b");
	private static final Pattern LENGTH = Pattern.compile("^length:\\s*(.+)$");
	private static final Pattern BAR_ACTIVE = Pattern.compile("^(?!global\\b)(.+?)\\s+booster\\s+active!\\s*([0-9]+(?:\\.[0-9]+)?x)(?:\\s*[•·]\\s*(.+))?$");
	private static final Pattern CHAT_ACTIVATED = Pattern.compile("^\\[lightskies\\] • activated an? ([0-9]+(?:\\.[0-9]+)?x) (.+?) booster(?: for (.+?))?!$");
	private static final Pattern CHAT_CANCELLED = Pattern.compile("^\\[lightskies\\] • you have cancelled your (.+?) booster!$");
	private static final Pattern CHAT_EXPIRED = Pattern.compile("^\\[lightskies\\] • your (.+?) booster has expired");

	private static final int MAX_PAGES = 6;
	private static final int SETTLED_TICKS = 2;
	private static final long TIMEOUT_MS = 3_500;
	private static final long SWEEP_MS = 1_500;
	private static final long ACTION_COOLDOWN_MS = 1_400;
	private static final long CANCEL_RETRY_MS = 2_500;

	private enum Mode { ACTIVATE, CANCEL_TYPE, SCAN }
	private enum Stage { WAIT_MENU, WAIT_REPLY }

	private static Mode mode;
	private static Stage stage;
	/** Booster key for ACTIVATE ("fortune 1.05x"), or booster type for CANCEL_TYPE ("fortune"). */
	private static String target;
	private static long stageAt;

	private static AbstractContainerMenu hidden;
	private static long sweepUntil;

	private static final List<List<String>> pagesSeen = new ArrayList<>();
	private static final Map<String, String> scanFound = new LinkedHashMap<>();
	private static List<String> pageNow = List.of();
	private static int settled;

	/** Booster icons seen this session (key -> ItemStack). */
	private static final Map<String, ItemStack> icons = new HashMap<>();

	/** Live active personal boosters: key ("fortune 1.05x") -> remaining time text. */
	private static final Map<String, String> activeBoosters = new LinkedHashMap<>();
	private static final Map<String, Long> activeConfirmedAt = new HashMap<>();
	private static long lastActivatedAt;
	private static long lastMineAt;
	private static long lastMobAt;
	private static long nextActionAt;
	private static long cancelSentAt;
	private static long combatBlockedUntil;
	/** Booster keys that weren't found or hit the rank slot cap (suppressed until refreshed/changed). */
	private static final Set<String> suppressedKeys = new HashSet<>();

	public static boolean busy() {
		return mode != null;
	}

	public static Map<String, String> activeBoosters() {
		return activeBoosters;
	}

	public static boolean isActive(String key) {
		return activeBoosters.containsKey(key);
	}

	public static String activeSummary() {
		if (activeBoosters.isEmpty()) return "none";
		List<String> parts = new ArrayList<>();
		for (var e : activeBoosters.entrySet()) {
			parts.add(nice(e.getKey()) + (e.getValue().isEmpty() ? "" : " (" + e.getValue() + ")"));
		}
		return String.join(", ", parts);
	}

	public static String listSummary(List<String> keys) {
		if (keys == null || keys.isEmpty()) return "OFF";
		List<String> parts = new ArrayList<>();
		for (String k : keys) parts.add(nice(k));
		return String.join(", ", parts);
	}

	public static ItemStack icon(String key) {
		ItemStack st = icons.get(key);
		return st == null ? ItemStack.EMPTY : st;
	}

	/** Toggles {@code key} in the mining or mob list; replaces any other multiplier of the same booster type. */
	public static void toggle(boolean mining, String key) {
		List<String> list = mining ? State.saved.miningBoosters : State.saved.mobBoosters;
		if (list.contains(key)) {
			list.remove(key);
		} else {
			String type = typeOf(key);
			list.removeIf(k -> typeOf(k).equals(type));
			list.add(key);
		}
		clearMissing();
		State.save();
	}

	/** Ordered list of known boosters for the UI (type then multiplier ascending). */
	public static List<String> orderedBoosters() {
		List<String> out = new ArrayList<>(State.saved.knownBoosters.keySet());
		for (String k : State.saved.miningBoosters) if (!out.contains(k)) out.add(k);
		for (String k : State.saved.mobBoosters) if (!out.contains(k)) out.add(k);
		out.sort(Comparator.comparing(AutoBooster::typeOf).thenComparingDouble(AutoBooster::multValue));
		return out;
	}

	public static String lengthOf(String key) {
		String len = State.saved.knownBoosters.get(key);
		return len == null ? "" : len;
	}

	/** Called when the user changes selection or opens /booster, clearing any suppressed keys. */
	public static void clearMissing() {
		suppressedKeys.clear();
	}

	/** Called on server-confirmed mine block breaks. */
	public static void onMine() {
		if (!LsContracts.onLightSkies()) return;
		lastMineAt = System.currentTimeMillis();
	}

	/** Called when the player hits a mob or Mob Kills increases on LightSkies. */
	public static void onMobActivity() {
		if (!LsContracts.onLightSkies()) return;
		lastMobAt = System.currentTimeMillis();
	}

	/** Silently scans /booster to learn all available boosters and their remaining lengths. */
	public static void scanAll() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.getConnection() == null) return;
		if (PetSwap.busy() || SilentRefresh.busy() != null) {
			overlay(mc, "Busy with another menu; try again");
			return;
		}
		clearMissing();
		begin(mc, Mode.SCAN, null);
	}

	/** Sends /booster cancel immediately. */
	public static void cancelNow() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.getConnection() == null) return;
		cancelSentAt = System.currentTimeMillis();
		nextActionAt = cancelSentAt + ACTION_COOLDOWN_MS;
		CommandGate.send(boosterCmd() + " cancel");
	}

	private static String boosterCmd() {
		String c = State.saved.boosterCommand;
		return c == null || c.isBlank() ? "booster" : c.trim();
	}

	private static void begin(Minecraft mc, Mode m, String tgt) {
		closeHidden(mc, false);
		mode = m;
		target = tgt;
		stage = Stage.WAIT_MENU;
		stageAt = System.currentTimeMillis();
		pagesSeen.clear();
		scanFound.clear();
		pageNow = List.of();
		settled = 0;
		CommandGate.send(boosterCmd());
	}

	// ---------------------------------------------------------------- packet hooks

	/** Called (game thread) on handleOpenScreen HEAD. True = keep /booster hidden. */
	public static boolean onOpenScreen(MenuType<?> type, int containerId, Component title) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return false;
		boolean boosters = isBoostersMenuTitle(Text.norm(title.getString()));
		if (boosters && mode != null && (stage == Stage.WAIT_MENU || stage == Stage.WAIT_REPLY)) {
			hidden = type.create(containerId, mc.player.getInventory());
			mc.player.containerMenu = hidden;
			return true;
		}
		if (boosters && System.currentTimeMillis() < sweepUntil) {
			ClientPacketListener conn = mc.getConnection();
			if (conn != null) conn.send(new ServerboundContainerClosePacket(containerId));
			return true;
		}
		hidden = null;
		return false;
	}

	/** Called (game thread) on handleContainerContent TAIL so hidden.slots is already populated. */
	public static void onContent(int containerId) {
		if (mode == null || stage != Stage.WAIT_MENU || hidden == null || hidden.containerId != containerId) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.gameMode == null) return;
		processPage(mc, hidden, true);
	}

	// ---------------------------------------------------------------- tick & chat

	public static void tick(Minecraft mc) {
		if (mc.player == null || mc.gameMode == null || mc.getConnection() == null) {
			if (mode != null) stop(mc, false);
			return;
		}
		long now = System.currentTimeMillis();
		readBossBars(mc, now);

		if (mode != null) {
			if (stage == Stage.WAIT_MENU && hidden != null) {
				processPage(mc, hidden, false);
			}
			if (mode != null && now - stageAt > TIMEOUT_MS) {
				if (mode == Mode.SCAN && !pagesSeen.isEmpty()) {
					finishScan(mc, false);
				} else {
					String why = stage == Stage.WAIT_REPLY ? "no server reply"
							: pagesSeen.isEmpty() ? "/" + boosterCmd() + " didn't open" : "next page didn't load";
					if (mode == Mode.SCAN) overlay(mc, "Booster scan failed: " + why);
					else LsContracts.LOG.info("[lscontracts] auto booster failed ({}): {}", mode, why);
					nextActionAt = now + 4_000;
					stop(mc, true);
				}
			}
			return;
		}

		if (!State.saved.autoBooster || !mc.player.isAlive()) return;
		if (now < nextActionAt || now < combatBlockedUntil) return;
		if (PetSwap.busy() || SilentRefresh.busy() != null) return;

		long idleMs = Math.max(2, State.saved.boosterIdleSec) * 1000L;
		boolean mineActive = !State.saved.miningBoosters.isEmpty() && lastMineAt > 0 && now - lastMineAt < idleMs;
		boolean mobActive = !State.saved.mobBoosters.isEmpty() && lastMobAt > 0 && now - lastMobAt < idleMs;
		boolean anyRecentActivity = (lastMineAt > 0 && now - lastMineAt < idleMs)
				|| (lastMobAt > 0 && now - lastMobAt < idleMs);

		List<String> desired = List.of();
		if (mineActive && mobActive) {
			desired = lastMineAt >= lastMobAt ? State.saved.miningBoosters : State.saved.mobBoosters;
		} else if (mineActive) {
			desired = State.saved.miningBoosters;
		} else if (mobActive) {
			desired = State.saved.mobBoosters;
		}

		// Case 1: Idle (no recent mining/mob activity) and any personal booster is active -> /booster cancel.
		if (desired.isEmpty()) {
			if (!activeBoosters.isEmpty() && !anyRecentActivity
					&& now - lastActivatedAt >= idleMs
					&& now - cancelSentAt >= CANCEL_RETRY_MS
					&& CommandGate.queued() < 2) {
				cancelSentAt = now;
				nextActionAt = now + ACTION_COOLDOWN_MS;
				CommandGate.send(boosterCmd() + " cancel");
			}
			return;
		}

		// Find active boosters that shouldn't be active right now.
		List<String> unwanted = new ArrayList<>();
		boolean keepingAny = false;
		for (String active : activeBoosters.keySet()) {
			if (desired.contains(active)) keepingAny = true;
			else unwanted.add(active);
		}

		// Case 2: Unwanted booster(s) active.
		if (!unwanted.isEmpty()) {
			if (!keepingAny) {
				// None of the currently active boosters are wanted -> fast direct /booster cancel.
				if (now - cancelSentAt >= CANCEL_RETRY_MS && CommandGate.queued() < 2) {
					cancelSentAt = now;
					nextActionAt = now + ACTION_COOLDOWN_MS;
					CommandGate.send(boosterCmd() + " cancel");
				}
			} else if (Ui.screen(mc) == null && CommandGate.queued() == 0) {
				// Multi-booster rank: keep wanted active types running, cancel ONLY the unwanted type via its Cancel dye!
				nextActionAt = now + ACTION_COOLDOWN_MS;
				begin(mc, Mode.CANCEL_TYPE, typeOf(unwanted.getFirst()));
			}
			return;
		}

		// Case 3: Activate the next missing desired booster (one per cycle; multi-booster ranks activate each in turn).
		String nextNeeded = null;
		for (String want : desired) {
			if (!activeBoosters.containsKey(want) && !suppressedKeys.contains(want)) {
				nextNeeded = want;
				break;
			}
		}
		if (nextNeeded == null) return;
		if (Ui.screen(mc) != null || CommandGate.queued() > 0) return;
		nextActionAt = now + ACTION_COOLDOWN_MS;
		begin(mc, Mode.ACTIVATE, nextNeeded);
	}

	/** Reads ALL active personal booster boss bars ("Fortune Booster Active! 1.05x • 2d 22h 3m"). */
	private static void readBossBars(Minecraft mc, long now) {
		var overlay = Ui.bossOverlay(mc);
		if (!(overlay instanceof BossHealthOverlayAccessor acc)) return;
		Map<?, LerpingBossEvent> events = acc.lscontracts$events();
		if (events == null) return;
		Set<String> seenNow = new HashSet<>();
		for (LerpingBossEvent ev : events.values()) {
			String name = Text.norm(ev.getName().getString());
			Matcher m = BAR_ACTIVE.matcher(name);
			if (!m.matches()) continue;
			String key = makeKey(m.group(1), m.group(2));
			String time = m.group(3) == null ? "" : m.group(3).trim();
			seenNow.add(key);
			if (!activeBoosters.containsKey(key)) lastActivatedAt = now;
			activeBoosters.put(key, time);
			activeConfirmedAt.put(key, now);
			if (!time.isEmpty() && !time.equals(State.saved.knownBoosters.get(key))) {
				State.saved.knownBoosters.put(key, time);
			}
		}
		// Drop any booster whose boss bar has been gone for > 3s (expired or cancelled).
		activeBoosters.keySet().removeIf(k -> !seenNow.contains(k) && now - activeConfirmedAt.getOrDefault(k, 0L) > 3_000);
		activeConfirmedAt.keySet().retainAll(activeBoosters.keySet());
	}

	/** Called from ChatWatcher with normalized chat text. */
	public static void onChat(String n) {
		Minecraft mc = Minecraft.getInstance();
		long now = System.currentTimeMillis();
		if (n.contains("you can't use commands in combat")) {
			if (mode != null && stage == Stage.WAIT_MENU && hidden == null) {
				combatBlockedUntil = now + 12_000;
				if (mode == Mode.SCAN) overlay(mc, "Can't open /" + boosterCmd() + " in combat");
				stop(mc, false);
			} else if (now - cancelSentAt < 2_000) {
				combatBlockedUntil = now + 12_000;
			}
			return;
		}
		// Rank limit / already-active refusal when trying to stack more boosters than rank allows.
		if (mode == Mode.ACTIVATE && stage == Stage.WAIT_REPLY
				&& (n.contains("already have a booster") || n.contains("already have the maximum") || n.contains("max boosters") || n.contains("can only have"))) {
			if (target != null) suppressedKeys.add(target);
			LsContracts.LOG.info("[lscontracts] auto booster hit server limit for {}: {}", target, n);
			nextActionAt = now + ACTION_COOLDOWN_MS;
			stop(mc, true);
			return;
		}
		Matcher m = CHAT_ACTIVATED.matcher(n);
		if (m.find()) {
			String type = Text.norm(m.group(2)).replace("booster", "").trim();
			String key = makeKey(type, m.group(1));
			String len = m.group(3) == null ? "" : m.group(3).trim();
			// Only one booster per type can be active.
			activeBoosters.keySet().removeIf(k -> typeOf(k).equals(type));
			activeBoosters.put(key, len);
			activeConfirmedAt.put(key, now);
			lastActivatedAt = now;
			if (!len.isEmpty()) {
				State.saved.knownBoosters.put(key, len);
				State.save();
			}
			if (mode == Mode.ACTIVATE) {
				nextActionAt = now + ACTION_COOLDOWN_MS;
				stop(mc, true);
			}
			return;
		}
		Matcher cm = CHAT_CANCELLED.matcher(n);
		if (cm.find()) {
			String type = Text.norm(cm.group(1)).replace("booster", "").trim();
			activeBoosters.keySet().removeIf(k -> typeOf(k).equals(type));
			activeConfirmedAt.keySet().retainAll(activeBoosters.keySet());
			cancelSentAt = 0;
			if (mode == Mode.CANCEL_TYPE) {
				nextActionAt = now + ACTION_COOLDOWN_MS;
				stop(mc, true);
			}
			return;
		}
		Matcher em = CHAT_EXPIRED.matcher(n);
		if (em.find()) {
			String type = Text.norm(em.group(1)).replace("booster", "").trim();
			activeBoosters.keySet().removeIf(k -> typeOf(k).equals(type));
			activeConfirmedAt.keySet().retainAll(activeBoosters.keySet());
			return;
		}
		if (n.contains("you do not have a booster active")) {
			activeBoosters.clear();
			activeConfirmedAt.clear();
			cancelSentAt = 0;
		}
	}

	public static void onJoin() {
		hidden = null;
		mode = null;
		stage = null;
		target = null;
		sweepUntil = 0;
		activeBoosters.clear();
		activeConfirmedAt.clear();
		lastActivatedAt = 0;
		lastMineAt = 0;
		lastMobAt = 0;
		nextActionAt = 0;
		cancelSentAt = 0;
		combatBlockedUntil = 0;
		suppressedKeys.clear();
		pagesSeen.clear();
		scanFound.clear();
		pageNow = List.of();
		settled = 0;
	}

	// ---------------------------------------------------------------- page scanning & clicking

	private static void processPage(Minecraft mc, AbstractContainerMenu menu, boolean fromContent) {
		Slot found = null;
		List<String> seen = new ArrayList<>();
		Map<String, String> lengths = new LinkedHashMap<>();
		for (Slot slot : menu.slots) {
			if (slot.container instanceof Inventory) continue;
			ItemStack st = slot.getItem();
			if (mode == Mode.CANCEL_TYPE && found == null && isCancelSlotFor(st, target)) {
				found = slot;
			}
			BoosterInfo info = extractBooster(st);
			if (info == null) continue;
			seen.add(info.key);
			lengths.put(info.key, info.length);
			icons.put(info.key, st.copy());
			if (mode == Mode.ACTIVATE && found == null && info.key.equals(target)) found = slot;
		}
		if (seen.isEmpty() && found == null) return;

		if (found != null) {
			if (!lengths.isEmpty()) remember(lengths);
			mc.gameMode.handleContainerInput(menu.containerId, found.index, 0, ContainerInput.PICKUP, mc.player);
			stage = Stage.WAIT_REPLY;
			stageAt = System.currentTimeMillis();
			return;
		}

		boolean sameAsLast = !pagesSeen.isEmpty() && seen.equals(pagesSeen.getLast());
		if (sameAsLast) return;

		Slot next = findNextPage(menu, pagesSeen.size() + 2);
		if (fromContent) {
			if (next == null) {
				pageNow = seen;
				settled = 1;
				return;
			}
		} else {
			settled = seen.equals(pageNow) ? settled + 1 : 1;
			pageNow = seen;
			if (settled < SETTLED_TICKS) return;
		}

		scanFound.putAll(lengths);
		boolean loop = pagesSeen.contains(seen);
		pagesSeen.add(seen);
		if (loop || next == null || pagesSeen.size() >= MAX_PAGES) {
			if (mode == Mode.SCAN) {
				finishScan(mc, !loop && next == null);
			} else if (mode == Mode.CANCEL_TYPE) {
				// Couldn't find individual cancel dye: fall back to /booster cancel.
				stop(mc, true);
				cancelNow();
			} else {
				remember(scanFound);
				if (target != null) {
					suppressedKeys.add(target);
					LsContracts.say("Auto Booster: " + nice(target) + " wasn't found in /" + boosterCmd() + " (paused until refreshed).");
				}
				stop(mc, true);
			}
			return;
		}
		settled = 0;
		pageNow = List.of();
		stageAt = System.currentTimeMillis();
		mc.gameMode.handleContainerInput(menu.containerId, next.index, 0, ContainerInput.PICKUP, mc.player);
	}

	/** Matches the "Cancel Fortune Booster" dye slot in /booster for a specific booster type. */
	private static boolean isCancelSlotFor(ItemStack st, String wantedType) {
		if (st.isEmpty() || wantedType == null || wantedType.isEmpty()) return false;
		String name = Text.norm(st.getHoverName().getString());
		if (!name.startsWith("cancel ") || !name.contains("booster")) return false;
		String type = name.substring("cancel ".length()).replace("booster", "").trim();
		return type.equals(wantedType);
	}

	private static Slot findNextPage(AbstractContainerMenu menu, int wantedPage) {
		for (Slot slot : menu.slots) {
			if (slot.container instanceof Inventory || slot.getItem().isEmpty()) continue;
			String name = Text.norm(slot.getItem().getHoverName().getString());
			if (name.isEmpty()) continue;
			if (PetSwap.isNextPage(name, loreText(slot.getItem()), wantedPage)) return slot;
		}
		return null;
	}

	private static void finishScan(Minecraft mc, boolean complete) {
		if (complete && !scanFound.isEmpty()) {
			State.saved.knownBoosters.clear();
			State.saved.knownBoosters.putAll(scanFound);
			State.save();
		} else if (!scanFound.isEmpty()) {
			remember(scanFound);
		}
		int count = State.saved.knownBoosters.size();
		overlay(mc, "Saved " + count + (count == 1 ? " booster" : " boosters"));
		stop(mc, true);
		if (Ui.screen(mc) instanceof BoosterScreen s) s.refresh();
	}

	private static void stop(Minecraft mc, boolean sweep) {
		closeHidden(mc, sweep);
		mode = null;
		stage = null;
		target = null;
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

	// ---------------------------------------------------------------- learning from manual /booster

	public static boolean isBoostersMenuTitle(String title) {
		return title.equals("boosters") || title.equals("booster") || title.startsWith("boosters ");
	}

	/** Called by MenuReader while the player has /booster open manually. Read-only. */
	public static void learnFromMenu(AbstractContainerMenu menu) {
		Map<String, String> found = new LinkedHashMap<>();
		for (Slot slot : menu.slots) {
			if (slot.container instanceof Inventory) continue;
			ItemStack st = slot.getItem();
			BoosterInfo info = extractBooster(st);
			if (info == null) continue;
			found.put(info.key, info.length);
			icons.put(info.key, st.copy());
		}
		if (!found.isEmpty()) {
			clearMissing();
			remember(found);
		}
	}

	private static void remember(Map<String, String> found) {
		boolean changed = false;
		for (var e : found.entrySet()) {
			String prev = State.saved.knownBoosters.get(e.getKey());
			if (prev == null || (!e.getValue().isEmpty() && !e.getValue().equals(prev))) {
				State.saved.knownBoosters.put(e.getKey(), e.getValue());
				changed = true;
			}
		}
		if (changed) State.save();
	}

	// ---------------------------------------------------------------- item & text helpers

	private record BoosterInfo(String key, String length) {}

	private static BoosterInfo extractBooster(ItemStack st) {
		if (st.isEmpty()) return null;
		String itemId = st.getItem().toString();
		if (itemId.contains("glass_pane") || itemId.contains("barrier") || itemId.contains("arrow")) return null;
		String name = Text.norm(st.getHoverName().getString());
		if (name.isEmpty() || name.startsWith("cancel ") || !name.contains("booster")) return null;
		if (name.startsWith("global ")) return null;
		String type = name.replace("booster", "").trim();
		if (type.isEmpty()) return null;

		ItemLore lore = st.get(DataComponents.LORE);
		if (lore == null) return null;
		String mult = null;
		String length = "";
		boolean activatable = false;
		for (Component line : lore.lines()) {
			String l = Text.norm(line.getString());
			Matcher mm = MULT.matcher(l);
			if (mm.find()) mult = mm.group(1);
			Matcher lm = LENGTH.matcher(l);
			if (lm.find()) length = lm.group(1).trim();
			if (l.contains("click to activate")) activatable = true;
		}
		if (mult == null || !activatable) return null;
		return new BoosterInfo(makeKey(type, mult), length);
	}

	private static String loreText(ItemStack st) {
		ItemLore lore = st.get(DataComponents.LORE);
		if (lore == null) return "";
		StringBuilder b = new StringBuilder();
		for (Component line : lore.lines()) b.append(Text.norm(line.getString())).append('\n');
		return b.toString();
	}

	static String makeKey(String type, String mult) {
		String t = Text.norm(type).replace("booster", "").trim();
		String m = Text.norm(mult).trim();
		if (!m.endsWith("x")) m += "x";
		return (t + " " + m).trim();
	}

	static String typeOf(String key) {
		int sp = key.lastIndexOf(' ');
		return sp > 0 ? key.substring(0, sp) : key;
	}

	private static double multValue(String key) {
		int sp = key.lastIndexOf(' ');
		if (sp < 0) return 0;
		String m = key.substring(sp + 1).replace("x", "");
		try {
			return Double.parseDouble(m);
		} catch (NumberFormatException ignored) {
			return 0;
		}
	}

	/** "fortune 1.05x" -> "Fortune 1.05x". */
	public static String nice(String key) {
		if (key == null || key.isEmpty()) return "OFF";
		StringBuilder b = new StringBuilder();
		for (String w : key.split(" ")) {
			if (w.isEmpty()) continue;
			if (!b.isEmpty()) b.append(' ');
			if (w.equals("xp")) b.append("XP");
			else if (Character.isDigit(w.charAt(0))) b.append(w);
			else b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
		}
		return b.toString();
	}

	private static void overlay(Minecraft mc, String msg) {
		if (mc.player != null) mc.player.sendOverlayMessage(Component.literal(msg));
	}
}
