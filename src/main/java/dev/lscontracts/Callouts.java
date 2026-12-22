package dev.lscontracts;

import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;

/**
 * Tells your clan about a boss a minute before it spawns: "/cc Boss alert: Witch Queen in 60s (Overworld)".
 * Off until you turn it on. Only one person with the mod sends it, see CalloutTurns.
 */
public final class Callouts {
	private Callouts() {}

	/** "[clan chat] • Name 👑 : boss alert: witch queen in 60s (overworld)", normalised. */
	static final Pattern LINE = Pattern.compile("^\\[clan chat\\] • @?(\\S+)[^:]* : boss alert: .+? in \\d+s \\(([a-z' ]+)\\)");

	private static final CalloutTurns turns = new CalloutTurns(new Random());
	/** Callouts lost in a row; after two we stop until you rejoin or one shows up. */
	private static int lost;
	private static int tick;

	static void onJoin() {
		turns.reset();
		lost = 0;
	}

	static boolean on(String area) {
		for (String a : State.saved.calloutMutedAreas) if (a.equalsIgnoreCase(area)) return false;
		return true;
	}

	static void toggle(String area) {
		if (on(area)) State.saved.calloutMutedAreas.add(area);
		else State.saved.calloutMutedAreas.removeIf(a -> a.equalsIgnoreCase(area));
		State.save();
	}

	static void tick(Minecraft mc) {
		if (!State.saved.bossCallouts || mc.player == null || !LsContracts.onLightSkies() || ++tick % 5 != 0) return;
		long now = System.currentTimeMillis();
		String me = mc.player.getName().getString();
		for (Bosses.Boss b : Bosses.BOSSES.values()) {
			String area = b.area.toLowerCase(Locale.ROOT);
			if (turns.lost(area, now) && ++lost == 2)
				LsContracts.LOG.info("[lscontracts] boss callouts don't show up in clan chat: stopped until you rejoin");
			if (lost >= 2) return;
			if (b.alive || b.since <= 0 || !on(b.area) || !Bosses.showRow(b)) continue;
			long left = b.respawnSec - (now - b.since) / 1000;
			if (!turns.due(area, left, me, now)) continue;
			String name = b.whichUnknown && b.partner != null ? "Archangel" : b.name;
			CommandGate.send(State.saved.clanChatSendCommand + " Boss alert: " + name + " in " + left + "s (" + b.area + ")");
		}
	}

	/** Every chat line, normalised. False = a second callout for the same spawn: hide it. */
	static boolean allow(String n) {
		Matcher m = LINE.matcher(n);
		if (!m.find()) return true;
		lost = 0;
		return turns.heard(m.group(2), m.group(1), System.currentTimeMillis());
	}
}
