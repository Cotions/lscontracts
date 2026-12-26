package dev.lscontracts;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;

/** Daily (/daily) and rank (/claim) reward reminders and optional auto-claiming. */
public final class Daily {
	private Daily() {}

	private static final Pattern DAILY_IN = Pattern.compile("daily reward ready in (?:(\\d+)h)? ?(?:(\\d+)m)?");
	private static final Pattern DAILY_CLAIMED = Pattern.compile("^\\[lightskies\\] • you have (?:auto-)?claimed your day \\d+ rewards?");
	private static final Pattern CLAIM_OK = Pattern.compile("^\\[lightskies\\] • you claimed your [a-z0-9+ ]+ reward!");
	private static final Pattern CLAIM_WAIT = Pattern.compile("^(?:\\[red_x[^\\]]*\\]|[^a-z0-9\\[]*) ?you can claim again in (?:(\\d+)d)? ?(?:(\\d+)h)? ?(?:(\\d+)m)? ?(?:(\\d+)s)?");
	private static final Pattern CLAIM_NO_PERM = Pattern.compile("^(?:\\[red_x[^\\]]*\\]|[^a-z0-9\\[]*) ?you need the [a-z0-9+ ]+ rank or higher to use /claim");
	private static final Pattern KEYALL_WAIT = Pattern.compile("^(?:\\[red_x[^\\]]*\\]|[^a-z0-9\\[]*) ?.*(?:keyall|again in|cooldown|wait).*?(?:(\\d+)d)? ?(?:(\\d+)h)? ?(?:(\\d+)m)? ?(?:(\\d+)s)?");
	private static final Pattern KEYALL_NO_PERM = Pattern.compile("^(?:\\[red_x[^\\]]*\\]|[^a-z0-9\\[]*) ?(?:you need the [a-z0-9+ ]+ rank or higher to use /keyall|you (?:don't|do not) have permission|you must be [a-z0-9+ ]+ rank)");

	private static final long BANNER_MS = 10_000;
	private static final long JOIN_DELAY_MS = 5_000;
	private static final long RETRY_MS = 5 * 60_000L;
	private static final long REPLY_WINDOW_MS = 5_000;
	private static final long DAY_MS = 24 * 3600_000L;

	private static long bannerUntil;
	private static long joinedAt;
	private static long lastDailyTry;
	private static long lastClaimTry;
	private static long lastKeyallTry;

	public static void onJoin() {
		joinedAt = System.currentTimeMillis();
		lastDailyTry = 0;
		lastClaimTry = 0;
		lastKeyallTry = 0;
	}

	/** Called when the user toggles Auto /claim on so a newly ranked account can retry immediately. */
	public static void resetClaimForMe() {
		String me = Relics.me();
		if (me.isEmpty()) return;
		State.saved.claimNoPerm.remove(me);
		State.saved.claimReadyAt.remove(me);
		lastClaimTry = 0;
		State.save();
	}

	/** Called when the user toggles Auto /keyall on so a newly ranked account can retry immediately. */
	public static void resetKeyallForMe() {
		String me = Relics.me();
		if (me.isEmpty()) return;
		State.saved.keyallNoPerm.remove(me);
		State.saved.keyallReadyAt.remove(me);
		lastKeyallTry = 0;
		State.save();
	}

