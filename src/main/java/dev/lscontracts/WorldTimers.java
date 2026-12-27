package dev.lscontracts;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Reads the floating boss timer text near boss spawns ("... spawning in 4m 12s").
 * Only looks at entities the game already loaded around you. Read-only.
 */
public final class WorldTimers {
	private WorldTimers() {}

	private record Label(String text, Vec3 pos) {}

	private static final Pattern CLOCK = Pattern.compile("(?:(\\d+):)?(\\d{1,2}):(\\d{2})");
	private static final Pattern UNITS = Pattern.compile("(?:(\\d+)\\s*h\\w*\\s*)?(?:(\\d+)\\s*m\\w*\\s*)?(?:(\\d+)\\s*s\\w*)?");
	private static final double PAIR_DIST_SQ = 16 * 16;
	private static int tick;
	/** Boss-related floating text already written to the log (once each, for checking the format). */
	private static final java.util.Set<String> logged = new java.util.HashSet<>();

	public static void tick(Minecraft mc) {
		if (mc.level == null || mc.player == null || ++tick % 10 != 0) return;
		List<Label> labels = new ArrayList<>();
		for (Entity e : mc.level.entitiesForRendering()) {
			Component c = null;
			if (e instanceof Display.TextDisplay td) c = td.getText();
			else if (e.hasCustomName()) c = e.getCustomName();
			if (c == null) continue;
			String n = Text.norm(c.getString());
			if (n.isEmpty()) continue;
			labels.add(new Label(n, e.position()));
			if (e.distanceToSqr(mc.player) < NEAR_SQ) {
				Bosses.Boss nb = Bosses.find(n);
				if (nb != null) markNear(nb.area);
			}
			// Only boss/spawn lines, never anything else (keeps names out of the log). Digits masked so it logs once.
			if ((n.contains("spawn") || Bosses.find(n) != null) && logged.size() < 50 && logged.add(n.replaceAll("\\d", "#")))
				LsContracts.LOG.info("[lscontracts] world label: {} (z={}, area={})", n, Math.round(e.getZ()), areaForZ(e.getZ()));
		}
		long now = System.currentTimeMillis();
		readBossBars(mc, now);
		for (Label l : labels) {
			int at = spawnWordAt(l.text);
			if (at < 0) continue;
			long left = seconds(l.text.substring(at));
			if (left < 0) continue;
			String spot = spotKey(mc, l.pos);
			recentSpots.put(spot, now);
			if (l.pos.distanceToSqr(mc.player.position()) < ARENA_SQ) {
				arenaLeft = left;
				arenaAt = now;
			}
			if (l.pos.distanceToSqr(mc.player.position()) < NEAR_SQ) {
				String known = State.saved.timerSpots.get(spot);
				markNear(known != null ? known : areaForZ(l.pos.z));
			}
			Bosses.Boss b = Bosses.find(l.text);
			if (b == null) b = nearestBoss(labels, l);
			if (b != null) {
				Bosses.fromWorldTimer(b, left, now);
				continue;
			}
			// The boss areas sit in one world, one after another along Z: the timer's position says whose it is.
			String area = areaForZ(l.pos.z);
			if (area != null) {
				Bosses.fromAreaTimer(area, left, now);
			} else {
				// Don't know whose timer this is yet: show it as "Nearby spawn" until a spawn message tells us.
				nearbyLeft = left;
				nearbyAt = now;
			}
		}
	}

	/**
	 * Boss area from Z in the shared boss world: Overworld < 350 <= Deepmines < 1050 <= Beach < 1950 <= Heaven
	 * < 3100 <= Volcano (~3870) < 4500 <= Frozen (~5200) < 5900 <= a newer boss (area learned from its spawn message, or null).
	 */
	static String areaForZ(double z) {
		if (z < 350) return "Overworld";
		if (z < 1050) return "Deepmines";
		if (z < 1950) return "Beach";
		if (z < 3100) return "Heaven";
		if (z < 4500) return "Volcano";
		if (z < 5900) return "Frozen";
		if (z < 7000) return "Christmas";
		return Bosses.newArea();
	}

	private static final double NEAR_SQ = 80 * 80;
	/** This close to the altar's countdown = in the arena. */
	private static final double ARENA_SQ = 48 * 48;
	/** Countdown of the arena you're in (seconds), and when it was read. */
	static long arenaLeft, arenaAt;
	/** Boss area -> last time its timer, name or boss bar was right by you. */
	private static final java.util.Map<String, Long> nearSeen = new java.util.HashMap<>();

