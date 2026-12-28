package dev.lscontracts;

import com.google.gson.Gson;
import dev.lscontracts.mixin.BossHealthOverlayAccessor;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/**
 * Integrated Auto Pet (replaces the standalone lsautopet mod, off by default for new users).
 *
 * Automatically disables itself if the standalone "lsautopet" mod is also installed so the two never conflict.
 * Swaps to your boss pet 30s before a boss spawns (or when a boss bar appears), swaps back to your normal pet
 * after the kill or when mining, and optionally swaps to an AFK pet when idle.
 */
public final class AutoPet {
	private AutoPet() {}

	private static final String[] BUILTIN_BOSSES = {
		"witch queen", "black widow", "sunken admiral", "archangel michael", "archangel lucifer",
		"fire dragon", "glacial golem", "krampus"
	};
	private static final Pattern SLAIN = Pattern.compile("^(.+?) has been slain!");
	private static final Pattern COMBAT = Pattern.compile("^combat! (\\d+) second");
	private static final Pattern COUNTDOWN = Pattern.compile("spawning in:?\\s*(?:(\\d+)h)?\\s*(?:(\\d+)m)?\\s*(?:(\\d+)s)?");

	private static final double ARENA_BLOCKS = 48;
	private static final int EARLY_SEC = 30;
	private static final int SCAN_TICKS = 5;
	private static final long COMBAT_MS = 12_000;

	private static final AutoPetFight fight = new AutoPetFight();
	private static final AutoPetAfk afk = new AutoPetAfk();

	private static String before = "";
	private static Screen inputScreen;
	private static double mouseX, mouseY;
	private static boolean wasFocused;

	private static long combatUntil;
	private static boolean sidebarCombat;
	private static int sidebarTick;
	private static int scanTick;
	private static boolean spawnSoon;
	private static boolean recheck;

	// Queued swap waiting for combat/screen/cooldown to clear, then handed off to PetSwap.autoSwapTo().
	private static String pendingTarget;
	private static String pendingWhy;
	private static long pendingAt;
	private static long retryAt;
	private static int tries;
	private static boolean waitingResult;

	/** True when the old standalone lsautopet mod is loaded alongside lscontracts. */
	public static boolean standaloneLoaded() {
		return FabricLoader.getInstance().isModLoaded("lsautopet");
	}

	/** Legacy lsautopet.json shape for one-time migration. */
	private static final class LegacyConfig {
		boolean enabled;
		String bossPet = "";
		String normalPet = "";
		List<String> known;
		String current = "";
		String afkPet = "";
		int afkMinutes = 2;
		String afkOwed = "";
	}

	public static void init() {
		if (!State.saved.autoPetMigrated) {
			migrateFromStandalone();
		}
		afk.owed = State.saved.autoPetAfkOwed;
	}

	private static void migrateFromStandalone() {
		State.saved.autoPetMigrated = true;
		Path legacy = FabricLoader.getInstance().getConfigDir().resolve("lsautopet.json");
		if (!Files.exists(legacy)) {
			State.save();
			return;
		}
		try (Reader r = Files.newBufferedReader(legacy)) {
			LegacyConfig c = new Gson().fromJson(r, LegacyConfig.class);
			if (c != null) {
				State.saved.autoPet = c.enabled;
				if (c.bossPet != null && !c.bossPet.isEmpty()) State.saved.autoPetBoss = c.bossPet;
				if (c.normalPet != null) State.saved.autoPetNormal = c.normalPet;
				if (c.afkPet != null) State.saved.autoPetAfk = c.afkPet;
				if (c.afkMinutes > 0) State.saved.autoPetAfkMinutes = c.afkMinutes;
				if (c.afkOwed != null) State.saved.autoPetAfkOwed = c.afkOwed;
				if (c.known != null) {
					for (String p : c.known) {
						if (PetSwap.isValidPetKey(p) && !State.saved.knownPets.contains(p)) State.saved.knownPets.add(p);
					}
				}
				if (State.saved.petName.isEmpty() && c.current != null && !c.current.isEmpty()) {
					State.saved.petName = c.current;
					State.saved.petEquipped = true;
				}
				LsContracts.LOG.info("[lscontracts] imported Auto Pet settings from lsautopet.json (enabled={}, boss={}, normal={}, afk={})",
						State.saved.autoPet, State.saved.autoPetBoss, State.saved.autoPetNormal, State.saved.autoPetAfk);
			}
		} catch (Exception e) {
			LsContracts.LOG.warn("[lscontracts] could not read lsautopet.json for migration: {}", e.toString());
		}
		State.save();
	}

