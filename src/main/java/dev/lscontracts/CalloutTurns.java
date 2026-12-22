package dev.lscontracts;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Decides who in the clan sends a boss callout, so several people with the mod don't all send it.
 * There is no connection between them: everyone just watches clan chat.
 *  - Whoever sent the last callout goes first, right at 60 seconds.
 *  - Everyone else waits a few random seconds more, and stays quiet if a callout shows up meanwhile.
 *  - If two still cross, the second one is hidden.
 * No game classes, so it can be tested alone.
 */
final class CalloutTurns {
	/** Call out between these many seconds before the spawn. The lower limit leaves time for the waits below. */
	static final int LEAD_SEC = 60, LATEST_SEC = 40;
	/** One callout per area in this time (the fastest boss takes 2 minutes to come back). */
	static final long SAME_SPAWN_MS = 90_000;
	private static final int WAIT_MIN_MS = 3000, WAIT_RANDOM_MS = 12_000;

	private final Random random;
	/** Area -> when its last callout appeared in clan chat / when we sent one / when we plan to. */
	private final Map<String, Long> seen = new HashMap<>(), sent = new HashMap<>(), planned = new HashMap<>(), checked = new HashMap<>();
	/** Who sent the last callout ("" = nobody yet). */
	private String leader = "";

	CalloutTurns(Random random) {
		this.random = random;
	}

	private static boolean recent(Long at, long now) {
		return at != null && now - at < SAME_SPAWN_MS;
	}

	/** Called often while a boss timer runs. True = send the callout now. */
	boolean due(String area, long leftSec, String me, long now) {
		if (leftSec > LEAD_SEC || leftSec < LATEST_SEC || recent(seen.get(area), now) || recent(sent.get(area), now)) {
			planned.remove(area);
			return false;
		}
		Long at = planned.get(area);
		if (at == null) {
			at = leader.equalsIgnoreCase(me) ? now : now + WAIT_MIN_MS + random.nextInt(WAIT_RANDOM_MS);
			planned.put(area, at);
		}
		if (now < at) return false;
		planned.remove(area);
		sent.put(area, now);
		return true;
	}

	/** A callout appeared in clan chat. False = this spawn was already called out, hide it. */
	boolean heard(String area, String who, long now) {
		planned.remove(area);
		if (recent(seen.get(area), now)) return false;
		seen.put(area, now);
		leader = who;
		return true;
	}

	/** Our callout for this area never showed up in clan chat (no clan, muted...). True once per callout. */
	boolean lost(String area, long now) {
		Long s = sent.get(area), h = seen.get(area);
		if (s == null || now - s <= 10_000 || s.equals(checked.get(area))) return false;
		checked.put(area, s);
		return h == null || h < s - SAME_SPAWN_MS;
	}

	void reset() {
		seen.clear();
		sent.clear();
		planned.clear();
		checked.clear();
		leader = "";
	}
}
