package dev.lscontracts;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket;

/**
 * Chat [tags] the server swaps for your stats ([bal] becomes your balance, [i] your held item...).
 * They're added to the game's own chat suggestions, so typing "[b" pops up [bal] like a player name.
 * Tags you use that the server replaces are remembered and suggested too.
 */
public final class ChatTags {
	private ChatTags() {}

	/**
	 * Seen working in chat, or a good guess. A guess that turns out wrong (the server leaves it as
	 * plain text when you send it) is dropped from the list on its own: see onChat.
	 */
	private static final List<String> BUILT_IN = List.of(
			"[item]", "[i]", "[offhand]", "[helm]", "[helmet]", "[chest]", "[chestplate]",
			"[legs]", "[leggings]", "[boots]",
			"[bal]", "[credits]", "[tokens]", "[dice]", "[dices]", "[multi]",
			// [prot] = armor value ([armor] and [defense] stay as plain text).
			"[fortune]", "[luck]", "[dmg]", "[prot]", "[health]", "[speed]",
			"[pt]", "[mined]", "[mobs]", "[kills]", "[pursuits]",
			"[victor]", "[champion]", "[creditsgain]", "[xpgain]", "[lc]",
			// Boss kill counts: [lucifer] becomes "[Archangel Lucifer: 27☠]".
			"[witchqueen]", "[blackwidow]", "[sunkenadmiral]", "[michael]", "[lucifer]",
			"[firedragon]", "[glacialgolem]");

	private static final Pattern TAG = Pattern.compile("\\[([a-z]{1,20})\\]");

	/** What we added to the game's list, so it can be taken back out. */
	private static final Set<String> added = new LinkedHashSet<>();
	private static ClientPacketListener addedTo;

	/** Tags in the message you just sent, waiting for the server's copy of it. */
	private static List<String> pending = List.of();
	private static long pendingAt;

	/** Commands whose text is a chat message, so [tags] work in them too ("/cc hi [bal]"). */
	private static final List<String> MESSAGE_COMMANDS = List.of("msg", "tell", "w", "whisper", "m", "r", "reply", "me");

	public static List<String> all() {
		Set<String> s = new LinkedHashSet<>(BUILT_IN);
		s.addAll(State.saved.chatTagsLearned);
		s.removeAll(State.saved.chatTagsBad);
		return new ArrayList<>(s);
	}

	/** One line of the tags screen. builtIn = from the list above; hidden = not suggested. */
	public record Entry(String tag, boolean builtIn, boolean hidden) {}

	/** Built-in, learned/added and hidden tags, in that order. */
	public static List<Entry> everything() {
		Set<String> s = new LinkedHashSet<>(BUILT_IN);
		s.addAll(State.saved.chatTagsLearned);
		s.addAll(State.saved.chatTagsBad);
		List<Entry> out = new ArrayList<>();
		for (String t : s) out.add(new Entry(t, BUILT_IN.contains(t), State.saved.chatTagsBad.contains(t)));
		return out;
	}

	/** Adds a tag by hand ("dices", "[dices]"). Returns the tag, or null if it isn't a-z only. */
	public static String add(String raw) {
		String t = raw.trim().toLowerCase(Locale.ROOT).replace("[", "").replace("]", "").replace(" ", "");
		if (!t.matches("[a-z]{1,20}")) return null;
		t = "[" + t + "]";
		State.saved.chatTagsBad.remove(t);
		if (!BUILT_IN.contains(t) && !State.saved.chatTagsLearned.contains(t)) State.saved.chatTagsLearned.add(t);
		State.save();
		return t;
	}

