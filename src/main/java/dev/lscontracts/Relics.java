package dev.lscontracts;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Relic finder: markers for the relics you haven't found in the area you're in.
 * Coordinates are the public list on the wiki (S5/Relics), bundled as relics.json.
 * Which ones you have comes from the server's own messages after you click one.
 */
public final class Relics {
	private Relics() {}

	public record Relic(String area, int number, int x, int y, int z) {
		String key() {
			return x + " " + y + " " + z;
		}

		Vec3 center() {
			return new Vec3(x + 0.5, y + 0.5, z + 0.5);
		}
	}

	/** Area name -> its relics, in wiki order. */
	private static final Map<String, List<Relic>> ALL = new LinkedHashMap<>();

	// Normalised server lines. Anchored, so the same text pasted in chat by a player doesn't count.
	static final Pattern FOUND = Pattern.compile("^\\[ls relics\\] • found a relic in (?:the )?([a-z ]+)!.*\\(found ([\\d,]+)/([\\d,]+)\\)");
	static final Pattern ALREADY = Pattern.compile("^(?:\\[red_x[^\\]]*\\]|[^a-z0-9\\[]*) ?you have already found this relic!");

	/** Wiki coordinates can be a block or two off; clicks and messages are matched within these distances. */
	private static final double CLICK_RANGE = 4, PLAYER_RANGE = 8;
	private static final long CLICK_MS = 5000;

	private static Vec3 lastClick;
	private static long lastClickAt;
	private static List<Relic> nearest = List.of();
	private static int tick;