	public static void onAttack() {
		if (standaloneLoaded() || !LsContracts.onLightSkies()) return;
		combatUntil = Math.max(combatUntil, System.currentTimeMillis() + COMBAT_MS);
	}

	public static void onActionBar(String n) {
		if (standaloneLoaded()) return;
		Matcher m = COMBAT.matcher(n);
		if (m.find()) combatUntil = System.currentTimeMillis() + Math.min(Integer.parseInt(m.group(1)), 30) * 1000L + 500;
		else if (n.startsWith("combat!") && n.contains("safely log out")) combatUntil = 0;
	}

	public static void onChat(String n) {
		if (standaloneLoaded()) return;
		long now = System.currentTimeMillis();
		if (n.contains("you can't use commands in combat")) {
			combatUntil = Math.max(combatUntil, now + COMBAT_MS);
			return;
		}
		// If player manually equipped another pet while a non-boss swap was queued, respect player's choice.
		if (n.startsWith("[lightskies] • you equipped ") && pendingTarget != null && !waitingResult
				&& !pendingTarget.equals(State.saved.autoPetBoss)
				&& !State.saved.petName.equals(State.saved.autoPetBoss)
				&& !State.saved.petName.equals(State.saved.autoPetAfk)
				&& !State.saved.petName.equals(pendingTarget)) {
			stopSwap();
		}
		for (String line : n.split("\n")) {
			Matcher s = SLAIN.matcher(line.trim());
			if (s.find()) {
				String b = boss(s.group(1));
				if (b != null) fight.onSlain(b, now);
			}
		}
	}

	/** Called when the user triggers a manual pet swap via R / PetSwapScreen: cancels any queued auto swap. */
	public static void onManualSwap() {
		stopSwap();
	}

	/** Called by PetSwap when an auto-initiated swap finishes. */
	public static void onSwapFinished(boolean ok, String why) {
		if (!waitingResult) return;
		waitingResult = false;
		if (ok) {
			LsContracts.LOG.info("[lscontracts] AutoPet: {} is on", pendingTarget);
			stopSwap();
			return;
		}
		long now = System.currentTimeMillis();
		if (why != null && why.contains("combat")) {
			combatUntil = Math.max(combatUntil, now + COMBAT_MS);
			if (pendingTarget != null && pendingTarget.equals(State.saved.autoPetBoss)) {
				LsContracts.LOG.info("[lscontracts] AutoPet: in combat during boss fight, skipping boss pet swap");
				stopSwap();
			} else {
				// Wait for combat to clear before swapping back (doesn't burn a retry).
				tries = Math.max(0, tries - 1);
				pendingAt = now;
				retryAt = now + 1_000;
			}
			return;
		}
		if (why != null && why.contains("wasn't found")) {
			LsContracts.say("Auto Pet: " + PetSwap.nice(pendingTarget) + " wasn't found in /pets.");
			stopSwap();
			return;
		}
		if (tries >= 3) {
			LsContracts.say("Auto Pet couldn't swap to " + PetSwap.nice(pendingTarget) + ": " + why + ".");
			stopSwap();
			return;
		}
		pendingAt = now;
		retryAt = now + 4_000;
	}

	public static void onJoin() {
		fight.onJoin();
		afk.onJoin();
		combatUntil = 0;
		recheck = spawnSoon = sidebarCombat = false;
		stopSwap();
	}

	// ---------------------------------------------------------------- tick