	public static void onChat(String n) {
		long now = System.currentTimeMillis();
		if (n.contains("daily reward is ready")) {
			State.saved.dailyReadyAt = now;
			State.saved.dailyAlerted = false;
			State.save();
			return;
		}
		if (DAILY_CLAIMED.matcher(n).find()) {
			State.saved.dailyReadyAt = now + DAY_MS;
			State.saved.dailyAlerted = false;
			State.save();
			return;
		}
		Matcher m = DAILY_IN.matcher(n);
		if (m.find() && (m.group(1) != null || m.group(2) != null)) {
			long h = m.group(1) != null ? Long.parseLong(m.group(1)) : 0;
			long min = m.group(2) != null ? Long.parseLong(m.group(2)) : 0;
			// Server rounds down to the minute; add one so we never alert or claim early.
			State.saved.dailyReadyAt = now + (h * 60 + min + 1) * 60_000L;
			State.saved.dailyAlerted = false;
			State.save();
			return;
		}

		String me = Relics.me();
		if (me.isEmpty()) return;

		if (CLAIM_OK.matcher(n).find()) {
			State.saved.claimNoPerm.remove(me);
			// Default 24h; if this rank has a longer cooldown, the next check learns the exact remaining time.
			State.saved.claimReadyAt.put(me, now + DAY_MS);
			State.save();
			return;
		}
		if (CLAIM_NO_PERM.matcher(n).find()) {
			State.saved.claimNoPerm.add(me);
			State.save();
			return;
		}
		Matcher cm = CLAIM_WAIT.matcher(n);
		if (cm.find() && (cm.group(1) != null || cm.group(2) != null || cm.group(3) != null || cm.group(4) != null)) {
			long waitMs = parseDurationMs(cm);
			State.saved.claimNoPerm.remove(me);
			State.saved.claimReadyAt.put(me, now + waitMs);
			State.save();
			return;
		}

		// /keyall responses
		Minecraft mc = Minecraft.getInstance();
		String myName = mc.player != null ? mc.player.getName().getString().toLowerCase(java.util.Locale.ROOT) : "";
		if (!myName.isEmpty() && n.startsWith("[lightskies] • " + myName + " used /keyall")) {
			State.saved.keyallNoPerm.remove(me);
			State.saved.keyallReadyAt.put(me, now + DAY_MS);
			State.save();
			return;
		}
		boolean recentKeyall = lastKeyallTry > 0 && now - lastKeyallTry < REPLY_WINDOW_MS;
		if (n.contains("/keyall") || recentKeyall) {
			if (KEYALL_NO_PERM.matcher(n).find()) {
				State.saved.keyallNoPerm.add(me);
				State.save();
				return;
			}
			Matcher km = KEYALL_WAIT.matcher(n);
			if (km.find() && (km.group(1) != null || km.group(2) != null || km.group(3) != null || km.group(4) != null)) {
				long waitMs = parseDurationMs(km);
				State.saved.keyallNoPerm.remove(me);
				State.saved.keyallReadyAt.put(me, now + waitMs);
				State.save();
			}
		}
	}

	private static long parseDurationMs(Matcher m) {
		long d = m.group(1) != null ? Long.parseLong(m.group(1)) : 0;
		long h = m.group(2) != null ? Long.parseLong(m.group(2)) : 0;
		long min = m.group(3) != null ? Long.parseLong(m.group(3)) : 0;
		long sec = m.group(4) != null ? Long.parseLong(m.group(4)) : 0;
		long buffer = (d > 0 || h > 0 || min > 0) ? 60_000L : 5_000L;
		return ((d * 24 + h) * 3600 + min * 60 + sec) * 1000L + buffer;
	}

	public static void tick(Minecraft mc) {
		State.Saved s = State.saved;
		if (mc.player == null) return;
		long now = System.currentTimeMillis();

		if (s.dailyAlert && s.dailyReadyAt > 0 && !s.dailyAlerted && now >= s.dailyReadyAt) {
			s.dailyAlerted = true;
			State.save();
			bannerUntil = now + BANNER_MS;
			mc.getSoundManager().play(Gfx.uiSound(SoundEvents.NOTE_BLOCK_PLING, 1.2f));
		}

		if (joinedAt <= 0) joinedAt = now;
		if (now - joinedAt < JOIN_DELAY_MS) return;
		if (SilentRefresh.inCombat() || Ui.screen(mc) != null) return;

		if (s.autoDaily && s.dailyReadyAt > 0 && now >= s.dailyReadyAt && now - lastDailyTry >= RETRY_MS) {
			lastDailyTry = now;
			CommandGate.send("daily");
			return;
		}

		String me = Relics.me();
		if (s.autoClaim && !me.isEmpty() && !s.claimNoPerm.contains(me) && now - lastClaimTry >= RETRY_MS) {
			long readyAt = s.claimReadyAt.getOrDefault(me, 0L);
			if (readyAt <= 0 || now >= readyAt) {
				lastClaimTry = now;
				CommandGate.send("claim");
				return;
			}
		}

		if (s.autoKeyall && !me.isEmpty() && !s.keyallNoPerm.contains(me) && now - lastKeyallTry >= RETRY_MS) {
			long readyAt = s.keyallReadyAt.getOrDefault(me, 0L);
			if (readyAt <= 0 || now >= readyAt) {
				lastKeyallTry = now;
				CommandGate.send("keyall");
			}
		}
	}

	public static boolean bannerVisible() {
		return System.currentTimeMillis() < bannerUntil;
	}

	/** HUD line: "in 2:14:05" before, "READY" after; null when unknown. */
	public static String status() {
		long at = State.saved.dailyReadyAt;
		if (at <= 0) return null;
		long left = (at - System.currentTimeMillis()) / 1000;
		if (left <= 0) return "READY";
		return left >= 3600 ? (left / 3600) + "h " + (left % 3600) / 60 + "m" : Bosses.mmss(left);
	}
}
