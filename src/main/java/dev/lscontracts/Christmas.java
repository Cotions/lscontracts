package dev.lscontracts;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;

/**
 * Christmas quest finder: markers and HUD card for Reindeer, Rudolph, Gifts (Special Delivery),
 * and Naughty List Pages when standing in the Christmas area (z >= 5900).
 * Shares the Relic finder keybind (N) and marker count setting.
 */
public final class Christmas {
	private Christmas() {}

	public record Spot(String category, int number, int x, int y, int z) {
		String key() {
			return category + ":" + x + " " + y + " " + z;
		}

		String coords() {
			return x + " " + y + " " + z;
		}

		Vec3 center() {
			return new Vec3(x + 0.5, y + 0.5, z + 0.5);
		}
	}

	private static final Map<String, List<Spot>> ALL = new LinkedHashMap<>();

	private static final Pattern REINDEER = Pattern.compile("^\\[ls quests\\] • reindeer found(?:: (\\d+)/(\\d+)| complete! \\((\\d+)/(\\d+)\\))");
	private static final Pattern RUDOLPH = Pattern.compile("^\\[ls quests\\] • rudolph found(?:: (\\d+)/(\\d+)| complete! \\((\\d+)/(\\d+)\\))");
	private static final Pattern GIFTS = Pattern.compile("^\\[ls quests\\] • presents delivered(?:: (\\d+)/(\\d+)| complete! \\((\\d+)/(\\d+)\\))");
	private static final Pattern GIFTS_RESET = Pattern.compile("^\\{@quests\\} too slow! the presents went back to the workshop\\.");
	private static final Pattern PAGES = Pattern.compile("^\\[ls quests\\] • pages found(?:: (\\d+)/(\\d+)| complete! \\((\\d+)/(\\d+)\\))");
	private static final Pattern SANTA_DROP = Pattern.compile("^\\[santa\\] • santa dropped a present! it's falling near (-?\\d+), (-?\\d+)");
	private static final Pattern SANTA_OPEN = Pattern.compile("^\\[santa\\] • (.+?) opened a present and got ");

	private record Drop(int x, int z, long at) {}

	/** Wider ranges than relics because some coordinates are where the player stood rather than the exact block. */
	private static final double CLICK_RANGE = 8, PLAYER_RANGE = 16;
	private static final int LABELS = 8;
	private static final long DROP_TTL_MS = 90_000L;

	private static List<Spot> nearest = List.of();
	private static final List<Drop> drops = new ArrayList<>();
	private static int tick;

	public static void onJoin() {
		drops.clear();
	}

	static void init() {
		try (Reader r = new InputStreamReader(Christmas.class.getResourceAsStream("/assets/lscontracts/christmas.json"), StandardCharsets.UTF_8)) {
			Map<String, int[][]> raw = new Gson().fromJson(r, new TypeToken<LinkedHashMap<String, int[][]>>() {}.getType());
			raw.forEach((cat, spots) -> {
				List<Spot> list = new ArrayList<>();
				for (int[] c : spots) list.add(new Spot(cat, list.size() + 1, c[0], c[1], c[2]));
				ALL.put(cat, list);
			});
		} catch (Exception e) {
			LsContracts.LOG.warn("Could not read the Christmas spot list: {}", e.toString());
		}
	}

	/** True when standing in the Christmas area (Z >= 5900). */
	static boolean here(Minecraft mc) {
		return mc.player != null && mc.player.getZ() >= 5900;
	}

	static Set<String> categories() {
		return ALL.keySet();
	}

	static List<Spot> in(String category) {
		return ALL.getOrDefault(category, List.of());
	}

	static int color(String category) {
		return switch (category) {
			case "Reindeer" -> 0xFFFACC15;
			case "Rudolph" -> 0xFFF87171;
			case "Gifts" -> 0xFF4ADE80;
			case "Pages" -> 0xFF38BDF8;
			default -> 0xFF2DD4BF;
		};
	}

	static String shortLabel(String category) {
		return switch (category) {
			case "Reindeer" -> "Deer";
			case "Gifts" -> "Gift";
			case "Pages" -> "Page";
			default -> category;
		};
	}

	static boolean visible(String category) {
		return activeSet().contains(category);
	}

	private static Set<String> activeSet() {
		return State.saved.christmasActive.getOrDefault(Relics.me(), Set.of());
	}