	public static void tick(Minecraft mc) {
		if (standaloneLoaded() || mc.player == null || mc.level == null) return;
		long now = System.currentTimeMillis();
		if (mc.player.hurtTime > 0) combatUntil = Math.max(combatUntil, now + COMBAT_MS);
		if (++sidebarTick % 5 == 0) readSidebarCombat(mc);

		if (input(mc)) afk.onInput(now);
		State.Saved s = State.saved;
		long afkMs = Math.max(1, s.autoPetAfkMinutes) * 60_000L;
		String current = s.petEquipped ? s.petName : "";

		if (!s.autoPet || s.autoPetBoss.isEmpty()) {
			fight.stop();
		} else {
			switch (fight.tick(now, bossBars(mc), mining(mc), spawnSoon(mc))) {
				case BOSS_PET -> {
					boolean afkSwapped = !afk.owed.isEmpty() && !afk.owed.equals(s.autoPetBoss);
					if (afkSwapped) before = afk.owed;
					if (current.equals(s.autoPetBoss)) {
						if (pendingTarget != null && !pendingTarget.equals(s.autoPetBoss)) {
							if (waitingResult) recheck = true;
							else stopSwap();
						}
					} else if (pendingTarget == null || !pendingTarget.equals(s.autoPetBoss)) {
						if (sidebarCombat || now < combatUntil || mc.player.hurtTime > 0) {
							LsContracts.LOG.info("[lscontracts] AutoPet: already in combat, skipping boss pet swap");
						} else {
							if (!afkSwapped) before = current;
							queue(s.autoPetBoss, spawnSoon ? "boss about to spawn" : "boss nearby");
						}
					}
				}
				case NORMAL_PET -> {
					String back = !s.autoPetNormal.isEmpty() ? s.autoPetNormal : before;
					if (!s.autoPetAfk.isEmpty() && !back.isEmpty() && afk.away(now, afkMs)) {
						afk.afterFight(back);
						back = s.autoPetAfk;
					}
					if (!back.isEmpty() && !back.equals(current)) queue(back, "fight over");
					else if (pendingTarget != null && pendingTarget.equals(s.autoPetBoss)) stopSwap();
				}
				case NONE -> {}
			}
		}

		if (recheck && pendingTarget == null) {
			recheck = false;
			if (fight.near() && !current.equals(s.autoPetBoss) && !s.autoPetBoss.isEmpty()) {
				queue(s.autoPetBoss, "another boss nearby");
			}
		}

		if (s.autoPet) tickAfk(now, afkMs, current);
		else if (pendingTarget != null && !waitingResult) stopSwap();

		if (pendingTarget != null && !waitingResult) {
			runSwap(mc, now, current);
		}
	}

	private static void tickAfk(long now, long afkMs, String current) {
		State.Saved s = State.saved;
		if (afk.restoring() && pendingTarget != null && pendingTarget.equals(s.autoPetAfk) && !waitingResult && !fight.near()) {
			stopSwap();
		}
		String putBack = current;
		if (fight.active && current.equals(s.autoPetBoss)) {
			if (!s.autoPetNormal.isEmpty()) putBack = s.autoPetNormal;
			else if (!before.isEmpty()) putBack = before;
		}
		if (putBack.isEmpty()) putBack = s.autoPetNormal;
		String pet = afk.tick(now, afkMs, s.autoPetAfk, current, putBack, pendingTarget != null, fight.near());
		if (pet != null) queue(pet, pet.equals(s.autoPetAfk) ? "you're AFK" : "back from AFK");
		if (!afk.owed.equals(s.autoPetAfkOwed)) {
			s.autoPetAfkOwed = afk.owed;
			State.save();
		}
	}

	private static void queue(String pet, String why) {
		if (pet == null || pet.isEmpty()) return;
		pendingTarget = pet;
		pendingWhy = why;
		pendingAt = System.currentTimeMillis();
		retryAt = 0;
		tries = 0;
		waitingResult = false;
		LsContracts.LOG.info("[lscontracts] AutoPet: swapping to {} ({})", pet, why);
	}

	private static void stopSwap() {
		pendingTarget = null;
		pendingWhy = null;
		waitingResult = false;
	}

	private static void runSwap(Minecraft mc, long now, String current) {
		if (pendingTarget.equals(current)) {
			stopSwap();
			return;
		}
		boolean away = fight.active && !fight.near() && pendingTarget.equals(State.saved.autoPetBoss);
		if (!mc.player.isAlive() || sidebarCombat || now < combatUntil || mc.player.hurtTime > 0 || away) {
			pendingAt = now;
			return;
		}
		if (now - pendingAt > 30_000 && !pendingTarget.equals(State.saved.autoPetAfk)) {
			LsContracts.say("Auto Pet couldn't swap to " + PetSwap.nice(pendingTarget) + ": menu was open.");
			stopSwap();
			return;
		}
		if (Ui.screen(mc) instanceof AbstractContainerScreen<?> || now < retryAt) return;
		if (PetSwap.busy() || AutoBooster.busy() || SilentRefresh.busy() != null) return;
		tries++;
		waitingResult = true;
		PetSwap.autoSwapTo(pendingTarget);
	}

