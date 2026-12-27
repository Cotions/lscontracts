package dev.lscontracts;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Hides chat spam. For now: other people's small coinflip results
 * ("[COINFLIP] • A defeated B in a coinflip and won 1.99M☀!").
 * Coinflips you're in, and big ones, still show.
 */
public final class ChatFilter {
	private ChatFilter() {}

	private static final Pattern COINFLIP = Pattern.compile("^\\[coinflip\\] • (\\S+) defeated (\\S+) in a coinflip and won ([\\d.,]+[kmb]?)\\s*([☀¢])");

	/** "[RARE FIND] • name has found a Fortunate Rune from mining! (...)". */
	private static final Pattern RARE_FIND = Pattern.compile("^\\[rare find\\] • \\S+ has found an? (.+?) from ");
	/** "[LS CRATES] • name won 1x A, 2x B from a Seraph's Cache crate!" (or "won Scholar Rune from ..."). */
	private static final Pattern CRATE = Pattern.compile("^\\[ls crates\\] • \\S+ won (.+?) from an? ");

	/** "Relic Pet dug up X!": hidden only when X is on the common lists; good finds and other pets still show. */
	private static final Pattern PET_PROC = Pattern.compile("^\\[lightskies\\] • relic pet dug up (.+?)!");

	/** ClientReceiveMessageEvents.ALLOW_GAME: false = hide this line. */
	public static boolean allow(Component message, boolean overlay) {
		if (overlay || !LsContracts.onLightSkies()) return true;
		String n = Text.norm(message.getString()).replaceFirst("^\\[\\d{1,2}:\\d{2}(:\\d{2})?\\] ", "");
		AfkWatch.onChat(n);
		var self = Minecraft.getInstance().player;
		Money.onChat(n, self == null ? "" : self.getName().getString(), System.currentTimeMillis());
		if (ClanChat.onHelp(n)) return false;
		if (!Callouts.allow(n)) return false;
		if (!VaultSwitch.allow(n)) return false;
		if (State.saved.filterDrops && onlyHiddenDrops(n)) return false;
		if (State.saved.filterAnnouncements && isServerPromo(n)) return false;
		if (State.saved.filterPetProcs) {
			Matcher p = PET_PROC.matcher(n);
			if (p.find() && (hidden(p.group(1)) || inList(State.saved.relicHidden, p.group(1)))) return false;
		}
		if (!State.saved.filterCoinflips) return true;
		Matcher m = COINFLIP.matcher(n);
		if (!m.find()) return true;
		Minecraft mc = Minecraft.getInstance();
		String me = mc.player == null ? "" : mc.player.getName().getString().toLowerCase(java.util.Locale.ROOT);
		if (m.group(1).equals(me) || m.group(2).equals(me)) return true;
		long amount = Text.num(m.group(3));
		if (amount < 0) return true;
		long min = m.group(4).equals("☀") ? State.saved.coinflipMinCredits : State.saved.coinflipMinCoins;
		return amount >= min;
	}

	private static boolean isServerPromo(String n) {
		if (n.contains("»")) return false; // player chat
		if (n.contains("to win ") || n.contains("store purchase") || n.contains("say 'gg'")) return false;
		if (n.contains("report a bug!") && n.contains("reporting any bug")) return true;
		if (n.contains("looking for staff!") && n.contains("staff applications")) return true;
		if (n.contains("join our discord server!") && n.contains("discord.gg/lightskies")) return true;
		if (n.contains("simple voice chat") && n.contains("download link")) return true;
		return n.contains("click this message or join @ discord.gg/lightskies")
				|| n.contains("click this message for the download link!");
	}

	private static boolean onlyHiddenDrops(String n) {
		Matcher m = RARE_FIND.matcher(n);
		if (m.find()) return hidden(m.group(1));
		m = CRATE.matcher(n);
		if (!m.find()) return false;
		for (String part : m.group(1).split(", ")) {
			if (!hidden(part.replaceFirst("^\\d+x ", ""))) return false; // something worth seeing in there
		}
		return true;
	}

	private static boolean hidden(String item) {
		return inList(State.saved.hiddenDrops, item);
	}

	private static boolean inList(java.util.List<String> list, String item) {
		String i = item.trim();
		for (String h : list) if (i.equalsIgnoreCase(h.trim())) return true;
		return false;
	}
}
