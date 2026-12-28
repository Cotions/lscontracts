package dev.lscontracts;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/** Local counting between menu syncs. Only watches what the server sends; never acts. */
public final class Trackers {
	private Trackers() {}

	// ---------- blocks ----------
	private record Pending(BlockPos pos, BlockState before, long tick, boolean withTool) {}

	private static final Deque<Pending> pending = new ArrayDeque<>();
	private static long tick;
	/** Wait this long before trusting a break; a rejected break gets reverted by the server well before this. */
	private static final int CONFIRM_TICKS = 20;

	/** Called from the mixin when the client predicts it broke a block. */
	public static void onLocalBreak(BlockPos pos, BlockState before) {
		if (before.isAir() || !LsContracts.onLightSkies()) return;
		// Ignore 0-hardness non-solid plants/decorations (ferns, grass, flowers...) around mines so swiping them never counts.
		Minecraft mc = Minecraft.getInstance();
		if (mc.level != null && before.getDestroySpeed(mc.level, pos) == 0f && before.getCollisionShape(mc.level, pos).isEmpty()) return;
		BlockPos imm = pos.immutable();
		lastLocalBreakTick = tick;
		pending.addLast(new Pending(imm, before, tick, State.toolGoal > 0));
		recentBreaks.addLast(new Recent(imm, before, tick));
		while (recentBreaks.size() > 64) recentBreaks.removeFirst();
	}

	/**
	 * Server sent a single-block update (typically WorldGuard/mine protection reverting a cancelled break).
	 * Drop that position from pending/recentBreaks so protected blocks are never counted as mined.
	 */
	public static void onServerBlockUpdate(BlockPos pos, BlockState newState) {
		if (newState == null || newState.isAir() || !LsContracts.onLightSkies()) return;
		boolean removed = recentBreaks.removeIf(r -> r.pos.equals(pos) && tick - r.tick <= 15);
		pending.removeIf(p -> p.pos.equals(pos));
		if (removed && recentBreaks.isEmpty()) {
			lastLocalBreakTick = -100_000;
		}
	}

	// ---------- block tracker: which block each server-confirmed break was ----------
	private record Recent(BlockPos pos, BlockState state, long tick) {}

	private static final Deque<Recent> recentBreaks = new ArrayDeque<>();
	private static BlockState lastConfirmedBlock;
	private static long lastConfirmedBlockAt;
	private static long lastMiningXpAt;

	/** True if the server sent a mining/AFK "+XP" action bar (or confirmed block break) within {@code windowMs}. */
	public static boolean recentlyEarnedMiningXp(long windowMs) {
		return lastMiningXpAt > 0 && System.currentTimeMillis() - lastMiningXpAt <= windowMs;
	}

	/** Oldest non-reverted local break from the last 600ms (12 ticks) that hasn't been matched to a "+XP" bar yet. */
	private static BlockState takeRecentBreak() {
		while (!recentBreaks.isEmpty() && tick - recentBreaks.peekFirst().tick > 12) recentBreaks.removeFirst();
		Recent r = recentBreaks.pollFirst();
		return r != null ? r.state : null;
	}

	private static void countBlock(BlockState state) {
		long now = System.currentTimeMillis();
		if (state != null) {
			lastConfirmedBlock = state;
			lastConfirmedBlockAt = now;
		} else if (lastConfirmedBlock != null && now - lastConfirmedBlockAt <= 2_500) {
			state = lastConfirmedBlock;
		}
		if (State.sessionStart == 0) State.sessionStart = now;
		String name = state == null ? "Other" : state.getBlock().getName().getString();
		State.sessionBlocks.merge(name, 1L, Long::sum);
		if (state != null) State.sessionBlockIcons.putIfAbsent(name, new net.minecraft.world.item.ItemStack(state.getBlock().asItem()));
		State.sessionBlockTotal++;
		Money.onBlock(now);
	}

	private static void confirmBlocks(Minecraft mc) {
		while (!pending.isEmpty() && tick - pending.peekFirst().tick >= CONFIRM_TICKS) {
			Pending p = pending.removeFirst();
			// The server's "+N XP" action bar is the real signal; only fall back to world checks without it.
			if (mc.level == null || actionBarActive()) continue;
			BlockState now = mc.level.getBlockState(p.pos);
			if (now.isAir()) { // actually stayed broken to air (not reverted or state-toggled)
				State.add(TaskType.BLOCKS, 1);
				countBlock(p.before);
				lastMiningXpAt = System.currentTimeMillis();
				AutoBooster.onMine();
				if (p.withTool) State.toolLocal++;
			}
		}
	}

