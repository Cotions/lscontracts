package dev.lscontracts;

import java.util.Locale;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Clan chat you can see.
 *
 * Clan messages are just the server's "/cc <message>", typed in the chat box, so the text itself
 * shows where it goes: starts with "/cc " = clan, anything else = public.
 *  - The clan chat key (Z) opens the chat box with "/cc " already typed.
 *  - A Clan / Public button sits at the very start of the chat line; clicking it adds or
 *    removes "/cc " in front of what you typed.
 *
 * The server also has a sticky clan mode (/clan c) that it remembers between logins. While it's on,
 * "/cc <message>" doesn't go through and normal chat goes to the clan. We watch where your own
 * messages come back; when sticky mode turns out to be on, we turn it off once and re-send.
 */
public final class ClanChat {
	private ClanChat() {}

	private static final long ECHO_MS = 4000;
	private static final int BW = 44;

	/** Server's sticky clan mode: TRUE on, FALSE off, null = not known yet (fresh login). */
	private static Boolean serverOn;
	private static long pendingUntil;
	private static Button button;
	private static EditBox input;

	private static String clanEcho;
	private static long clanEchoAt;
	private static String plainEcho;
	private static long plainEchoAt;
	private static String resendClan, resendPublic;
	/** True while we re-send, so the re-send isn't retried again. */
	private static boolean retrying;

	private static String prefix() {
		return "/" + State.saved.clanChatSendCommand + " ";
	}

	/** Clan chat key: open the chat box with "/cc " typed. */
	public static void openClanChat(Minecraft mc) {
		Ui.setScreen(mc, new ChatScreen(prefix(), false));
	}

	/** ClientSendMessageEvents.ALLOW_CHAT (normal, public messages). */
	public static boolean allowChat(String message) {
		if (!LsContracts.onLightSkies()) return true;
		String msg = message.trim();
		if (msg.isEmpty()) return true;
		if (Boolean.TRUE.equals(serverOn)) {
			// Meant for public, but sticky mode would send it to the clan: turn it off first.
			resendPublic = msg;
			turnStickyOff();
			return false;
		}
		plainEcho = Text.norm(msg);
		plainEchoAt = System.currentTimeMillis();
		return true;
	}

	/** ClientSendMessageEvents.COMMAND: a "/cc <message>" went out; watch for it in clan chat. */
	public static void onCommand(String command) {
		if (!LsContracts.onLightSkies()) return;
		String p = State.saved.clanChatSendCommand + " ";
		if (!command.toLowerCase(Locale.ROOT).startsWith(p.toLowerCase(Locale.ROOT))) return;
		String msg = command.substring(p.length()).trim();
		if (msg.isEmpty()) return;
		clanEcho = Text.norm(msg);
		clanEchoAt = System.currentTimeMillis();
		resendClan = retrying ? null : msg;
		retrying = false;
	}

	private static void sendClan(String msg) {
		retrying = true;
		CommandGate.send(State.saved.clanChatSendCommand + " " + msg);
	}

	private static void turnStickyOff() {
		long now = System.currentTimeMillis();
		if (now < pendingUntil) return;
		pendingUntil = now + 5000;
		CommandGate.send(State.saved.clanChatCommand);
		refreshButton();
	}

	/**
	 * While sticky mode is on, the server may answer a clan message with its CLAN COMMANDS help
	 * list instead of sending it. Hide the list, turn sticky mode off, re-send. True = hide.
	 */
	public static boolean onHelp(String n) {
		if (clanEcho == null || resendClan == null || !n.startsWith("clan commands")) return false;
		if (System.currentTimeMillis() - clanEchoAt > 10_000) return false;
		clanEcho = null;
		serverOn = true;
		turnStickyOff();
		return true;
	}

	/** Every chat line (normalized). Returns true if it was a sticky-mode confirmation. */
	public static boolean onChat(String n) {
		if (n.startsWith("[clan chat] • clan chat ")) {
			if (n.contains("clan chat enabled")) serverOn = true;
			else if (n.contains("clan chat disabled")) serverOn = false;
			else return false;
			pendingUntil = 0;
			if (Boolean.FALSE.equals(serverOn)) resendPending();
			refreshButton();
			return true;
		}
		watchEcho(n);
		return false;
	}

