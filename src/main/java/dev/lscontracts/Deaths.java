package dev.lscontracts;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Remembers how you died, so you can see it later (e.g. after being AFK).
 *
 * The server often says who killed you only above the hotbar, where it disappears.
 * This keeps that text: it goes into chat (only you see it), flashes on screen,
 * and the last 30 are listed in the mod menu under "Deaths".
 */
public final class Deaths {
	private Deaths() {}

	private static final int KEEP = 30;
	private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);

	/** Vanilla-style death lines about you ("cotions was slain by X", "cotions fell ..."). */
	private static final String VERBS = "(was (slain|killed|shot|thrown|struck|blown|pricked|squashed|squished|pummeled|fireballed|impaled|skewered|poked|stung|obliterated|doomed|frozen|burnt|roasted|burned|impatient|stabbed)"
			+ "|fell|died|burned|drowned|blew up|hit the ground|starved|suffocated|withered|froze|tried to swim|went up in flames|walked into|experienced|discovered|didn't want|left the confines)";

	/** Text above the hotbar / title that talks about your death. */
	private static final Pattern BAR = Pattern.compile("killed by|slain by|you died|you were killed|killed you|you have died|you got killed|murdered by|eliminated by");

	private static long lastAt;
	private static String lastText = "";

	/** Most recent action bar / title (any text), for working out a cause when we only notice the death itself. */
	private static String recentBar = "";
	private static long recentBarAt;

	private static boolean wasDead;
	private static int deadTicks;

	/** Chat lines (normalised + original). */
	public static void onChat(String n, String original) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		String me = mc.player.getName().getString().toLowerCase(Locale.ROOT);
		if (me.isEmpty() || n.startsWith("[ls] ")) return; // [LS] = our own line
		// Death lines may have a prefix like "✖ [MVP+] " before the name.
		int at = n.indexOf(me + " ");
		if (at < 0 || at > 24) return;
		String rest = n.substring(at + me.length() + 1);
		if (!rest.matches("^" + VERBS + ".*")) return;
		if (n.contains("»") || n.contains(": ")) return; // someone's chat message, not a death line
		String c = clean(original);
		record(c.substring(Math.max(0, c.toLowerCase(Locale.ROOT).indexOf(me))), false);
	}

	/** Action bar, title and subtitle text. */
	public static void onBar(String text) {
		String n = Text.norm(text);
		if (n.isEmpty()) return;
		recentBar = clean(text);
		recentBarAt = System.currentTimeMillis();
		// "You died recently! You can go back in 21s" counts down every second: not a new death.
		if (BAR.matcher(n).find() && !n.contains("recently") && !n.contains("go back in")) record(recentBar, true);
	}

	/** Notices the death itself (health hit 0), in case no message said why. */
	public static void tick(Minecraft mc) {
		if (mc.player == null) {
			wasDead = false;
			return;
		}
		boolean dead = mc.player.getHealth() <= 0 || mc.player.isDeadOrDying();
		if (dead && !wasDead) deadTicks = 0;
		wasDead = dead;
		if (dead && ++deadTicks == 20) {
			long now = System.currentTimeMillis();
			if (now - lastAt < 4000) return; // a message already told us
			String cause = now - recentBarAt < 3000 && !recentBar.isBlank() ? recentBar : "no cause shown";
			record("You died (" + cause + ")", true);
		}
	}

	private static void record(String text, boolean addChatLine) {
		long now = System.currentTimeMillis();
		if (text.equals(lastText) && now - lastAt < 5000) return;
		if (now - lastAt < 1500) return; // one death, several messages: keep the first
		lastText = text;
		lastAt = now;

		State.Death d = new State.Death();
		d.at = now;
		d.text = text;
		State.saved.deaths.add(d);
		while (State.saved.deaths.size() > KEEP) State.saved.deaths.remove(0);
		State.save();

		if (!State.saved.alertDeaths) return;
		Minecraft mc = Minecraft.getInstance();
		if (addChatLine && mc.player != null) {
			mc.player.sendSystemMessage(Component.literal("[LS] ☠ " + time(now) + " ").withStyle(ChatFormatting.RED)
					.append(Component.literal(text).withStyle(ChatFormatting.GRAY)));
		}
		Alerts.flash("YOU DIED", text, Alerts.RED);
	}

	static String time(long ms) {
		return LocalTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(HM);
	}

	private static String clean(String s) {
		return s.replaceAll("§.", "").replaceFirst("^\\[\\d{1,2}:\\d{2}(:\\d{2})?\\] ", "").trim();
	}
}
