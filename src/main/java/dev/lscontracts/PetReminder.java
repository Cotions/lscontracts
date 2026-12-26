package dev.lscontracts;

import java.util.Locale;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/**
 * Tells you to put your boss pet on when a boss is about to spawn where you are (or is already up),
 * and to put your other pet back after the kill. Also tells you when you start mining with a pet that does
 * nothing for mining. Only a flash and a chat line: you do the swap yourself.
 */
public final class PetReminder {
	private PetReminder() {}

	/** Early enough to swap: once the boss hits you the server refuses /pets. */
	private static final int LEAD_SEC = 30;
	/** The altar's countdown can stay on screen for a moment after a kill. */
	private static final long AFTER_KILL_QUIET_MS = 20_000;
	/** Halo's extra loot roll is counted by then. */
	private static final long AFTER_KILL_MS = 5_000;
	/** Away from the boss this long = the next one gets new reminders. */
	private static final long NEW_FIGHT_MS = 30_000;
	/** You left the boss alive: this many blocks mined means you're back to mining. */
	private static final int MINED_BLOCKS = 5;
	/** With LS Auto Pet installed, only speak up if it hasn't swapped by then. */
	private static final long AUTO_PET_MS = FabricLoader.getInstance().isModLoaded("lsautopet") ? 6_000 : 0;

	/** Value of State.miningPet: any pet that helps while mining is fine. */
	static final String ANY = "any";
	/** Pets that only help in fights (or never). Pets not listed here are never complained about in ANY mode. */
	private static final Set<String> NOT_MINING = Set.of("bounty", "plunder", "tidecaller", "cherub", "scholar", "gatekeeper",
			"halo", "seraph", "brute", "magma", "fireburst", "ember drake", "glacier", "icicle", "frostbite", "frost sprite",
			"rift", "shulker", "enderman", "monkey");
	/** Pets that do something per block mined: the ones worth suggesting. */
	private static final Set<String> MINING = Set.of("miner", "sage", "banker", "keyfinder", "blast", "excavator", "relic", "scribe",
			"nest", "mole", "pearl", "riptide", "forge", "yeti", "endermite", "void warden");
	/** This many blocks without a long pause = you're mining, not just clearing a block. */
	private static final int START_BLOCKS = 10;
	private static final long MINING_PAUSE_MS = 10_000;
	/** Not mining for this long = starting again reminds again. */
	private static final long NEW_MINING_MS = 180_000;
	/** Already on the boss pet this close to the spawn: you're waiting for the boss. */
	private static final int BOSS_WAIT_SEC = 120;

	private static int tick;
	private static boolean warnedMining;
	private static long blocksSeen, minedInRow, lastMinedAt, wrongMiningSince;
	private static boolean warnedSoon, warnedLive;
	private static long nearAt, wrongSince, killedAt;
	/** When to say "put your other pet back" (0 = not waiting to). */
	private static long backAt;
	/** The boss you're at, until it dies. */
	private static Bosses.Boss fought;
	private static long blocksAtNear;

	static void onJoin() {
		warnedSoon = warnedLive = false;
		nearAt = wrongSince = killedAt = backAt = 0;
		fought = null;
		warnedMining = false;
		blocksSeen = State.sessionBlockTotal;
		minedInRow = lastMinedAt = wrongMiningSince = 0;
	}

	/** You put a pet on: remember which one the boss pet replaced, and your last mining pet. */
	static void onEquip(String before, String now) {
		String old = PetSwap.petKey(before), pet = PetSwap.petKey(now);
		warnedMining = false;
		minedInRow = wrongMiningSince = 0; // you may have swapped for a fight: only remind if you keep mining
		if (MINING.contains(shortName(old))) State.saved.lastMiningPet = old; // saved by the caller
		if (MINING.contains(shortName(pet))) State.saved.lastMiningPet = pet;
		if (!pet.equals(State.saved.bossPet) || old.isEmpty() || old.equals(pet)) return;
		State.saved.petBeforeBoss = old;
	}

	/** "halo pet" -> "halo" (a few pets have no "pet" in their name). */
	private static String shortName(String key) {
		return key.endsWith(" pet") ? key.substring(0, key.length() - 4) : key;
	}

	private static boolean wearing(String pet) {
		return State.saved.petEquipped && PetSwap.petKey(State.saved.petName).equals(pet);
	}

	static void tick(Minecraft mc) {
		if (++tick % 5 != 0 || mc.player == null) return;
		long now = System.currentTimeMillis();
		countMining(now);
		State.Saved s = State.saved;
		if (s.bossPet.isEmpty() || !s.knownPets.contains(s.bossPet)) nearAt = 0;
		else if (tickBoss(s, now)) return;
		remindMining(s, now);
	}