	/** Your own lines coming back tell us the mode (text isn't compared: the server can change it). */
	private static void watchEcho(String n) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || (clanEcho == null && plainEcho == null)) return;
		String me = mc.player.getName().getString().toLowerCase(Locale.ROOT);
		long now = System.currentTimeMillis();
		if (n.startsWith("[clan chat] • " + me + " ")) {
			if (clanEcho != null) {
				clanEcho = null; // the clan message worked, so sticky mode is off
				resendClan = null;
				setServer(false);
			} else if (now - plainEchoAt < 10_000) {
				plainEcho = null; // a normal message landed in clan chat: sticky mode is on
				setServer(true);
			}
			return;
		}
		int arrow = n.indexOf(" » ");
		if (arrow > 0 && plainEcho != null && now - plainEchoAt < 10_000 && (" " + n.substring(0, arrow) + " ").contains(" " + me + " ")) {
			plainEcho = null; // landed in public chat: sticky mode is off
			setServer(false);
		}
	}

	private static void setServer(boolean on) {
		serverOn = on;
		refreshButton();
	}

	private static void resendPending() {
		Minecraft mc = Minecraft.getInstance();
		if (resendClan != null) {
			String m = resendClan;
			resendClan = null;
			sendClan(m);
		}
		if (resendPublic != null && mc.player != null) {
			String m = resendPublic;
			resendPublic = null;
			plainEcho = Text.norm(m);
			plainEchoAt = System.currentTimeMillis();
			mc.player.connection.sendChat(m);
		}
	}

	public static void onJoin() {
		serverOn = null;
		pendingUntil = 0;
		retrying = false;
		clanEcho = plainEcho = resendClan = resendPublic = null;
	}

	/** Puts the Clan / Public button at the start of the chat line, and shifts the text box right. */
	public static void afterInit(Minecraft mc, Screen screen, int width, int height) {
		if (!(screen instanceof ChatScreen) || !LsContracts.onLightSkies()) return;
		Gfx.afterExtract(screen, g -> drawCooldown(mc, g, screen.height));
		if (!State.saved.clanChatButton) return;
		input = null;
		for (GuiEventListener c : screen.children()) {
			if (c instanceof EditBox e) { input = e; break; }
		}
		if (input == null) return;
		EditBox box = input;
		box.setX(box.getX() + BW + 2);
		box.setWidth(box.getWidth() - BW - 2);
		button = Button.builder(label(), b -> click(screen))
				.bounds(2, height - 14, BW, 12)
				.tooltip(Tooltip.create(Component.literal("Click to switch. Clan messages start with " + prefix().trim()
						+ " (key: \"Open clan chat\" in Controls).")))
				.build();
		Screens.getWidgets(screen).add(button);
		ScreenEvents.afterTick(screen).register(s -> {
			// The game hands focus to a clicked button after our click code runs; give it back to the
			// text box so Enter sends the message instead of pressing the button again.
			if (s.getFocused() == button && input != null) s.setFocused(input);
			refreshButton();
		});
	}

	/**
	 * "Watch out" line just above the chat box: a command sent now would wait this long
	 * (spacing that prevents the "sending commands too fast" kick), or the mod is busy reading a menu.
	 */
	private static void drawCooldown(Minecraft mc, net.minecraft.client.gui.GuiGraphicsExtractor g, int height) {
		long wait = CommandGate.waitMs();
		int queued = CommandGate.queued();
		Boolean busy = SilentRefresh.busy();
		String text;
		int color;
		if (queued > 0) {
			text = "Sending in " + String.format(Locale.ROOT, "%.1f", Math.max(wait, 50) / 1000.0) + "s (" + queued + " waiting)";
			color = 0xFFFBBF24;
		} else if (wait > 0) {
			text = "Command cooldown " + String.format(Locale.ROOT, "%.1f", wait / 1000.0) + "s";
			color = 0xFFF87171;
		} else if (busy != null) {
			text = "Reading " + (busy ? "contracts" : "pursuits") + "...";
			color = 0xFF9CA3AF;
		} else {
			return;
		}
		int y = height - 26;
		g.fill(2, y - 1, 2 + mc.font.width(text) + 4, y + 10, 0xAA000000);
		g.text(mc.font, text, 4, y + 1, color, true);
	}

	private static boolean inputIsClan() {
		return input != null && input.getValue().toLowerCase(Locale.ROOT).startsWith(prefix().toLowerCase(Locale.ROOT));
	}

	private static void click(Screen screen) {
		if (Boolean.TRUE.equals(serverOn)) {
			turnStickyOff();
		} else if (input != null) {
			String v = input.getValue();
			if (inputIsClan()) input.setValue(v.substring(prefix().length()));
			else input.setValue(prefix() + v.replaceFirst("^\\s+", ""));
			input.moveCursorToEnd(false);
		}
		if (input != null) screen.setFocused(input);
		refreshButton();
	}

	private static Component label() {
		if (System.currentTimeMillis() < pendingUntil) return Component.literal("...");
		if (Boolean.TRUE.equals(serverOn)) return Component.literal("§eClan!");
		return inputIsClan() ? Component.literal("§aClan") : Component.literal("§fPublic");
	}

	private static void refreshButton() {
		if (button != null) button.setMessage(label());
	}

	public static void tick() {
		long now = System.currentTimeMillis();
		if (pendingUntil != 0 && now >= pendingUntil) {
			pendingUntil = 0;
			refreshButton();
		}
		if (clanEcho != null && now - clanEchoAt > ECHO_MS) {
			// Our clan message never showed up: sticky mode is on. Turn it off, then re-send.
			clanEcho = null;
			if (resendClan != null) {
				serverOn = true;
				turnStickyOff();
			}
		}
	}
}