	// ---------- action bar ("+1XP · 2,605/57,855 · +3.5") sent by the server for each mined block ----------
	private static final java.util.regex.Pattern MINE_BAR =
			java.util.regex.Pattern.compile("\\+\\s*([0-9][0-9,.]*[kmb]?)\\s*xp\\b");
	private static long lastActionBarTick = -100_000;
	private static String lastBarText = "";
	private static final java.util.Set<String> loggedShapes = new java.util.HashSet<>();

	public static boolean actionBarActive() {
		return tick - lastActionBarTick < 200; // seen in the last 10 seconds
	}

	private static long lastProcTick = -100_000;

	/**
	 * Tool treasure passive fired: counter back to 0. The on-screen popup (spawn) comes first; the
	 * "Buried treasure!" chat line (opening the chest) is only used if no popup was seen in the last minute.
	 */
	public static void toolProc(boolean popup) {
		if (!popup && tick - lastProcTick < 1200) return;
		// Title + subtitle (+ chat, + lore reset) can all announce one treasure: flash once.
		if (tick - lastProcTick > 200 && State.saved.alertTreasure) Alerts.flash(procTitle(), "Your tool's passive just went off", Alerts.GREEN);
		lastProcTick = tick;
		State.toolBase = 0;
		State.toolLocal = 0;
	}

	/** Passive name from the last loot chat line ("heavenly offering"), used for the flash title. */
	public static String procName;

	private static String procTitle() {
		String p = procName != null ? procName : State.toolLabel;
		return p == null || p.isBlank() ? "BURIED TREASURE!" : p.toUpperCase(java.util.Locale.ROOT) + "!";
	}

	private static final java.util.Set<String> titlesLogged = new java.util.HashSet<>();

	/** Titles and subtitles: only used to spot the treasure popup. */
	public static void onTitle(String kind, String text) {
		if (!LsContracts.onLightSkies()) return;
		String n = Text.norm(text);
		logShape(kind, n);
		// Server popups only (no chat): log each new shape once so the treasure popup's wording can be checked.
		if (!n.isEmpty() && titlesLogged.size() < 100 && titlesLogged.add(kind + n.replaceAll("\\d", "#")))
			LsContracts.LOG.info("[lscontracts] {}: {}", kind, n);
		Deaths.onBar(text);
		logMoney(kind, n);
		if (n.contains("treasure")) toolProc(true);
	}

	private static void logShape(String kind, String n) {
		// Log each new message shape once (digits masked) so formats can be checked later.
		// Logging turned off: formats are known now, and some bars contain other players' names.
	}

	private static int petBarsLogged;
	private static final java.util.Set<String> moneyShapes = new java.util.HashSet<>();

	/** Bars and popups about credits that aren't the usual block bar: each new wording is logged once, so it can be checked. */
	private static void logMoney(String kind, String n) {
		if (n.contains("☀") && moneyShapes.size() < 100 && moneyShapes.add(n.replaceAll("[\\d,.]+", "#")))
			LsContracts.LOG.info("[lscontracts] money {}: {}", kind, n);
	}

	/** Last tick you broke a block yourself. */
	private static long lastLocalBreakTick = -100_000;

	public static void onActionBar(String text) {
		if (!LsContracts.onLightSkies()) return;
		String n = Text.norm(text);
		logShape("action bar", n);
		Deaths.onBar(text);
		SilentRefresh.onActionBar(n);
		AutoPet.onActionBar(n);
		if (n.contains("treasure")) toolProc(true);
		if (Money.onPetBar(n, System.currentTimeMillis())) { // before the block bar: a pet's "+N XP" isn't a block
			if (petBarsLogged++ < 300) LsContracts.LOG.info("[lscontracts] pet bar: {}", n);
			return;
		}
		java.util.regex.Matcher m = MINE_BAR.matcher(n);
		if (!m.find()) {
			logMoney("action bar", n);
			return;
		}
		lastActionBarTick = tick;
		// Same text again means the bar was only re-sent (the xp total did not move): not a new block.
		if (n.equals(lastBarText)) return;
		lastBarText = n;
		long now = System.currentTimeMillis();
		lastMiningXpAt = now;
		// XP counts for contracts even from AFK mining stations (not for clan pursuits: see xpMined below).
		long xp = Math.max(0, Text.num(m.group(1)));
		State.add(TaskType.XP, xp);
		State.exactSource.put(TaskType.XP, true);
		AfkWatch.onXp(xp);
		BlockState broke = takeRecentBreak();
		// AFK stations send "+XP" without you breaking anything: no block, no tool progress.
		// Keep a short 400ms (8-tick) AoE window after a real non-reverted break so multi-block tools count accurately
		// without bleeding into AFK ticks right after you stop mining.
		boolean mined = broke != null || tick - lastLocalBreakTick <= 8;
		Money.onBar(n, xp, mined, now);
		if (!mined) return;
		AutoBooster.onMine();
		State.xpMined += xp;
		State.add(TaskType.BLOCKS, 1);
		countBlock(broke);
		State.exactSource.put(TaskType.BLOCKS, true);
		if (State.toolGoal > 0) State.toolLocal++;
	}