	static void init() {
		try (Reader r = new InputStreamReader(Relics.class.getResourceAsStream("/assets/lscontracts/relics.json"), StandardCharsets.UTF_8)) {
			Map<String, int[][]> raw = new Gson().fromJson(r, new TypeToken<LinkedHashMap<String, int[][]>>() {}.getType());
			raw.forEach((area, spots) -> {
				List<Relic> list = new ArrayList<>();
				for (int[] c : spots) list.add(new Relic(area, list.size() + 1, c[0], c[1], c[2]));
				ALL.put(area, list);
			});
		} catch (Exception e) {
			LsContracts.LOG.warn("Could not read the relic list: {}", e.toString());
		}
		// Only remember where you clicked; the click itself is left alone.
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> clicked(level, Vec3.atCenterOf(hit.getBlockPos())));
		AttackBlockCallback.EVENT.register((player, level, hand, pos, side) -> clicked(level, Vec3.atCenterOf(pos)));
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> clicked(level, entity.position()));
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level.isClientSide()) SilentRefresh.markCombat();
			return clicked(level, entity.position());
		});
	}

	private static InteractionResult clicked(Level level, Vec3 pos) {
		if (level.isClientSide()) {
			lastClick = pos;
			lastClickAt = System.currentTimeMillis();
		}
		return InteractionResult.PASS;
	}

	static Vec3 lastClickPos() {
		return lastClick != null && System.currentTimeMillis() - lastClickAt < CLICK_MS ? lastClick : null;
	}

	// ---------- list ----------

	static Set<String> areas() {
		return ALL.keySet();
	}

	static List<Relic> in(String area) {
		return ALL.getOrDefault(area, List.of());
	}

	/** Area you're standing in (the areas lie one after another along Z), or null. */
	static String area() {
		Minecraft mc = Minecraft.getInstance();
		return mc.player == null ? null : WorldTimers.areaForZ(mc.player.getZ());
	}

	static String me() {
		Minecraft mc = Minecraft.getInstance();
		return mc.player == null ? "" : mc.player.getUUID().toString();
	}

	private static Set<String> ticked() {
		return State.saved.relicsFound.getOrDefault(me(), Set.of());
	}

	private static int serverCount(String area) {
		return State.saved.relicCounts.getOrDefault(me(), Map.of()).getOrDefault(area, 0);
	}

	/** The server says you have every relic here, even if we never saw you click them all. */
	private static boolean complete(String area) {
		return !in(area).isEmpty() && serverCount(area) >= in(area).size();
	}

	static boolean isFound(Relic r) {
		return ticked().contains(r.key()) || complete(r.area);
	}

	/** The server's count, or ours when it's higher (nothing found since you installed the mod). */
	static int foundCount(String area) {
		int n = 0;
		for (Relic r : in(area)) if (ticked().contains(r.key())) n++;
		return Math.max(n, serverCount(area));
	}

	static void setFound(Relic r, boolean found) {
		Set<String> set = State.saved.relicsFound.computeIfAbsent(me(), k -> new HashSet<>());
		if (found ? set.add(r.key()) : set.remove(r.key())) State.save();
		tick = 0;
	}

	// ---------- server messages ----------

	/** One normalised chat line. */
	static void onChat(String n) {
		Matcher m = FOUND.matcher(n);
		if (m.find()) {
			String area = null;
			for (String a : ALL.keySet()) if (a.toLowerCase(Locale.ROOT).equals(m.group(1).trim())) area = a;
			if (area == null) return;
			State.saved.relicCounts.computeIfAbsent(me(), k -> new HashMap<>()).put(area, (int) Text.num(m.group(2)));
			State.save();
			if (Text.num(m.group(3)) != in(area).size())
				LsContracts.LOG.info("[lscontracts] relics: server has {} in {}, our list {}", m.group(3), area, in(area).size());
			tickOff(area, true);
		} else if (ALREADY.matcher(n).find()) {
			tickOff(area(), false);
		}
	}

	/** Ticks off the relic you just clicked. A new find can't be one you already had, so those are skipped. */
	private static void tickOff(String area, boolean isNew) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || area == null) return;
		Relic hit = null;
		if (lastClick != null && System.currentTimeMillis() - lastClickAt < CLICK_MS) hit = closest(area, lastClick, CLICK_RANGE, isNew);
		if (hit == null) hit = closest(area, mc.player.position(), PLAYER_RANGE, isNew);
		if (hit != null) setFound(hit, true);
		else LsContracts.LOG.info("[lscontracts] relics: clicked one in {} that isn't in the list, near {}", area, mc.player.blockPosition().toShortString());
	}

	private static Relic closest(String area, Vec3 from, double range, boolean skipFound) {
		Relic best = null;
		double bestD = range * range;
		for (Relic r : in(area)) {
			if (skipFound && ticked().contains(r.key())) continue;
			double d = r.center().distanceToSqr(from);
			if (d <= bestD) {
				bestD = d;
				best = r;
			}
		}
		return best;
	}

	// ---------- finder ----------

	static void tick(Minecraft mc) {
		if (!State.saved.relicFinder || mc.player == null || Christmas.here(mc)) {
			nearest = List.of();
			tick = 0;
			return;
		}
		if (tick++ % 5 != 0) return;
		Vec3 p = mc.player.position();
		List<Relic> left = new ArrayList<>();
		for (Relic r : in(area())) if (!isFound(r)) left.add(r);
		left.sort(Comparator.comparingDouble(r -> r.center().distanceToSqr(p)));
		nearest = left;
	}

	/** Relics left in this area, closest first. */
	static List<Relic> nearest() {
		return nearest;
	}

	static int distance(Minecraft mc, Relic r) {
		return (int) Math.round(Math.sqrt(r.center().distanceToSqr(mc.player.getEyePosition())));
	}

	private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

	/** Which way to turn: ↑ is straight ahead. */
	static String arrow(Minecraft mc, Relic r) {
		Vec3 c = r.center();
		return arrow(c.x - mc.player.getX(), c.z - mc.player.getZ(), mc.player.getYRot());
	}

	static String arrow(double dx, double dz, float yaw) {
		double to = Math.toDegrees(Math.atan2(-dx, dz)); // Minecraft yaw: 0 = +Z, 90 = -X
		return ARROWS[Math.floorMod(Math.round((float) (to - yaw) / 45f), 8)];
	}

	private static final int FIRST = 0xFFFACC15, OTHER = 0xFF2DD4BF;
	/** With many markers on, only the closest few get a distance. */
	private static final int LABELS = 5;

	static void render(GuiGraphicsExtractor g) {
		Minecraft mc = Minecraft.getInstance();
		int n = Math.min(State.saved.relicMarkers, nearest.size());
		if (!State.saved.relicFinder || n <= 0 || mc.player == null || Christmas.here(mc) || !LsContracts.onLightSkies()) return;
		var cam = Ui.camera(mc);
		if (!cam.isInitialized()) return;
		Vec3 eye = cam.position();
		Vec3 look = new Vec3(cam.forwardVector());
		Font font = mc.font;
		for (int i = n - 1; i >= 0; i--) { // closest drawn last, on top
			Relic r = nearest.get(i);
			Vec3 c = r.center();
			if (c.subtract(eye).dot(look) <= 0.1) continue; // behind you
			Vec3 s = mc.gameRenderer.projectPointToScreen(c); // -1..1, y up
			if (Math.abs(s.x) > 1 || Math.abs(s.y) > 1) continue;
			int x = (int) Math.round((s.x + 1) / 2 * g.guiWidth());
			int y = (int) Math.round((1 - s.y) / 2 * g.guiHeight());
			int color = i == 0 ? FIRST : OTHER;
			g.fill(x - 4, y - 4, x + 4, y + 4, 0xC0000000);
			g.fill(x - 3, y - 3, x + 3, y + 3, color);
			if (i < LABELS) g.centeredText(font, distance(mc, r) + "m", x, y + 6, color);
		}
	}
}
