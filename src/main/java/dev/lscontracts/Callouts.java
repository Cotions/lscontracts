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

	/**
	 * Other clan members' boss mods: "[clan chat] • Name ✶ : fire dragon is spawning in 60 seconds",
	 * sometimes with "multiverse lazy [fr] » [bosses] • " before the boss name.
	 */
	static final Pattern OTHER_MOD = Pattern.compile("^\\[clan chat\\] • @?(\\S+)[^:]* : (?:[^:]*» \\[bosses\\] • )?([a-z' ]+) is spawning in (?:\\d+ seconds?|(?:1|one|a) minute)[.!]?\\s*$");

	private static final CalloutTurns turns = new CalloutTurns(new Random());
	/** Someone (or you) talking in clan chat, not the server's "clan chat enabled/disabled". */
	static final Pattern CLAN_LINE = Pattern.compile("^\\[clan chat\\] • @?\\S+[^:]* : ");
	/** The server's answer to /cc without a clan (after its red cross icon). */
	static final Pattern NO_CLAN = Pattern.compile("^(?:\\[\\S+\\] |\\S )?you must be in a clan to use this command!");

	private static void setInClan(boolean in) {
		if (Minecraft.getInstance().player == null) return;
		if (in ? State.saved.inClan.add(Relics.me()) : State.saved.inClan.remove(Relics.me())) State.save();
	}

	/** Callouts lost in a row; after two we stop until clan chat shows up again. */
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
		if (!State.saved.inClan.contains(Relics.me())) return;
		long now = System.currentTimeMillis();
		// The server refuses commands in combat. With clan mode on the callout goes out as normal chat, which still works.
		boolean blocked = SilentRefresh.inCombat() && !ClanChat.clanModeOn();
		String me = mc.player.getName().getString();
		for (Bosses.Boss b : Bosses.BOSSES.values()) {
			String area = b.area.toLowerCase(Locale.ROOT);
			if (turns.lost(area, now) && ++lost >= 2) {
				LsContracts.LOG.info("[lscontracts] boss callouts don't show up in clan chat: stopped until clan chat is seen again");
				setInClan(false);
				return;
			}
			if (b.alive || b.since <= 0 || !on(b.area) || !Bosses.showRow(b)) continue;
			if (blocked) continue; // sent when combat ends, if there's still time
			long left = b.respawnSec - (now - b.since) / 1000;
			if (!turns.due(area, left, me, now)) continue;
			String name = b.whichUnknown && b.partner != null ? "Archangel" : b.name;
			CommandGate.send(State.saved.clanChatSendCommand + " Boss alert: " + name + " in " + left + "s (" + b.area + ")");
		}
	}

	/** Every chat line, normalised. False = a second callout for the same spawn: hide it. */
	static boolean allow(String n) {
		if (NO_CLAN.matcher(n).find()) setInClan(false);
		else if (CLAN_LINE.matcher(n).find()) {
			lost = 0;
			setInClan(true);
		}
		Matcher m = LINE.matcher(n);
		if (m.find()) {
			return turns.heard(m.group(2), m.group(1), false, System.currentTimeMillis());
		}
		m = OTHER_MOD.matcher(n);
		if (!m.find()) return true;
		Bosses.Boss b = Bosses.find(m.group(2));
		return b == null || turns.heard(b.area.toLowerCase(Locale.ROOT), m.group(1), true, System.currentTimeMillis());
	}
}