	static void setActive(String category, boolean active) {
		String me = Relics.me();
		if (me.isEmpty()) return;
		Set<String> set = State.saved.christmasActive.computeIfAbsent(me, k -> new HashSet<>());
		if (active ? set.add(category) : set.remove(category)) State.save();
		tick = 0;
	}

	static void toggleVisible(String category) {
		setActive(category, !visible(category));
	}

	private static Set<String> ticked() {
		return State.saved.christmasFound.getOrDefault(Relics.me(), Set.of());
	}

	static boolean isFound(Spot s) {
		return ticked().contains(s.key());
	}

	static int foundCount(String category) {
		int n = 0;
		for (Spot s : in(category)) if (isFound(s)) n++;
		return n;
	}

	static void setFound(Spot s, boolean found) {
		Set<String> set = State.saved.christmasFound.computeIfAbsent(Relics.me(), k -> new HashSet<>());
		if (found ? set.add(s.key()) : set.remove(s.key())) State.save();
		tick = 0;
	}

	static void markAll(String category, boolean found) {
		Set<String> set = State.saved.christmasFound.computeIfAbsent(Relics.me(), k -> new HashSet<>());
		boolean changed = false;
		for (Spot s : in(category)) {
			if (found ? set.add(s.key()) : set.remove(s.key())) changed = true;
		}
		if (changed) State.save();
		tick = 0;
	}

	// ---------- server messages ----------

	static void onChat(String n) {
		Matcher sd = SANTA_DROP.matcher(n);
		if (sd.find()) {
			int x = Integer.parseInt(sd.group(1));
			int z = Integer.parseInt(sd.group(2));
			drops.add(new Drop(x, z, System.currentTimeMillis()));
			return;
		}
		Matcher so = SANTA_OPEN.matcher(n);
		if (so.find()) {
			removeOpenedDrop(so.group(1).equals("you"));
			return;
		}
		if (GIFTS_RESET.matcher(n).find()) {
			setActive("Gifts", true);
			markAll("Gifts", false);
			return;
		}
		if (handle(n, REINDEER, "Reindeer")) return;
		if (handle(n, RUDOLPH, "Rudolph")) return;
		if (handle(n, GIFTS, "Gifts")) return;
		if (handle(n, PAGES, "Pages")) return;

		// Stage start / completion lines from [LS Quests]
		if (n.equals("[ls quests] • new quest: the krampus hunt") || n.contains("stage 1/3: the naughty list")) {
			setActive("Pages", true);
			markAll("Pages", false);
		} else if (n.startsWith("[ls quests] • stage 1 of the krampus hunt is ready")
				|| n.startsWith("[ls quests] • stage complete: the naughty list")
				|| n.contains("stage 2/3: the bait") || n.contains("stage 3/3: the hunt")
				|| n.equals("[ls quests] • quest complete: the krampus hunt")) {
			setActive("Pages", false);
		} else if (n.startsWith("[ls quests] • stage complete: new reins") || n.contains("stage 2/4: round them up")) {
			setActive("Reindeer", true);
			markAll("Reindeer", false);
		} else if (n.startsWith("[ls quests] • stage 2 of santa's lost reindeer is ready")) {
			setActive("Reindeer", false);
		} else if (n.startsWith("[ls quests] • stage complete: round them up") || n.contains("stage 3/4: a very shiny nose")) {
			setActive("Reindeer", false);
			setActive("Rudolph", true);
			markAll("Rudolph", false);
		} else if (n.startsWith("[ls quests] • stage 3 of santa's lost reindeer is ready")
				|| n.startsWith("[ls quests] • stage complete: a very shiny nose")
				|| n.contains("stage 4/4: supper time")
				|| n.equals("[ls quests] • quest complete: santa's lost reindeer")) {
			setActive("Reindeer", false);
			setActive("Rudolph", false);
		} else if (n.startsWith("[ls quests] • stage complete: toy parts") || n.contains("stage 2/3: special delivery")) {
			setActive("Gifts", true);
			markAll("Gifts", false);
		} else if (n.startsWith("[ls quests] • stage 2 of elf overtime is ready")
				|| n.startsWith("[ls quests] • stage complete: special delivery")
				|| n.contains("stage 3/3: trim the tree")
				|| n.equals("[ls quests] • quest complete: elf overtime")) {
			setActive("Gifts", false);
		}
	}