	// ---------------------------------------------------------------- sensors

	private static boolean input(Minecraft mc) {
		boolean focused = mc.isWindowActive();
		Screen screen = Ui.screen(mc);
		double x = mc.mouseHandler.getScaledXPos(mc.getWindow());
		double y = mc.mouseHandler.getScaledYPos(mc.getWindow());
		boolean moved = focused && wasFocused && screen == inputScreen && (x != mouseX || y != mouseY);
		wasFocused = focused;
		inputScreen = screen;
		mouseX = x;
		mouseY = y;
		var o = mc.options;
		return moved || o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown()
				|| o.keyJump.isDown() || o.keyShift.isDown() || o.keyAttack.isDown() || o.keyUse.isDown();
	}

	private static List<AutoPetFight.Bar> bossBars(Minecraft mc) {
		List<AutoPetFight.Bar> bars = new ArrayList<>();
		var overlay = Ui.bossOverlay(mc);
		if (!(overlay instanceof BossHealthOverlayAccessor acc)) return bars;
		acc.lscontracts$events().forEach((id, ev) -> {
			String boss = boss(Text.norm(ev.getName().getString()));
			if (boss != null) bars.add(new AutoPetFight.Bar(id, boss, ev.getProgress()));
		});
		return bars;
	}

	private static boolean spawnSoon(Minecraft mc) {
		if (++scanTick % SCAN_TICKS != 0) return spawnSoon;
		boolean soon = false;
		for (Entity e : mc.level.entitiesForRendering()) {
			if (!(e instanceof Display.TextDisplay text) || e.distanceToSqr(mc.player) > ARENA_BLOCKS * ARENA_BLOCKS) continue;
			int left = countdown(Text.norm(text.getText().getString()));
			if (left < 0 || left > EARLY_SEC) continue;
			soon = true;
			break;
		}
		return spawnSoon = soon;
	}

	private static int countdown(String n) {
		Matcher m = COUNTDOWN.matcher(n);
		if (!m.find() || m.group(1) == null && m.group(2) == null && m.group(3) == null) return -1;
		int h = m.group(1) == null ? 0 : Integer.parseInt(m.group(1));
		int min = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
		int sec = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
		return h * 3600 + min * 60 + sec;
	}

	private static void readSidebarCombat(Minecraft mc) {
		boolean found = false;
		Scoreboard sb = mc.level.getScoreboard();
		Objective obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (obj != null) {
			for (PlayerScoreEntry s : sb.listPlayerScores(obj)) {
				if (s.isHidden()) continue;
				String line = Text.norm(PlayerTeam.formatNameForTeam(sb.getPlayersTeam(s.owner()), s.ownerName()).getString());
				if (inCombatLine(line)) {
					found = true;
					break;
				}
			}
		}
		boolean was = sidebarCombat;
		sidebarCombat = found;
		if (was && !sidebarCombat) combatUntil = 0;
	}

	private static boolean inCombatLine(String n) {
		if (!n.contains("combat") || n.contains("not in combat") || n.contains("out of combat")) return false;
		String rest = n.substring(n.indexOf("combat") + 6).trim();
		if (rest.isEmpty()) return n.matches(".*\\bin combat");
		String value = rest.replaceFirst("^[\\s:=|»>-]*", "").trim();
		if (value.isEmpty()) return false;
		if (value.matches("none|no|off|false|safe|-+|x|✘|✖|❌")) return false;
		return !value.matches("0+(\\.0+)?\\s*[a-z]*");
	}

	private static boolean mining(Minecraft mc) {
		return Ui.screen(mc) == null && mc.player.isAlive() && mc.options.keyAttack.isDown()
				&& mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK;
	}

	private static String boss(String n) {
		for (String b : BUILTIN_BOSSES) if (n.contains(b)) return b;
		for (String b : State.saved.extraBosses.keySet()) {
			if (b != null && !b.isEmpty() && n.contains(b.toLowerCase(java.util.Locale.ROOT))) return b.toLowerCase(java.util.Locale.ROOT);
		}
		return null;
	}
}
