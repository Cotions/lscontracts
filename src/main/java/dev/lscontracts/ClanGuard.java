package dev.lscontracts;

import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;

/**
 * Asks "are you sure?" before /clan leave (and /clan disband) is sent.
 * Nothing goes to the server unless you press Yes.
 */
public final class ClanGuard {
	private ClanGuard() {}

	private static final Pattern RISKY = Pattern.compile("^(clan|clans|c) (leave|disband)\\b.*");

	/** Confirmed command: let it through once. */
	private static String approved;
	/** Opened on the next tick, after the chat box has closed. */
	private static String pending;

	/** ClientSendMessageEvents.ALLOW_COMMAND (registered before CommandGate): false = held for confirmation. */
	public static boolean allow(String command) {
		if (!LsContracts.onLightSkies() || CommandGate.isReleasing()) return true;
		String c = command.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
		if (!RISKY.matcher(c).matches()) return true;
		if (command.equals(approved)) {
			approved = null;
			return true;
		}
		pending = command;
		return false;
	}

	public static void tick(Minecraft mc) {
		if (pending == null || Ui.screen(mc) != null) return;
		String cmd = pending;
		pending = null;
		boolean disband = cmd.toLowerCase(Locale.ROOT).contains("disband");
		Ui.setScreen(mc, new ConfirmScreen(yes -> {
			Ui.setScreen(mc, null);
			if (yes) {
				approved = cmd;
				CommandGate.send(cmd);
			}
		}, Component.literal(disband ? "Disband your clan?" : "Leave your clan?"),
				Component.literal("This sends /" + cmd + " to the server.")));
	}
}
