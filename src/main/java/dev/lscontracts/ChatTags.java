package dev.lscontracts;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket;

/**
 * Chat [tags] the server swaps for your stats ([bal] becomes your balance, [i] your held item...).
 * They're added to the game's own chat suggestions, so typing "[b" pops up [bal] like a player name.
 * Tags you use that the server replaces are remembered and suggested too.
 */
public final class ChatTags {
	private ChatTags() {}

	/** Seen working in chat (someone asked for it and got the stat back). */
	private static final List<String> BUILT_IN = List.of(
			"[item]", "[i]", "[offhand]", "[helm]",
			"[bal]", "[credits]", "[tokens]", "[dice]", "[multi]",
			"[fortune]", "[luck]", "[dmg]", "[prot]", "[health]", "[speed]",
			"[pt]", "[mined]", "[mobs]", "[kills]", "[pursuits]",
			"[victor]", "[champion]");

	private static final Pattern TAG = Pattern.compile("\\[([a-z]{1,20})\\]");

	/** What we added to the game's list, so it can be taken back out. */
	private static final Set<String> added = new LinkedHashSet<>();
	private static ClientPacketListener addedTo;

	/** Tags in the message you just sent, waiting for the server's copy of it. */
	private static List<String> pending = List.of();
	private static long pendingAt;

	public static List<String> all() {
		Set<String> s = new LinkedHashSet<>(BUILT_IN);
		s.addAll(State.saved.chatTagsLearned);
		return new ArrayList<>(s);
	}

	/** Keeps the game's suggestion list in step with the setting (cheap: only acts on change). */
	public static void tick(Minecraft mc) {
		ClientPacketListener conn = mc.getConnection();
		if (conn == null) {
			added.clear();
			addedTo = null;
			return;
		}
		if (conn != addedTo) added.clear(); // new connection starts with an empty list
		addedTo = conn;
		List<String> want = State.saved.chatTagSuggest && LsContracts.onLightSkies() ? all() : List.of();
		if (added.equals(new LinkedHashSet<>(want))) return;
		List<String> remove = new ArrayList<>(added);
		remove.removeAll(want);
		List<String> add = new ArrayList<>(want);
		add.removeAll(added);
		if (!remove.isEmpty()) Gfx.chatCompletions(conn, ClientboundCustomChatCompletionsPacket.Action.REMOVE, remove);
		if (!add.isEmpty()) Gfx.chatCompletions(conn, ClientboundCustomChatCompletionsPacket.Action.ADD, add);
		added.clear();
		added.addAll(want);
	}

	/** You sent a chat message: note any [tags] we don't know yet. */
	public static void onSend(String message) {
		List<String> fresh = new ArrayList<>();
		Matcher m = TAG.matcher(message.toLowerCase(Locale.ROOT));
		List<String> known = all();
		while (m.find()) if (!known.contains(m.group())) fresh.add(m.group());
		pending = fresh;
		pendingAt = System.currentTimeMillis();
	}

	/** n = normalized chat line. Your own line came back: tags the server swapped out are real. */
	public static void onChat(String n, String playerName) {
		if (pending.isEmpty() || System.currentTimeMillis() - pendingAt > 5000 || playerName == null) return;
		String me = playerName.toLowerCase(Locale.ROOT);
		int at = n.indexOf(" " + me + " ");
		int arrow = n.indexOf("» ");
		if (at < 0 || arrow < at) return;
		String body = n.substring(arrow + 2);
		boolean changed = false;
		for (String t : pending) {
			if (!body.contains(t) && !State.saved.chatTagsLearned.contains(t)) {
				State.saved.chatTagsLearned.add(t);
				changed = true;
			}
		}
		pending = List.of();
		if (changed) State.save();
	}
}