	private static void markNear(String area) {
		if (area != null) nearSeen.put(area.toLowerCase(java.util.Locale.ROOT), System.currentTimeMillis());
	}

	/** You're at this boss area (saw its timer, name or boss bar close by in the last 15 s). */
	public static boolean nearArea(String area) {
		Long t = nearSeen.get(area.toLowerCase(java.util.Locale.ROOT));
		return t != null && System.currentTimeMillis() - t < 15_000;
	}

	private static String lastDimLogged = "";

	/** Each warp is its own world; if the world's id names a boss area (e.g. "...heaven"), use it. */
	static String areaFromDimension(Minecraft mc) {
		String dim = mc.level.dimension().toString().toLowerCase(java.util.Locale.ROOT);
		if (!dim.equals(lastDimLogged)) {
			lastDimLogged = dim;
			LsContracts.LOG.info("[lscontracts] world: {}", dim);
		}
		String best = null;
		for (Bosses.Boss b : Bosses.BOSSES.values()) {
			String a = b.area.toLowerCase(java.util.Locale.ROOT);
			if (dim.contains(a) && (best == null || a.length() > best.length())) best = b.area;
		}
		return best;
	}

	/** Timer spots seen recently (spot -> last seen ms). */
	private static final java.util.Map<String, Long> recentSpots = new java.util.HashMap<>();
	public static long nearbyLeft, nearbyAt;

	private static String spotKey(Minecraft mc, Vec3 p) {
		return mc.level.dimension() + "|" + Math.round(p.x) + "|" + Math.round(p.y) + "|" + Math.round(p.z);
	}

	/** A boss just spawned in this area: timer spots in view right now belong to it. */
	public static void onSpawnMessage(String area) {
		long now = System.currentTimeMillis();
		boolean changed = false;
		for (var e : recentSpots.entrySet()) {
			if (now - e.getValue() < 30_000 && !area.equalsIgnoreCase(State.saved.timerSpots.get(e.getKey()))) {
				State.saved.timerSpots.put(e.getKey(), area);
				changed = true;
			}
		}
		if (changed) {
			nearbyAt = 0;
			State.save();
		}
	}

	/** Boss bars at the top of the screen: health, and proof the boss is up. */
	private static void readBossBars(Minecraft mc, long now) {
		Bosses.HP.clear();
		var events = ((dev.lscontracts.mixin.BossHealthOverlayAccessor) Ui.bossOverlay(mc)).lscontracts$events();
		for (var ev : events.values()) {
			Bosses.Boss b = Bosses.find(Text.norm(ev.getName().getString()));
			if (b == null) continue;
			Bosses.HP.put(b, ev.getProgress());
			markNear(b.area);
			// Bar is up but we missed the spawn line: it's alive. (Skip right after a kill, the bar lingers.)
			if (!b.alive && now - b.since > 10_000) {
				b.alive = true;
				b.nextUp = false;
				b.since = now;
			}
		}
	}

	private static int spawnWordAt(String n) {
		for (String w : new String[] {"spawning in", "spawns in", "spawn in"}) {
			int i = n.indexOf(w);
			if (i >= 0) return i + w.length();
		}
		return -1;
	}

	/** "4:12", "1:04:12", "4m 12s", "12s", "5 minutes"; -1 if none. */
	static long seconds(String s) {
		Matcher m = CLOCK.matcher(s);
		if (m.find()) {
			long h = m.group(1) != null ? Long.parseLong(m.group(1)) : 0;
			return h * 3600 + Long.parseLong(m.group(2)) * 60 + Long.parseLong(m.group(3));
		}
		m = UNITS.matcher(s);
		while (m.find()) {
			if (m.group(1) == null && m.group(2) == null && m.group(3) == null) continue;
			long v = 0;
			if (m.group(1) != null) v += Long.parseLong(m.group(1)) * 3600;
			if (m.group(2) != null) v += Long.parseLong(m.group(2)) * 60;
			if (m.group(3) != null) v += Long.parseLong(m.group(3));
			return v;
		}
		return -1;
	}

	private static Bosses.Boss nearestBoss(List<Label> labels, Label timer) {
		Bosses.Boss best = null;
		double bestD = PAIR_DIST_SQ;
		for (Label l : labels) {
			Bosses.Boss b = Bosses.find(l.text);
			if (b == null) continue;
			double d = l.pos.distanceToSqr(timer.pos);
			if (d <= bestD) {
				bestD = d;
				best = b;
			}
		}
		return best;
	}
}
