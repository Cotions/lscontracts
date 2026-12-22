package dev.lscontracts;

import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/**
 * Watches you while you stand still (AFK). Only reads what the game already shows you; it never
 * moves you, turns your camera or sends anything to the server.
 *
 *  - Hit while AFK with PvP off: takes a burst of screenshots and writes down what hit you and every
 *    player in view (distance, held item, drawing a bow, facing you), so you can see who did it.
 *  - AFK session: when you come back, a summary of what you got while away (XP, credits, items...).
 *
 * Both go to the "AFK log" in the mod menu.
 */
public final class AfkWatch {
	private AfkWatch() {}

	/** "Not moving before the hit" = no movement keys or mouse look for this long. */
	private static final long STILL_MS = 20_000;
	/** A new hit this soon after the last one belongs to the same incident. */
	private static final long INCIDENT_MS = 15_000;
	/** Screenshots after the first hit, in ticks (20 = 1 s): a short "video" of what happened. */
	private static final int[] BURST = {1, 10, 20, 40, 60, 100};
	private static final int MAX_SHOTS = 20;
	private static final int KEEP = 40;
	private static final DateTimeFormatter FILE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss", Locale.ROOT);
	private static final DateTimeFormatter HMS = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
	private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);

	private static long tick;
	private static long lastActiveMs = System.currentTimeMillis();
	private static float lastYaw, lastPitch;
	private static Vec3 lastPos;
	private static float lastHealth = -1;
	private static boolean wasDead;

	// ---------- hits ----------
	private static String pendingSource;
	/** The server named a mob (not a player) as the attacker. */
	private static boolean pendingByMob;
	private static long pendingTick = -1;

	private static State.AfkEntry incident;
	private static long incidentLastHitMs;
	private static long incidentStartTick;
	private static int burstIndex;
	private static int shots;
	private static long lastExtraShotTick;
	private static String shotBase;

	// ---------- turn to the top suspect after a hit ----------
	private static final int TURN_TICKS = 8, HOLD_TICKS = 60;
	private static Player turnTarget;
	private static int turnTick = -1;
	private static float origYaw, origPitch, setYaw, setPitch, fromYaw, fromPitch;

	// ---------- session ----------
	private static Session session;

	private static final class Session {
		long start = System.currentTimeMillis();
		String pvpStart = pvpText();
		long xp, credits;
		int hits, deaths;
		final Map<String, Long> items = new LinkedHashMap<>();
		final Map<String, String> boardStart = readBoard();
	}

	// =====================================================================================
	// Input / tick
	// =====================================================================================

	public static void onJoin() {
		lastHealth = -1;
		lastPos = null;
		pendingTick = -1;
	}

	public static void tick(Minecraft mc) {
		tick++;
		if (mc.player == null || mc.level == null) {
			AfkRecorder.tick(mc, false);
			return;
		}
		long now = System.currentTimeMillis();

		// --- did YOU move? (movement keys or mouse look; knockback and being flung don't count) ---
		var o = mc.options;
		boolean keys = o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown()
				|| o.keyJump.isDown() || o.keyShift.isDown();
		if (turnTick >= 0) turn(mc, now);
		float yaw = mc.player.getYRot(), pitch = mc.player.getXRot();
		Vec3 pos = mc.player.position();
		boolean teleported = lastPos != null && pos.distanceToSqr(lastPos) > 4 * 4;
		boolean looked = lastPos != null && !teleported && (Math.abs(yaw - lastYaw) > 0.5f || Math.abs(pitch - lastPitch) > 0.5f);
		lastYaw = yaw;
		lastPitch = pitch;
		lastPos = pos;
		if (keys || looked) onActive(mc, now);

		// --- AFK session start ---
		long afkMs = State.saved.afkSessionMinutes * 60_000L;
		if (session == null && State.saved.afkSummary && now - lastActiveMs >= afkMs) {
			session = new Session();
			session.start = lastActiveMs;
		}

		// --- deaths ---
		boolean dead = mc.player.isDeadOrDying();
		if (dead && !wasDead && session != null) session.deaths++;
		wasDead = dead;

		// --- damage: health went down, or the server said we got hurt ---
		float health = mc.player.getHealth();
		boolean hurt = lastHealth >= 0 && health < lastHealth - 0.01f;
		float amount = hurt ? lastHealth - health : 0;
		lastHealth = health;
		if (hurt || (pendingTick >= 0 && tick - pendingTick >= 2)) {
			String src = pendingSource;
			boolean mob = pendingByMob;
			pendingSource = null;
			pendingByMob = false;
			pendingTick = -1;
			if (!mob) onHurt(mc, amount, src, now);
		}

		// --- rolling video while you stand still (PvP off) ---
		AfkRecorder.tick(mc, still() && !("on".equals(State.saved.pvp) && State.saved.afkShotsPvpOffOnly));

		// --- screenshot burst ---
		if (incident != null) {
			long t = tick - incidentStartTick;
			while (burstIndex < BURST.length && t >= BURST[burstIndex]) {
				burstIndex++;
				shoot(mc);
			}
			if (now - incidentLastHitMs > INCIDENT_MS && burstIndex >= BURST.length) incident = null;
		}
	}

	private static void onActive(Minecraft mc, long now) {
		lastActiveMs = now;
		if (session != null) {
			Session s = session;
			session = null;
			finishSession(mc, s, now);
		}
	}

	public static boolean still() {
		return System.currentTimeMillis() - lastActiveMs >= STILL_MS;
	}

	// =====================================================================================
	// Damage
	// =====================================================================================

	/** ClientPacketListener.handleDamageEvent (game thread): the server says an entity got hurt. */
	public static void onDamagePacket(ClientboundDamageEventPacket packet) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null || packet.entityId() != mc.player.getId()) return;
		if (!LsContracts.onLightSkies()) return;
		pendingByMob = false;
		try {
			DamageSource source = packet.getSource(mc.level);
			Entity cause = source.getEntity();
			if (cause == null && source.getDirectEntity() instanceof Projectile p) cause = p.getOwner();
			pendingByMob = cause != null && !(cause instanceof Player);
			pendingSource = describe(mc, source, packet);
		} catch (RuntimeException e) {
			pendingSource = "unknown";
		}
		pendingTick = tick;
	}

	private static String describe(Minecraft mc, DamageSource source, ClientboundDamageEventPacket packet) {
		Entity cause = source.getEntity();
		Entity direct = source.getDirectEntity();
		if (cause == null && direct instanceof Projectile p) cause = p.getOwner();
		String type = source.getMsgId();
		StringBuilder b = new StringBuilder(type);
		if (direct != null && direct != cause) b.append(" (").append(direct.getType().getDescription().getString()).append(')');
		if (cause instanceof Player p) {
			b.append(" by ").append(p.getName().getString()).append(" [").append(held(p.getMainHandItem())).append(']');
		} else if (cause != null) {
			b.append(" by ").append(cause.getName().getString());
		} else if (packet.sourceCauseId() > 0) {
			b.append(" by an entity you can't see (too far?)");
		}
		return b.toString();
	}

	/** Mobs hitting you, falling, drowning...: not what we're after. */
	private static boolean ignored(Minecraft mc, String src) {
		if (src == null) return false;
		String s = src.toLowerCase(Locale.ROOT);
		return s.startsWith("fall") || s.startsWith("drown") || s.startsWith("starve") || s.startsWith("flyintowall") || s.startsWith("cramming");
	}

	private static void onHurt(Minecraft mc, float amount, String src, long now) {
		if (!State.saved.afkShots || !LsContracts.onLightSkies()) return;
		if ("on".equals(State.saved.pvp) && State.saved.afkShotsPvpOffOnly) return;
		if (ignored(mc, src)) return;
		boolean sameIncident = incident != null && now - incidentLastHitMs <= INCIDENT_MS;
		if (!sameIncident && !still()) return;
		if (session != null) session.hits++;

		String line = LocalDateTime.now().format(HMS) + "  -" + fmtHearts(amount) + "  " + (src != null ? src : "no cause sent");
		if (sameIncident) {
			incidentLastHitMs = now;
			incident.lines.add(line);
			incident.lines.addAll(nearby(mc, 5));
			AfkRecorder.onHit(incident, false);
			if (burstIndex >= BURST.length && shots < MAX_SHOTS && tick - lastExtraShotTick >= 20) {
				lastExtraShotTick = tick;
				shoot(mc);
			}
			State.save();
			return;
		}

		incident = new State.AfkEntry();
		incident.at = now;
		incident.kind = "hit";
		incident.title = "Hit while AFK (PvP " + pvpText() + ")";
		incident.lines.add(line);
		incident.lines.addAll(nearby(mc, 30));
		startTurn(mc);
		incidentStartTick = tick;
		incidentLastHitMs = now;
		burstIndex = 0;
		shots = 0;
		shotBase = "lsafk-" + LocalDateTime.now().format(FILE);
		add(incident);
		AfkRecorder.onHit(incident, true);

		if (mc.player != null) {
			mc.player.sendSystemMessage(Component.literal("[LS] ⚠ Hit while AFK: ").withStyle(ChatFormatting.RED)
					.append(Component.literal((src != null ? src : "no cause sent") + ". Screenshots + who was near: mod menu > AFK log").withStyle(ChatFormatting.GRAY)));
		}
		Alerts.flash("HIT WHILE AFK", src != null ? src : "screenshots saved", Alerts.RED);
	}

	/** "Test hit" button: acts like a hit right now (screenshots, log, video if recording). */
	public static void testHit(Minecraft mc) {
		if (mc.player == null) return;
		boolean on = State.saved.afkShots, pvpOnly = State.saved.afkShotsPvpOffOnly;
		State.saved.afkShots = true;
		State.saved.afkShotsPvpOffOnly = false;
		incident = null;
		long saved = lastActiveMs;
		lastActiveMs = 0; // counts as standing still
		onHurt(mc, 0, "TEST (button in the mod menu)", System.currentTimeMillis());
		lastActiveMs = saved;
		State.saved.afkShots = on;
		State.saved.afkShotsPvpOffOnly = pvpOnly;
	}

	/** After a hit: turn the camera to the most suspicious player (score > 0), follow them, turn back. */
	private static void startTurn(Minecraft mc) {
		if (!State.saved.afkTurnToSuspect || turnTick >= 0) return;
		List<Row> rows = rank(mc);
		if (rows.isEmpty() || rows.get(0).score() <= 0) return;
		turnTarget = rows.get(0).p();
		origYaw = setYaw = fromYaw = mc.player.getYRot();
		origPitch = setPitch = fromPitch = mc.player.getXRot();
		turnTick = 0;
		if (incident != null) incident.lines.add("   camera turned to " + turnTarget.getName().getString() + " (top suspect)");
	}

	/** One tick of the turn. Your own mouse or keys take over at once. */
	private static void turn(Minecraft mc, long now) {
		var o = mc.options;
		boolean userMoved = Math.abs(mc.player.getYRot() - setYaw) > 0.01f || Math.abs(mc.player.getXRot() - setPitch) > 0.01f
				|| o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown() || o.keyJump.isDown();
		if (userMoved || turnTarget == null || turnTarget.isRemoved()) {
			turnTick = -1;
			turnTarget = null;
			return;
		}
		int t = turnTick++;
		float yaw, pitch;
		if (t < TURN_TICKS + HOLD_TICKS) {
			Vec3 d = turnTarget.getEyePosition().subtract(mc.player.getEyePosition());
			float ty = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
			float tp = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
			float k = t < TURN_TICKS ? (t + 1) / (float) TURN_TICKS : 1f;
			yaw = fromYaw + wrap(ty - fromYaw) * k;
			pitch = fromPitch + (tp - fromPitch) * k;
		} else {
			int b = t - TURN_TICKS - HOLD_TICKS;
			if (b == 0) {
				fromYaw = setYaw;
				fromPitch = setPitch;
			}
			float k = Math.min(1f, (b + 1) / (float) TURN_TICKS);
			yaw = fromYaw + wrap(origYaw - fromYaw) * k;
			pitch = fromPitch + (origPitch - fromPitch) * k;
			if (k >= 1f) {
				turnTick = -1;
				turnTarget = null;
			}
		}
		pitch = Math.max(-90f, Math.min(90f, pitch));
		mc.player.setYRot(yaw);
		mc.player.setXRot(pitch);
		mc.player.setYHeadRot(yaw);
		setYaw = yaw;
		setPitch = pitch;
		// Our own turn isn't you moving.
		lastYaw = yaw;
		lastPitch = pitch;
	}

	private static float wrap(float deg) {
		deg %= 360f;
		if (deg >= 180f) deg -= 360f;
		if (deg < -180f) deg += 360f;
		return deg;
	}

	/** Every player you can see loaded, nearest first: distance, held item, bow drawn, facing you. */
	/**
	 * Players the game knows about (everyone within the server's view range), most suspicious first:
	 * aiming a ranged weapon at you, then facing you, then holding/using a weapon; ties by distance.
	 * Far-away shooters are not cut off just because closer people are standing around.
	 */
	static List<String> nearby(Minecraft mc, int max) {
		List<String> out = new ArrayList<>();
		List<Row> rows = rank(mc);
		if (rows.isEmpty()) {
			out.add("   nobody in view range");
			return out;
		}
		for (int i = 0; i < rows.size() && i < max; i++) out.add(rows.get(i).text());
		if (rows.size() > max) out.add("   +" + (rows.size() - max) + " more (not facing you, no weapon)");
		return out;
	}

	/** Real Minecraft names (Bedrock players may start with '.' or '*'). */
	private static final java.util.regex.Pattern REAL_NAME = java.util.regex.Pattern.compile("[.*]?[A-Za-z0-9_]{2,16}");

	private record Row(Player p, double dist, int score, String text) {}

	private static List<Row> rank(Minecraft mc) {
		Vec3 me = mc.player.getEyePosition();
		List<Row> rows = new ArrayList<>();
		for (Player p : mc.level.players()) {
			if (p == mc.player || !REAL_NAME.matcher(p.getName().getString()).matches()) continue; // server NPCs use §-code names
			double dist = Math.sqrt(p.distanceToSqr(mc.player));
			ItemStack hand = p.getMainHandItem();
			boolean ranged = ranged(hand) || ranged(p.getOffhandItem()) || (p.isUsingItem() && ranged(p.getUseItem()));
			boolean weapon = ranged || melee(hand);
			// Facing = looking your way (sideways only: a far shooter aims above you for the arrow's arc).
			boolean facing = false;
			Vec3 to = me.subtract(p.getEyePosition());
			Vec3 look = p.getViewVector(1f);
			double tl = Math.hypot(to.x, to.z), ll = Math.hypot(look.x, look.z);
			if (tl > 0.5 && ll > 0.05) {
				double cos = (look.x * to.x + look.z * to.z) / (tl * ll);
				facing = cos > Math.cos(Math.toRadians(dist > 20 ? 6 : 15));
			}
			boolean aiming = facing && ranged;
			int score = (aiming ? 8 : 0) + (facing ? 4 : 0) + (p.isUsingItem() ? 2 : 0) + (weapon ? 1 : 0);
			StringBuilder b = new StringBuilder("   ");
			b.append(p.getName().getString()).append(' ').append(Math.round(dist)).append("m [").append(held(hand)).append(']');
			if (p.isUsingItem()) b.append(" USING ").append(held(p.getUseItem()));
			if (aiming) b.append(" AIMING AT YOU");
			else if (facing) b.append(" FACING YOU");
			rows.add(new Row(p, dist, score, b.toString()));
		}
		rows.sort(Comparator.comparingInt(Row::score).reversed().thenComparingDouble(Row::dist));
		return rows;
	}

	private static boolean ranged(ItemStack s) {
		if (s == null || s.isEmpty()) return false;
		String n = (s.getHoverName().getString() + " " + s.getItem().getDescriptionId()).toLowerCase(Locale.ROOT);
		return n.contains("bow") || n.contains("trident");
	}

	private static boolean melee(ItemStack s) {
		if (s == null || s.isEmpty()) return false;
		String n = (s.getHoverName().getString() + " " + s.getItem().getDescriptionId()).toLowerCase(Locale.ROOT);
		return n.contains("sword") || n.contains("blade") || n.contains("axe") && !n.contains("pickaxe") || n.contains("mace") || n.contains("spear");
	}

	private static String held(ItemStack s) {
		return s == null || s.isEmpty() ? "empty hand" : s.getHoverName().getString();
	}

	private static void shoot(Minecraft mc) {
		if (incident == null || shots >= MAX_SHOTS) return;
		shots++;
		String name = shotBase + "-" + shots + ".png";
		try {
			Screenshot.grab(mc.gameDirectory, name, Ui.mainTarget(mc), 1, msg -> {});
			incident.shots.add(name);
			State.save();
		} catch (RuntimeException e) {
			LsContracts.LOG.warn("[lscontracts] AFK screenshot failed", e);
		}
	}

	// =====================================================================================
	// Chat: PvP state + what you got
	// =====================================================================================

	private static final Pattern FOUND = Pattern.compile("^\\[lightskies\\] • you found (?:an? |(\\d+)x? )?(.+?) from mining!");
	/** Tool passives: "Heavenly offering! 1x Rare Key, 2x Epic Key, +45,000☀ +750 XP". */
	private static final Pattern PROC = Pattern.compile("^\\[lightskies\\] • [a-z' ]{3,30}! (.*\\+[\\d,.]+[kmb]?☀.*)");
	private static final Pattern KEYALL = Pattern.compile("^\\[lightskies\\] • \\S+ used /keyall and gave everyone (.+)!");
	private static final Pattern BOSS = Pattern.compile("^\\[bosses\\] • rewards: (.+)");
	private static final Pattern PET = Pattern.compile("^\\[lightskies\\] • \\w+ pet dug up (.+?)!");
	private static final Pattern ITEM = Pattern.compile("(\\d+)x ([^,+(]+)");
	private static final Pattern CREDITS = Pattern.compile("\\+([\\d,.]+[kmb]?)☀");
	private static final Pattern XP = Pattern.compile("\\+([\\d,.]+[kmb]?) xp");

	/** Every chat line, normalised, before the chat filter (so hidden drops still count). */
	public static void onChat(String n) {
		if (n.startsWith("[lightskies] • you have enabled your pvp")) setPvp("on");
		else if (n.startsWith("[lightskies] • you have disabled your pvp")) setPvp("off");
		Session s = session;
		if (s == null) return;
		Matcher m;
		if ((m = FOUND.matcher(n)).find()) {
			s.items.merge(title(m.group(2)), m.group(1) != null ? Long.parseLong(m.group(1)) : 1L, Long::sum);
		} else if ((m = PROC.matcher(n)).find()) {
			items(s, m.group(1));
			money(s, m.group(1));
		} else if ((m = KEYALL.matcher(n)).find()) {
			items(s, m.group(1));
		} else if ((m = BOSS.matcher(n)).find()) {
			items(s, m.group(1));
		} else if ((m = PET.matcher(n)).find()) {
			s.items.merge(title(m.group(1).replaceFirst("^(an?|\\d+x?) ", "")), 1L, Long::sum);
		} else if (n.startsWith("[lightskies] • you ") || n.startsWith("[clan pursuit] • you ")) {
			money(s, n);
		}
	}

	private static void items(Session s, String text) {
		Matcher i = ITEM.matcher(text);
		while (i.find()) s.items.merge(title(i.group(2).trim()), Long.parseLong(i.group(1)), Long::sum);
	}

	private static void money(Session s, String text) {
		Matcher c = CREDITS.matcher(text);
		while (c.find()) s.credits += Math.max(0, Text.num(c.group(1)));
		Matcher x = XP.matcher(text);
		while (x.find()) s.xp += Math.max(0, Text.num(x.group(1)));
	}

	/** Trackers: the server's "+N XP" action bar for a mined block. */
	public static void onXp(long xp) {
		if (session != null) session.xp += xp;
	}

	private static void setPvp(String v) {
		if (v.equals(State.saved.pvp)) return;
		State.saved.pvp = v;
		State.save();
	}

	private static String pvpText() {
		String p = State.saved.pvp;
		return p == null || p.isEmpty() ? "unknown" : p;
	}

	// =====================================================================================
	// Session summary
	// =====================================================================================

	private static void finishSession(Minecraft mc, Session s, long now) {
		if (now - s.start < State.saved.afkSessionMinutes * 60_000L) return;
		State.AfkEntry e = new State.AfkEntry();
		e.at = now;
		e.kind = "session";
		LocalDateTime from = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(s.start), java.time.ZoneId.systemDefault());
		e.title = "AFK " + duration(now - s.start) + " (" + from.format(HM) + " - " + LocalDateTime.now().format(HM) + ")";
		String pvpNow = pvpText();
		e.lines.add("PvP " + (s.pvpStart.equals(pvpNow) ? pvpNow : s.pvpStart + " -> " + pvpNow)
				+ "   Hits: " + s.hits + "   Deaths: " + s.deaths);
		e.lines.add("+" + Text.fmt(s.xp) + " XP   +" + Text.fmt(s.credits) + "☀");
		if (!s.items.isEmpty()) {
			StringBuilder b = new StringBuilder("Got: ");
			s.items.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
					.forEach(en -> b.append(en.getValue()).append("x ").append(en.getKey()).append(", "));
			e.lines.add(b.substring(0, b.length() - 2));
		}
		Map<String, String> end = readBoard();
		for (var en : s.boardStart.entrySet()) {
			String after = end.get(en.getKey());
			if (after != null && !after.equals(en.getValue())) e.lines.add(en.getKey() + ": " + en.getValue() + " -> " + after);
		}
		add(e);
		if (mc.player != null) {
			mc.player.sendSystemMessage(Component.literal("[LS] Welcome back! " + e.title).withStyle(ChatFormatting.AQUA));
			for (String l : e.lines) mc.player.sendSystemMessage(Component.literal("  " + l).withStyle(ChatFormatting.GRAY));
		}
	}

	/** What you got so far in the current AFK session (null = not AFK). */
	public static List<String> current() {
		Session s = session;
		if (s == null) return null;
		List<String> out = new ArrayList<>();
		out.add("AFK now for " + duration(System.currentTimeMillis() - s.start) + "   PvP " + pvpText() + "   Hits: " + s.hits);
		out.add("+" + Text.fmt(s.xp) + " XP   +" + Text.fmt(s.credits) + "☀   " + s.items.values().stream().mapToLong(Long::longValue).sum() + " items");
		return out;
	}

	/** Sidebar lines like "Credits: 1.2M" -> label, value. */
	private static Map<String, String> readBoard() {
		Map<String, String> out = new LinkedHashMap<>();
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null) return out;
		Scoreboard sb = mc.level.getScoreboard();
		Objective obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (obj == null) return out;
		for (PlayerScoreEntry s : sb.listPlayerScores(obj)) {
			if (s.isHidden()) continue;
			String line = PlayerTeam.formatNameForTeam(sb.getPlayersTeam(s.owner()), s.ownerName()).getString().replaceAll("§.", "").trim();
			int colon = line.indexOf(':');
			if (colon <= 0) continue;
			String label = line.substring(0, colon).replaceFirst("^[^\\p{L}]+", "").trim();
			String value = line.substring(colon + 1).trim();
			if (label.isEmpty() || !value.matches(".*\\d.*")) continue;
			out.put(label, value);
		}
		return out;
	}

	// =====================================================================================

	private static void add(State.AfkEntry e) {
		State.saved.afkLog.add(e);
		while (State.saved.afkLog.size() > KEEP) State.saved.afkLog.remove(0);
		State.save();
	}

	private static String fmtHearts(float hp) {
		return hp <= 0 ? "?" : String.format(Locale.ROOT, "%.1f❤", hp / 2f);
	}

	private static String title(String s) {
		StringBuilder b = new StringBuilder();
		for (String w : s.trim().split("\\s+")) {
			if (w.isEmpty()) continue;
			if (b.length() > 0) b.append(' ');
			b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
		}
		return b.toString();
	}

	static String duration(long ms) {
		long m = ms / 60_000;
		return m >= 60 ? (m / 60) + "h " + (m % 60) + "m" : m + "m";
	}

	/** Folder the screenshots go to. */
	public static File shotsDir() {
		return new File(Minecraft.getInstance().gameDirectory, "screenshots");
	}
}