	/** Reads the /quests menu to sync which Christmas collectible stages are currently active. */
	public static void learnFromQuestsMenu(net.minecraft.world.inventory.AbstractContainerMenu menu) {
		for (var slot : menu.slots) {
			if (slot.container instanceof net.minecraft.world.entity.player.Inventory) continue;
			var st = slot.getItem();
			if (st.isEmpty()) continue;
			StringBuilder sb = new StringBuilder(Text.norm(st.getHoverName().getString()));
			for (String line : MenuReader.lore(st)) sb.append('\n').append(Text.norm(line));
			String all = sb.toString();
			boolean completed = all.contains("quest complete") || all.contains("completed");

			if (all.contains("krampus hunt")) {
				boolean pagesActive = !completed && (all.contains("the naughty list") || all.contains("pages found"))
						&& !all.contains("5/5") && !all.contains("the bait") && !all.contains("the hunt");
				setActive("Pages", pagesActive);
			}
			if (all.contains("lost reindeer")) {
				boolean deerActive = !completed && (all.contains("round them up") || all.contains("reindeer found"))
						&& !all.contains("8/8") && !all.contains("very shiny nose") && !all.contains("supper time");
				boolean rudolphActive = !completed && (all.contains("very shiny nose") || all.contains("rudolph found"))
						&& !all.contains("1/1") && !all.contains("supper time");
				setActive("Reindeer", deerActive);
				setActive("Rudolph", rudolphActive);
			}
			if (all.contains("elf overtime")) {
				boolean giftsActive = !completed && (all.contains("special delivery") || all.contains("presents delivered"))
						&& !all.contains("6/6") && !all.contains("trim the tree");
				setActive("Gifts", giftsActive);
			}
		}
	}

	private static void removeOpenedDrop(boolean byMe) {
		long now = System.currentTimeMillis();
		drops.removeIf(d -> now - d.at > DROP_TTL_MS);
		if (drops.isEmpty()) return;
		if (byMe) {
			Minecraft mc = Minecraft.getInstance();
			if (mc.player != null) {
				int best = -1;
				double bestD = 30 * 30;
				double px = mc.player.getX(), pz = mc.player.getZ();
				for (int i = 0; i < drops.size(); i++) {
					Drop d = drops.get(i);
					double dx = (d.x + 0.5) - px, dz = (d.z + 0.5) - pz;
					double distSq = dx * dx + dz * dz;
					if (distSq < bestD) {
						bestD = distSq;
						best = i;
					}
				}
				if (best >= 0) {
					drops.remove(best);
					return;
				}
			}
		}
		drops.removeFirst();
	}

	private static boolean handle(String n, Pattern p, String category) {
		Matcher m = p.matcher(n);
		if (!m.find()) return false;
		boolean complete = m.group(3) != null;
		if (complete) {
			markAll(category, true);
			setActive(category, false);
		} else {
			setActive(category, true);
			tickOff(category);
		}
		return true;
	}

