package dev.lscontracts;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;

/** Updates the cached lists from the server's own system messages. */
public final class ChatWatcher {
	private ChatWatcher() {}

	// Messages are normalised first (small caps to ASCII, lower case).
	private static final Pattern FOUND = Pattern.compile("^\\[lightskies\\] • you have found an? (\\w+) contract");
	private static final Pattern DONE = Pattern.compile("^\\[lightskies\\] • you have completed an? (\\w+) contract");
	private static final Pattern PURSUIT = Pattern.compile("^\\[clan pursuit\\] • you completed a clan pursuit and earned \\+(\\d+)");

	public static void onGame(Component message, boolean overlay) {
		if (!LsContracts.onLightSkies()) return;
		if (overlay) {
			Trackers.onActionBar(message.getString());
			return;
		}
		String n = Text.norm(message.getString());
		// Some setups prefix a timestamp like "[23:41:29] ".
		n = n.replaceFirst("^\\[\\d{1,2}:\\d{2}(:\\d{2})?\\] ", "");

		if (Bosses.onChat(n, message.getString())) return;
		Daily.onChat(n);

		if (n.startsWith("[lightskies] • buried treasure!")) {
			// Tool passive (e.g. Marks The Spot) paid out. Skipped if the spawn popup already reset it.
			Trackers.toolProc(false);
			return;
		}

		Matcher m = FOUND.matcher(n);
		if (m.find()) {
			Entry e = new Entry();
			e.type = TaskType.guess(m.group(1));
			e.name = e.type.label + " Contract";
			e.task = "new - open /contracts";
			State.saved.contracts.add(e);
			State.save();
			SilentRefresh.request(true);
			return;
		}
		m = DONE.matcher(n);
		if (m.find()) {
			TaskType t = TaskType.guess(m.group(1));
			removeBest(State.saved.contracts, t, n.substring(m.end()));
			State.save();
			return;
		}
		m = PURSUIT.matcher(n);
		if (m.find()) {
			removeBest(State.saved.pursuits, null, "+" + m.group(1));
			State.save();
			SilentRefresh.request(false); // a new pursuit takes its place
		}
	}

	/**
	 * Removes the finished entry. Prefers one whose reward text matches the message
	 * (the server repeats the rewards / points), then the one closest to done.
	 */
	private static void removeBest(List<Entry> list, TaskType type, String hint) {
		String h = hint.replaceAll("[^0-9a-z+ ]", " ").replaceAll("\\s+", " ").trim();
		Entry best = null;
		double bestScore = -1;
		for (Entry e : list) {
			if (type != null && e.type != type) continue;
			double score = e.ratio(State.counter(e.type));
			if (!e.known()) score = -0.5; // placeholders last
			String r = e.rewards.replaceAll("[^0-9a-z+ ]", " ").replaceAll("\\s+", " ").trim();
			if (!r.isEmpty() && !h.isEmpty() && (h.contains(r) || firstToken(h).equals(firstToken(r)))) score += 10;
			if (score > bestScore) {
				bestScore = score;
				best = e;
			}
		}
		if (best != null) list.remove(best);
	}

	private static String firstToken(String s) {
		int i = s.indexOf(' ');
		return i < 0 ? s : s.substring(0, i);
	}
}
