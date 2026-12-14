package dev.lscontracts;

import java.util.ArrayDeque;
import java.util.Deque;

/** Blocks and XP per hour over the last 5 minutes (so a break or AFK doesn't drag it down for long). */
public final class MiningRate {
	private MiningRate() {}

	private static final long WINDOW_MS = 5 * 60_000, STEP_MS = 5_000;

	private record Sample(long at, long blocks, long xp) {}

	private static final Deque<Sample> samples = new ArrayDeque<>();

	public static void tick() {
		long now = System.currentTimeMillis();
		Sample last = samples.peekLast();
		if (last != null && now - last.at < STEP_MS) return;
		samples.addLast(new Sample(now, State.sessionBlockTotal, State.counter(TaskType.XP)));
		while (samples.size() > 2 && now - samples.peekFirst().at > WINDOW_MS) samples.pollFirst();
	}

	/** {blocks/h, xp/h}, or null until there's a minute of data. */
	public static long[] perHour() {
		Sample a = samples.peekFirst(), b = samples.peekLast();
		if (a == null || b == null || b.at - a.at < 60_000) return null;
		double h = (b.at - a.at) / 3_600_000.0;
		return new long[] {Math.round((b.blocks - a.blocks) / h), Math.round((b.xp - a.xp) / h)};
	}
}