	public static void setHidden(String tag, boolean hidden) {
		if (hidden) {
			if (!State.saved.chatTagsBad.contains(tag)) State.saved.chatTagsBad.add(tag);
		} else {
			State.saved.chatTagsBad.remove(tag);
			if (!BUILT_IN.contains(tag) && !State.saved.chatTagsLearned.contains(tag)) State.saved.chatTagsLearned.add(tag);
		}
		State.save();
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

	/** The server sent its own completion list (a SET wipes ours): forget what we added so tick() adds it again. */
	public static void onServerCompletions() {
		added.clear();
	}

	/**
	 * Chat box edited: if the word at the cursor starts with "[" and isn't closed yet, open the suggestion list
	 * right away. Vanilla only shows it on Tab for normal chat. Tab then fills the top match.
	 * Inside "/cc ..." (and /msg, /r...) the server has nothing to suggest, so the tag list is put in its place.
	 */
	public static void afterEdit(CommandSuggestions suggestions, EditBox input) {
		if (suggestions == null || input == null) return;
		if (!State.saved.chatTagSuggest || !LsContracts.onLightSkies()) return;
		String text = input.getValue();
		String before = text.substring(0, Math.min(input.getCursorPosition(), text.length()));
		int start = before.lastIndexOf(' ') + 1;
		String word = before.substring(start);
		if (!word.startsWith("[") || word.contains("]")) return;
		if (!text.startsWith("/")) {
			if (!suggestions.isVisible()) suggestions.showSuggestions(false);
			return;
		}
		int space = text.indexOf(' ');
		if (space < 0 || start <= space) return; // still typing the command name
		String cmd = text.substring(1, space).toLowerCase(Locale.ROOT);
		if (!cmd.equals(State.saved.clanChatSendCommand.toLowerCase(Locale.ROOT)) && !MESSAGE_COMMANDS.contains(cmd)) return;
		SuggestionsBuilder b = new SuggestionsBuilder(before, start);
		String typed = word.toLowerCase(Locale.ROOT);
		for (String t : all()) if (t.startsWith(typed)) b.suggest(t);
		var mine = b.buildFuture();
		((dev.lscontracts.mixin.CommandSuggestionsAccessor) suggestions).lscontracts$setPending(mine);
		suggestions.showSuggestions(false);
	}

	/** ClientSendMessageEvents.COMMAND: "/cc <message>" counts like chat for learning tags. */
	public static void onCommand(String command) {
		String p = State.saved.clanChatSendCommand.toLowerCase(Locale.ROOT) + " ";
		if (command.toLowerCase(Locale.ROOT).startsWith(p)) onSend(command.substring(p.length()));
	}

	/** You sent a chat message: note its [tags] to check against the server's copy. */
	public static void onSend(String message) {
		List<String> tags = new ArrayList<>();
		Matcher m = TAG.matcher(message.toLowerCase(Locale.ROOT));
		while (m.find()) if (!tags.contains(m.group())) tags.add(m.group());
		pending = tags;
		pendingAt = System.currentTimeMillis();
	}

	/**
	 * n = normalized chat line. Your own line came back: tags the server swapped out are real (learned),
	 * tags still there as plain text aren't (hidden from suggestions, even built-in ones).
	 */
	public static void onChat(String n, String playerName) {
		if (pending.isEmpty() || System.currentTimeMillis() - pendingAt > 5000 || playerName == null) return;
		String me = playerName.toLowerCase(Locale.ROOT);
		// Public: "... YourName [tag] » msg". Clan chat: "[clan chat] • YourName : msg".
		int at = (" " + n + " ").indexOf(" " + me + " ");
		if (at < 0) return;
		int arrow = n.indexOf("» ", at), colon = n.indexOf(" : ", at);
		String body;
		if (arrow >= 0 && (colon < 0 || arrow < colon)) body = n.substring(arrow + 2);
		else if (colon >= 0 && n.startsWith("[clan chat]")) body = n.substring(colon + 3);
		else return;
		boolean changed = false;
		for (String t : pending) {
			if (body.contains(t)) {
				changed |= State.saved.chatTagsLearned.remove(t);
				if (!State.saved.chatTagsBad.contains(t)) changed |= State.saved.chatTagsBad.add(t);
			} else {
				changed |= State.saved.chatTagsBad.remove(t);
				if (!BUILT_IN.contains(t) && !State.saved.chatTagsLearned.contains(t)) changed |= State.saved.chatTagsLearned.add(t);
			}
		}
		pending = List.of();
		if (changed) State.save();
	}
}