	private static void tickOff(String category) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		Spot hit = null;
		Vec3 click = Relics.lastClickPos();
		if (click != null) hit = closest(category, click, CLICK_RANGE);
		if (hit == null) hit = closest(category, mc.player.position(), PLAYER_RANGE);
		if (hit != null) setFound(hit, true);
	}

	private static Spot closest(String category, Vec3 from, double range) {
		Spot best = null;
		double bestD = range * range;
		for (Spot s : in(category)) {
			if (isFound(s)) continue;
			double d = s.center().distanceToSqr(from);
			if (d <= bestD) {
				bestD = d;
				best = s;
			}
		}
		return best;
	}

	// ---------- finder ----------

	static void tick(Minecraft mc) {
		if (!State.saved.relicFinder || !here(mc)) {
			nearest = List.of();
			tick = 0;
			return;
		}
		if (tick++ % 5 != 0) return;
		Vec3 p = mc.player.position();
		List<Spot> left = new ArrayList<>();
		for (var e : ALL.entrySet()) {
			if (!visible(e.getKey())) continue;
			for (Spot s : e.getValue()) if (!isFound(s)) left.add(s);
		}
		left.sort(Comparator.comparingDouble(s -> s.center().distanceToSqr(p)));
		nearest = left;
	}

	static List<Spot> nearest() {
		return nearest;
	}

	static int distance(Minecraft mc, Spot s) {
		return (int) Math.round(Math.sqrt(s.center().distanceToSqr(mc.player.getEyePosition())));
	}

	static String arrow(Minecraft mc, Spot s) {
		Vec3 c = s.center();
		return Relics.arrow(c.x - mc.player.getX(), c.z - mc.player.getZ(), mc.player.getYRot());
	}

	static void render(GuiGraphicsExtractor g) {
		Minecraft mc = Minecraft.getInstance();
		if (!here(mc) || !LsContracts.onLightSkies()) return;
		var cam = Ui.camera(mc);
		if (!cam.isInitialized()) return;
		Vec3 eye = cam.position();
		Vec3 look = new Vec3(cam.forwardVector());
		Font font = mc.font;

		renderDrops(g, mc, font, eye, look);

		int n = Math.min(State.saved.relicMarkers, nearest.size());
		if (!State.saved.relicFinder || n <= 0) return;
		for (int i = n - 1; i >= 0; i--) {
			Spot s = nearest.get(i);
			Vec3 c = s.center();
			if (c.subtract(eye).dot(look) <= 0.1) continue;
			Vec3 p = mc.gameRenderer.projectPointToScreen(c);
			if (Math.abs(p.x) > 1 || Math.abs(p.y) > 1) continue;
			int x = (int) Math.round((p.x + 1) / 2 * g.guiWidth());
			int y = (int) Math.round((1 - p.y) / 2 * g.guiHeight());
			int color = color(s.category);
			g.fill(x - 4, y - 4, x + 4, y + 4, 0xC0000000);
			g.fill(x - 3, y - 3, x + 3, y + 3, color);
			if (i < LABELS) g.centeredText(font, shortLabel(s.category) + " " + distance(mc, s) + "m", x, y + 6, color);
		}
	}

	private static void renderDrops(GuiGraphicsExtractor g, Minecraft mc, Font font, Vec3 eye, Vec3 look) {
		if (!State.saved.santaBeams || drops.isEmpty()) return;
		long now = System.currentTimeMillis();
		drops.removeIf(d -> now - d.at > DROP_TTL_MS);
		if (drops.isEmpty()) return;

		int w = g.guiWidth(), h = g.guiHeight();
		for (Drop d : drops) {
			double cx = d.x + 0.5, cz = d.z + 0.5;
			double prevX = Double.NaN, prevY = Double.NaN;
			int labelX = -1, labelY = -1;
			for (int wy = 55; wy <= 155; wy += 10) {
				Vec3 pt = new Vec3(cx, wy, cz);
				if (pt.subtract(eye).dot(look) <= 0.2) {
					prevX = Double.NaN;
					continue;
				}
				Vec3 s = mc.gameRenderer.projectPointToScreen(pt);
				double sx = (s.x + 1) / 2 * w;
				double sy = (1 - s.y) / 2 * h;
				if (!Double.isNaN(prevX)) {
					drawBeamSegment(g, prevX, prevY, sx, sy, w, h);
				}
				if (wy == 75 || (labelX < 0 && sx >= 0 && sx <= w && sy >= 0 && sy <= h)) {
					if (sx >= 0 && sx <= w && sy >= 0 && sy <= h) {
						labelX = (int) Math.round(sx);
						labelY = (int) Math.round(sy);
					}
				}
				prevX = sx;
				prevY = sy;
			}
			if (labelX >= 0) {
				int dist = (int) Math.round(Math.hypot(cx - mc.player.getX(), cz - mc.player.getZ()));
				g.fill(labelX - 4, labelY - 4, labelX + 4, labelY + 4, 0xC0000000);
				g.fill(labelX - 3, labelY - 3, labelX + 3, labelY + 3, 0xFFF87171);
				g.centeredText(font, "Present " + dist + "m", labelX, labelY + 6, 0xFFFEF08A);
			}
		}
	}

	private static void drawBeamSegment(GuiGraphicsExtractor g, double x0, double y0, double x1, double y1, int w, int h) {
		if ((x0 < -20 && x1 < -20) || (x0 > w + 20 && x1 > w + 20)
				|| (y0 < -20 && y1 < -20) || (y0 > h + 20 && y1 > h + 20)) return;
		double dist = Math.hypot(x1 - x0, y1 - y0);
		int steps = Math.max(1, Math.min(200, (int) Math.ceil(dist / 2.0)));
		for (int i = 0; i <= steps; i++) {
			double t = (double) i / steps;
			int px = (int) Math.round(x0 + (x1 - x0) * t);
			int py = (int) Math.round(y0 + (y1 - y0) * t);
			if (px < -10 || px > w + 10 || py < -10 || py > h + 10) continue;
			g.fill(px - 3, py - 1, px + 4, py + 2, 0x55F87171);
			g.fill(px - 1, py - 1, px + 2, py + 2, 0xEEFEF08A);
		}
	}
}
