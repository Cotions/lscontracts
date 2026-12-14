package dev.lscontracts;

/** One contract or pursuit, as last read from the server menu. */
public class Entry {
	public TaskType type = TaskType.OTHER;
	/** Item name, e.g. "XP Contract" or "Pursuit #3". */
	public String name = "";
	/** Task line, e.g. "Earn 24,100 xp" or "Kill 75 mobs". */
	public String task = "";
	/** Server progress at last sync; -1 when unknown (found via chat, menu not opened yet). */
	public long progress = -1;
	public long goal = -1;
	/** Normalised reward/points text, used to match completion chat lines. */
	public String rewards = "";

	/** Local counter value when progress was synced. Not saved: reset on load. */
	public transient long baseline;
	/** In the clan pursuits list (AFK station XP doesn't count there). */
	public transient boolean pursuit;

	public boolean known() {
		return progress >= 0 && goal > 0;
	}

	/** Server progress plus what we counted locally since the sync, capped at the goal. */
	public long estimate(long counterNow) {
		if (!known()) return -1;
		long d = Math.max(0, counterNow - baseline);
		return Math.min(goal, progress + d);
	}

	public double ratio(long counterNow) {
		return known() ? (double) estimate(counterNow) / goal : 0;
	}
}
