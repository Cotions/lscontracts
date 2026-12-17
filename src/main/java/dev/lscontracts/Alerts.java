package dev.lscontracts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/**
 * Big flash in the middle of the screen for things you don't want to miss:
 * a rare drop, a boss about to spawn, or dying. Only shows things the server already told you.
 */
public final class Alerts {
	private Alerts() {}

	private static final long SHOW_MS = 3500, FADE_MS = 600;
	private static final int MAX_SHOWN = 3;

	private record Flash(String title, String sub, int color, long at) {}

	private static final List<Flash> active = new ArrayList<>();

	public static final int GOLD = 0xFFFBBF24, RED = 0xFFF87171, PURPLE = 0xFFC084FC, GREEN = 0xFF4ADE80;

	public static void flash(String title, String sub, int color) {
		Minecraft mc = Minecraft.getInstance();
		active.add(new Flash(title, sub == null ? "" : sub, color, System.currentTimeMillis()));
		while (active.size() > MAX_SHOWN) active.remove(0);
		if (State.saved.alertSound) mc.getSoundManager().play(Gfx.uiSound(SoundEvents.NOTE_BLOCK_PLING, 1.5f));
	}

	public static void render(GuiGraphicsExtractor g) {
		if (active.isEmpty()) return;
		Minecraft mc = Minecraft.getInstance();
		Font font = mc.font;
		long now = System.currentTimeMillis();
		active.removeIf(f -> now - f.at > SHOW_MS);
		int cx = g.guiWidth() / 2;
		int y = g.guiHeight() / 3 - 10;
		for (int i = active.size() - 1; i >= 0; i--) { // newest on top
			Flash f = active.get(i);
			long left = SHOW_MS - (now - f.at);
			int alpha = (int) (255 * Math.min(1.0, left / (double) FADE_MS));
			if (alpha < 8) continue;
			int a = alpha << 24;
			g.pose().pushMatrix();
			g.pose().translate(cx, y);
			g.pose().scale(2f, 2f);
			g.text(font, f.title, -font.width(f.title) / 2, 0, (f.color & 0xFFFFFF) | a, true);
			g.pose().popMatrix();
			if (!f.sub.isEmpty()) g.text(font, f.sub, cx - font.width(f.sub) / 2, y + 20, 0xFFFFFF | a, true);
			y += f.sub.isEmpty() ? 24 : 34;
		}
	}

	// ---- drops ----

	/** "You found a Rare Key from mining! (0.02% ...)", "You found a Heaven Egg while mining! (0.5%)". */
	private static final Pattern OWN_FIND = Pattern.compile("• You found an? (.+?) (?:from|while) mining! \\(([\\d.]+)%");
	/** Server-wide rare find broadcast: "[RARE FIND] • name has found a Mythic Key from mining!". */
	private static final Pattern RARE_FIND = Pattern.compile("• (\\S+) has found an? (.+?) from (.+?)! \\(([\\d.]+)%");
	/** "[Bosses] • Rewards: 2x Witch Queen Essence (94.64% ...), 1x Witch Queen Chestplate (0.487% ...)". */
	private static final Pattern REWARD = Pattern.compile("(\\d+)x (.+?) \\(([\\d.]+)%");

	private static String lastDrop = "";
	private static long lastDropAt;

	/** Called with every chat line (un-normalised text). */
	public static void onChat(String n, String original) {
		State.Saved s = State.saved;
		String o = original.replaceAll("§.", "");
		Minecraft mc = Minecraft.getInstance();
		String me = mc.player == null ? "" : mc.player.getName().getString();

		if (s.alertDrops) {
			Matcher m = OWN_FIND.matcher(o);
			if (m.find()) {
				double pct = parse(m.group(2));
				if (pct >= 0 && pct <= s.alertDropPct) drop("RARE DROP!", m.group(1), pct);
				return;
			}
			m = RARE_FIND.matcher(o);
			// Your boss loot already flashes as BOSS DROP (from the Rewards line): don't flash it twice.
			boolean bossLoot = s.alertBossDrops && Bosses.isBossLoot(n);
			if (m.find() && m.group(1).equalsIgnoreCase(me) && !bossLoot) {
				drop("RARE FIND!", m.group(2), parse(m.group(4)));
				return;
			}
		}
		if (s.alertBossDrops && n.startsWith("[bosses] • rewards:")) {
			Matcher m = REWARD.matcher(o);
			while (m.find()) {
				double pct = parse(m.group(3));
				if (pct >= 0 && pct <= s.alertBossDropPct) drop("BOSS DROP!", m.group(1) + "x " + m.group(2), pct);
			}
		}
	}

	private static void drop(String title, String item, double pct) {
		long now = System.currentTimeMillis();
		String key = item.toLowerCase(Locale.ROOT);
		// "You found" and the rare find broadcast can both come for one drop: flash once.
		if (key.equals(lastDrop) && now - lastDropAt < 4000) return;
		lastDrop = key;
		lastDropAt = now;
		flash(title, item + (pct >= 0 ? "  (" + pctText(pct) + ")" : ""), title.startsWith("BOSS") ? PURPLE : GOLD);
	}

	private static double parse(String s) {
		try {
			return Double.parseDouble(s);
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	static String pctText(double pct) {
		return (pct >= 1 ? String.format(Locale.ROOT, "%.1f", pct) : String.format(Locale.ROOT, "%.3g", pct)) + "%";
	}

	// ---- bosses ----

	/** Boss -> the timer (its "since") we already warned about, so each spawn warns once. */
	private static final Map<Bosses.Boss, Long> warned = new HashMap<>();

	public static void tick(Minecraft mc) {
		State.Saved s = State.saved;
		if (!s.alertBossSoon || mc.player == null) return;
		long now = System.currentTimeMillis();
		for (Bosses.Boss b : Bosses.BOSSES.values()) {
			if (b.alive || b.since <= 0 || !Bosses.areaShown(b.area) || !Bosses.alertOn(b.area) || !Bosses.showRow(b)) continue;
			long left = b.respawnSec - (now - b.since) / 1000;
			if (left <= 0 || left > s.alertBossLeadSec) continue;
			Long w = warned.get(b);
			if (w != null && w == b.since) continue;
			warned.put(b, b.since);
			String name = b.whichUnknown && b.partner != null ? "Archangel" : b.name;
			flash(name + " in " + left + "s", "Boss spawning soon (" + b.area + ")", RED);
		}
	}
}