	// ---------- scoreboard sidebar ("Mob Kills: 15,628", "Kills: 45") ----------
	private static final Map<TaskType, Long> lastBoard = new HashMap<>();

	private static void readSidebar(Minecraft mc) {
		Scoreboard sb = mc.level.getScoreboard();
		Objective obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (obj == null) return;
		boolean sawMobs = false, sawKills = false;
		for (PlayerScoreEntry s : sb.listPlayerScores(obj)) {
			if (s.isHidden()) continue;
			String line = PlayerTeam.formatNameForTeam(sb.getPlayersTeam(s.owner()), s.ownerName()).getString();
			String n = Text.norm(line).replaceFirst("^[^a-z]+", "");
			TaskType t;
			if (n.startsWith("mob kills:")) t = TaskType.MOBS;
			else if (n.startsWith("kills:")) t = TaskType.KILLS;
			else continue;
			String raw = n.substring(n.indexOf(':') + 1).replaceAll("[^0-9.,kmb]", "");
			if (Text.abbreviated(raw)) continue; // rounded value, can't count from it
			long v = Text.num(raw);
			if (v < 0) continue;
			if (t == TaskType.MOBS) sawMobs = true; else sawKills = true;
			Long prev = lastBoard.put(t, v);
			if (prev != null && v > prev && v - prev < 500) {
				State.add(t, v - prev);
				if (t == TaskType.MOBS) AutoBooster.onMobActivity();
			}
			State.exactSource.put(t, true);
		}
		if (!sawMobs) lastBoard.remove(TaskType.MOBS);
		if (!sawKills) lastBoard.remove(TaskType.KILLS);
	}

	// ---------- vanilla XP total (estimate) ----------
	private static int lastXp = -1;

	private static void readXp(Minecraft mc) {
		int xp = mc.player.totalExperience;
		if (!actionBarActive() && lastXp >= 0 && xp > lastXp && xp - lastXp < 1_000_000) State.add(TaskType.XP, xp - lastXp);
		lastXp = xp;
	}

	// ---------- held tool lore ("Progress: 440/2k") ----------
	/** Held tool name + goal, so switching tools isn't mistaken for the counter resetting. */
	private static String lastToolKey;
	private static void readTool(Minecraft mc) {
		ItemStack held = mc.player.getMainHandItem();
		State.toolLabel = null;
		State.toolGoal = -1;
		if (held.isEmpty()) return;
		List<String> lines = MenuReader.lore(held);
		String passive = null;
		for (String raw : lines) {
			String clean = raw.replaceAll("§.", "").trim();
			String n = Text.norm(clean);
			if (n.contains("(passive)") || n.contains("(active)")) {
				passive = clean.replaceAll("\\s*[(\\[].*$", "").replaceAll(":$", "").replaceFirst("^[^A-Za-z]+", "").trim();
			}
			if (n.startsWith("progress:")) {
				long[] f = Text.fraction(n);
				if (f == null) continue;
				String key = held.getHoverName().getString() + "|" + f[1];
				if (f[0] != State.toolProgress) { // server updated the lore: trust it again
					// Same tool, counter went back down: the passive fired (treasure chest etc.).
					if (key.equals(lastToolKey) && State.toolProgress > 0 && f[0] < State.toolProgress) {
						State.toolLabel = passive != null ? passive : held.getHoverName().getString();
						LsContracts.LOG.info("[lscontracts] tool passive fired ({} -> {} of {})", State.toolProgress, f[0], f[1]);
						toolProc(true);
					}
					State.toolLocal = 0;
					State.toolBase = -1;
				}
				lastToolKey = key;
				State.toolProgress = f[0];
				State.toolGoal = f[1];
				State.toolLabel = passive != null ? passive : held.getHoverName().getString();
				return;
			}
		}
	}

	public static void tick(Minecraft mc) {
		tick++;
		if (mc.player == null || mc.level == null) {
			pending.clear();
			lastBoard.clear();
			lastXp = -1;
			return;
		}
		confirmBlocks(mc);
		readTool(mc);
		readXp(mc);
		if (tick % 10 == 0) readSidebar(mc);
	}
}
