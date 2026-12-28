package dev.lscontracts;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Decides when the boss pet goes on and when the normal pet comes back.
 * The boss pet goes on while you wait in the arena just before the spawn (once you're hit, the server refuses /pets),
 * or when a boss bar shows up if you got there later.
 * The normal pet comes back only when the boss is known dead and no other boss is up, or when you're clearly mining.
 * Dying, or the bar going away because you left, changes nothing.
 */
final class AutoPetFight {
	enum Action { NONE, BOSS_PET, NORMAL_PET }

	/** One boss bar on screen. boss = its built-in or learned name. */
	record Bar(UUID id, String boss, float progress) {}

	static final long GONE_MS = 4_000;
	static final long AFTER_KILL_MS = 5_000;
	static final long LINGER_MS = 20_000;
	static final long SETTLE_MS = 1_500;
	static final long MINING_MS = 3_000;
	private static final long MINING_PAUSE_MS = 2_000;
	static final long AFTER_KILL_WAIT_MS = 20_000;

	private static final class Dead {
		final long at;
		float progress;

		Dead(long at, float progress) {
			this.at = at;
			this.progress = progress;
		}
	}

	boolean active;
	private boolean near;
	private boolean early;
	private long lastKill;
	private long lastBar, killedAt, lastMining, lastTick, mined;
	private final Set<String> seen = new HashSet<>();
	private final Map<UUID, Dead> dead = new HashMap<>();
	private List<Bar> bars = List.of();

	boolean near() {
		return near;
	}

	void onSlain(String boss, long now) {
		if (!active || !seen.contains(boss)) return;
		killedAt = lastKill = now;
		Bar low = null;
		for (Bar b : bars) {
			if (b.boss().equals(boss) && !dead.containsKey(b.id()) && (low == null || b.progress() < low.progress())) low = b;
		}
		if (low != null) dead.put(low.id(), new Dead(now, low.progress()));
	}

	Action tick(long now, List<Bar> nowBars, boolean mining, boolean spawnSoon) {
		bars = nowBars;
		boolean live = false;
		for (Bar b : bars) {
			if (!isDead(b, now)) {
				live = true;
				seen.add(b.boss());
			}
		}
		dead.keySet().removeIf(id -> bars.stream().noneMatch(b -> b.id().equals(id)));
		boolean waiting = spawnSoon && !live && (lastKill == 0 || now - lastKill > AFTER_KILL_WAIT_MS);
		if (live || waiting) lastBar = now;

		if (mining) {
			if (now - lastMining > MINING_PAUSE_MS) mined = 0;
			else mined += Math.min(now - lastTick, 200);
			lastMining = now;
		}
		lastTick = now;

		boolean wasNear = near;
		near = live || waiting || lastBar > 0 && now - lastBar < GONE_MS;
		if (near && !wasNear) {
			active = true;
			early = waiting;
			killedAt = 0;
			return Action.BOSS_PET;
		}
		if (live && early) {
			early = false;
			return Action.BOSS_PET;
		}
		if (near) mined = 0;
		if (live && now - killedAt >= SETTLE_MS) killedAt = 0;
		if (!active || live) return Action.NONE;
		boolean bossDead = killedAt > 0 && now - killedAt >= AFTER_KILL_MS;
		boolean isMining = !near && now - lastMining < 500 && mined >= MINING_MS;
		if (!bossDead && !isMining) return Action.NONE;
		stop();
		return Action.NORMAL_PET;
	}

	private boolean isDead(Bar b, long now) {
		Dead d = dead.get(b.id());
		if (d == null) return false;
		if (now - d.at < SETTLE_MS) {
			d.progress = b.progress();
			return true;
		}
		if (now - d.at < LINGER_MS && (b.progress() <= 0.001f || Math.abs(b.progress() - d.progress) < 0.001f)) return true;
		dead.remove(b.id());
		return false;
	}

	void stop() {
		active = near = early = false;
		lastBar = killedAt = mined = 0;
		seen.clear();
	}

	void onJoin() {
		near = early = false;
		lastBar = mined = 0;
		dead.clear();
		bars = List.of();
	}
}
