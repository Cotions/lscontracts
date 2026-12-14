package dev.lscontracts;

import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;

/**
 * Keeps commands spaced out so LightSkies doesn't kick you with
 * "Woah there, slow down! You're sending commands too fast."
 *
 * Every command goes through here: ones you type, hotkeys, the hidden contract/pursuit
 * refresh, the clan chat button, and other mods that send commands the normal way.
 * If a command comes too soon after the last one, it waits in a short queue and is
 * sent as soon as the gap has passed, in the same order. Nothing is ever sent twice.
 */
public final class CommandGate {
	private CommandGate() {}

	private static final int MAX_QUEUED = 5;

	private static final Deque<String> queue = new ArrayDeque<>();
	private static long lastSentAt;
	/** True while we re-send a queued command, so it isn't queued again. */
	private static boolean releasing;

	/** How long until a command would go out right away (0 = now). */
	public static long waitMs() {
		if (gapMs() == 0) return 0;
		return Math.max(0, gapMs() - (System.currentTimeMillis() - lastSentAt));
	}

	public static int queued() {
		return queue.size();
	}

	public static boolean isReleasing() {
		return releasing;
	}

	private static long gapMs() {
		return Math.max(0, State.saved.commandGapMs);
	}

	/** ClientSendMessageEvents.ALLOW_COMMAND: false = held back (queued or dropped). */
	public static boolean allow(String command) {
		if (releasing || gapMs() == 0 || !LsContracts.onLightSkies()) return true;
		long now = System.currentTimeMillis();
		if (queue.isEmpty() && now - lastSentAt >= gapMs()) return true;
		Minecraft mc = Minecraft.getInstance();
		if (queue.size() >= MAX_QUEUED) {
			if (mc.player != null) mc.player.sendOverlayMessage(Component.literal("Too many commands at once, skipped /" + command));
			return false;
		}
		queue.addLast(command);
		return false;
	}

	/** ClientSendMessageEvents.COMMAND: a command actually went out. */
	public static void onSent(String command) {
		lastSentAt = System.currentTimeMillis();
	}

	/** Send a command through the gate (queued if it's too soon). */
	public static void send(String command) {
		Minecraft mc = Minecraft.getInstance();
		ClientPacketListener conn = mc.getConnection();
		if (conn == null || mc.player == null || command == null || command.isBlank()) return;
		conn.sendCommand(command.startsWith("/") ? command.substring(1) : command);
	}

	public static void tick(Minecraft mc) {
		if (queue.isEmpty()) return;
		ClientPacketListener conn = mc.getConnection();
		if (conn == null || mc.player == null) {
			queue.clear();
			return;
		}
		if (System.currentTimeMillis() - lastSentAt < gapMs()) return;
		String next = queue.pollFirst();
		releasing = true;
		try {
			conn.sendCommand(next);
		} finally {
			releasing = false;
		}
	}

	/** No command waiting and none sent in the last {@code ms}: safe for background sends. */
	public static boolean quietFor(long ms) {
		return queue.isEmpty() && System.currentTimeMillis() - lastSentAt >= ms;
	}

	public static void reset() {
		queue.clear();
	}
}
