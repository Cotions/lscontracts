package dev.lscontracts;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;

/**
 * Warps you to a boss a few seconds before it spawns (only bosses you turned on, off by default).
 * Waits while a menu or chat is open, while you're in combat, or while you're fighting another boss.
 * Skips it if you're already at that boss. Sends one command, the same one you'd type.
 */
public final class AutoWarp {
	private AutoWarp() {}

	/** Boss -> the timer ("since") already handled, so each spawn warps at most once. */
	private static final Map<Bosses.Boss, Long> handled = new HashMap<>();
	private static final Map<String, Long> lastWarp = new HashMap<>();
	private static Bosses.Boss pending;
	private static long pendingSince;

	/** Same commands the server uses: the first three bosses have their own worlds. */
	public static String command(String area) {
		String a = area.trim().toLowerCase(Locale.ROOT);
		return switch (a) {
			case "overworld", "deepmines", "beach" -> "dim " + a;
			default -> "warp " + a.split("\\s+")[0];
		};
	}

	public static boolean on(String area) {
		for (String a : State.saved.autoWarpAreas) if (a.equalsIgnoreCase(area)) return true;
		return false;
	}

	public static void toggle(String area) {
		if (on(area)) State.saved.autoWarpAreas.removeIf(a -> a.equalsIgnoreCase(area));
		else State.saved.autoWarpAreas.add(area);
		State.save();
	}

	public static void tick(Minecraft mc) {
		if (State.saved.autoWarpAreas.isEmpty() || mc.player == null) {
			pending = null;
			return;
		}
		long now = System.currentTimeMillis();
		if (pending == null) pickDue(now);
		if (pending == null) return;
		if (now - pendingSince > 90_000 || !on(pending.area)) {
			pending = null;
			return;
		}
		if (WorldTimers.nearArea(pending.area)) {
			pending = null; // already there
			return;
		}
		boolean free = Ui.screen(mc) == null && mc.player.isAlive() && !SilentRefresh.inCombat()
				&& SilentRefresh.busy() == null && !fightingAnother(pending);
		if (!free) return;
		String name = pending.whichUnknown && pending.partner != null ? "Archangel" : pending.name;
		Alerts.flash("Warping to " + name, "/" + command(pending.area), Alerts.PURPLE);
		CommandGate.send(command(pending.area));
		lastWarp.put(pending.area.toLowerCase(Locale.ROOT), now);
		pending = null;
	}

	private static void pickDue(long now) {
		int lead = Math.max(0, State.saved.autoWarpLeadSec);
		for (Bosses.Boss b : Bosses.BOSSES.values()) {
			if (!on(b.area) || b.since <= 0 || !Bosses.showRow(b)) continue;
			long left = b.respawnSec - (now - b.since) / 1000;
			boolean due = b.alive
					? now - b.since < 60_000 // just spawned (missed the countdown)
					: left <= lead && left > -30; // an old, overdue timer is a guess: leave it
			if (!due) continue;
			Long h = handled.get(b);
			if (h != null && h == b.since) continue;
			handled.put(b, b.since);
			Long last = lastWarp.get(b.area.toLowerCase(Locale.ROOT));
			if (last != null && now - last < 120_000) continue; // warped here for this spawn already
			if (WorldTimers.nearArea(b.area)) continue;
			pending = b;
			pendingSince = now;
			return;
		}
	}

	/** Another boss is up and you're at it: don't pull you away mid-fight. */
	private static boolean fightingAnother(Bosses.Boss target) {
		for (Bosses.Boss o : Bosses.BOSSES.values()) {
			if (o.alive && !o.area.equalsIgnoreCase(target.area) && WorldTimers.nearArea(o.area)) return true;
		}
		return false;
	}
}