	/** True while a boss is up or about to spawn here (no mining reminder then). */
	private static boolean tickBoss(State.Saved s, long now) {

		Bosses.Boss live = null;
		for (var e : Bosses.HP.entrySet()) if (e.getKey().alive && e.getValue() > 0.001f) live = e.getKey();
		boolean soon = live == null && now - WorldTimers.arenaAt < 1_500 && WorldTimers.arenaLeft <= LEAD_SEC
				&& now - killedAt > AFTER_KILL_QUIET_MS;

		if (live != null || soon) {
			if (now - nearAt > NEW_FIGHT_MS) warnedSoon = warnedLive = false;
			nearAt = now;
			blocksAtNear = State.sessionBlockTotal;
			backAt = 0;
			if (live != null) fought = live;
			remindBoss(live, now);
			return true;
		}
		wrongSince = 0;

		if (fought != null && !fought.alive && !Bosses.HP.containsKey(fought)) {
			fought = null;
			killedAt = now;
			backAt = now + AFTER_KILL_MS;
		} else if (fought != null && now - nearAt > 4_000 && State.sessionBlockTotal - blocksAtNear >= MINED_BLOCKS) {
			fought = null;
			backAt = now;
		}
		if (backAt > 0 && now >= backAt + AUTO_PET_MS && !SilentRefresh.inCombat() && !PetSwap.busy()) {
			backAt = 0;
			if (s.petBackReminder && wearing(s.bossPet) && !s.petBeforeBoss.isEmpty()) {
				say("Put " + PetSwap.nice(s.petBeforeBoss) + " back on", "Boss fight over", Alerts.GREEN);
				warnedMining = true; // same thing: don't say it twice
			}
		}
		return false;
	}

	/** Counts server-confirmed blocks, so clicking around in a protected area isn't mining. */
	private static void countMining(long now) {
		long total = State.sessionBlockTotal, mined = total - blocksSeen;
		blocksSeen = total;
		if (mined <= 0) return;
		if (now - lastMinedAt > NEW_MINING_MS) warnedMining = false;
		if (now - lastMinedAt > MINING_PAUSE_MS) {
			minedInRow = 0;
			wrongMiningSince = 0;
		}
		minedInRow += mined;
		lastMinedAt = now;
	}

	private static void remindMining(State.Saved s, long now) {
		if (s.miningPet.isEmpty() || warnedMining || minedInRow < START_BLOCKS || now - lastMinedAt > MINING_PAUSE_MS) return;
		String on = s.petEquipped ? PetSwap.petKey(s.petName) : "";
		boolean wrong;
		if (s.petEquipped && on.isEmpty()) wrong = false; // never saw which pet you have on
		else if (s.miningPet.equals(ANY)) wrong = !s.knownPets.isEmpty() && (on.isEmpty() || NOT_MINING.contains(shortName(on)));
		else wrong = s.knownPets.contains(s.miningPet) && !on.equals(s.miningPet);
		if (!wrong) {
			wrongMiningSince = 0;
			return;
		}
		boolean waitingForBoss = !on.isEmpty() && on.equals(s.bossPet) && now - WorldTimers.arenaAt < 1_500 && WorldTimers.arenaLeft <= BOSS_WAIT_SEC;
		// In combat the server refuses /pets. Right after a boss, the swap back reminder goes first.
		if (waitingForBoss || backAt > 0 || now - nearAt < MINING_PAUSE_MS || SilentRefresh.inCombat() || PetSwap.busy()) return;
		if (wrongMiningSince == 0) wrongMiningSince = now;
		if (now - wrongMiningSince < AUTO_PET_MS) return;
		warnedMining = true;
		String pet = s.miningPet.equals(ANY) ? s.lastMiningPet : s.miningPet;
		say("Put on " + (pet.isEmpty() ? "a mining pet" : PetSwap.nice(pet)),
				on.isEmpty() ? "You're mining with no pet" : "You're mining with " + PetSwap.nice(on), Alerts.GREEN);
	}

	private static void remindBoss(Bosses.Boss live, long now) {
		// In combat the server refuses /pets: wait until you can actually swap.
		if (wearing(State.saved.bossPet) || SilentRefresh.inCombat() || PetSwap.busy()) {
			wrongSince = 0;
			return;
		}
		if (wrongSince == 0) wrongSince = now;
		if (now - wrongSince < AUTO_PET_MS || (live != null ? warnedLive : warnedSoon)) return;
		warnedSoon = true;
		if (live != null) warnedLive = true;
		say("Put on " + PetSwap.nice(State.saved.bossPet), live != null ? live.name + " is up" : "Boss in " + WorldTimers.arenaLeft + "s", Alerts.GOLD);
	}

	static void test() {
		String pet = State.saved.bossPet;
		say("Put on " + (pet.isEmpty() ? "your boss pet" : PetSwap.nice(pet)), "Boss in 30s", Alerts.GOLD);
	}

	private static void say(String what, String why, int color) {
		String how = LsContracts.petsKey();
		Alerts.flash(what, why + " - " + how, color);
		LsContracts.say(what + "! " + why + ", " + how.toLowerCase(Locale.ROOT).charAt(0) + how.substring(1) + ".");
	}
}
