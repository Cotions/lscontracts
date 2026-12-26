package dev.lscontracts;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;

/**
 * Goes from one of your vaults to another with one click, and finds out how many your rank gives you.
 * Everything here starts from a click: one "/pv N" per PV you pick, and about seven for "Find my PVs".
 */
public final class VaultSwitch {
	private VaultSwitch() {}

	/** The vault plugin never gives more than this. */
	private static final int MAX = 99;
	private static final long ANSWER_MS = 5_000;
	private static final String COMBAT = "you can't use commands in combat";

	/** PV you clicked, waiting for the command gap (the last click wins). 0 = none. */
	private static int wanted;
	/** PV asked from the server, not answered yet. 0 = none. */
	private static int sent;
	private static long sentAt;
	/** Shown on the waiting screen and on the vault search screen. */
	static String status = "";

	// Finding how many PVs you have: you have every number up to your rank's limit, so halve the range each time.
	private static boolean finding;
	/** You have PV lo (0 = not checked), you don't have PV hi. */
	private static int lo, hi;
	private static int asked;
	private static long askedAt;
	/** Find was stopped while a PV was still on its way: close that one when it comes. */
	private static long strayUntil;

	static boolean finding() {
		return finding;
	}

	static void onJoin() {
		wanted = sent = asked = 0;
		finding = false;
		strayUntil = 0;
		status = "";
	}

	/** Opens PV n. If a vault is open it's closed first: the server ignores /pv while you're in one. */
	static void open(int n) {
		Minecraft mc = Minecraft.getInstance();
		if (finding || n <= 0 || mc.player == null || !leaveVault(mc)) return;
		wanted = n;
		sent = 0;
		status = "Opening PV " + n + "...";
		if (!(Ui.screen(mc) instanceof VaultSwitchScreen)) Ui.setScreen(mc, new VaultSwitchScreen());
	}

	/** Checks which PVs you have, without showing them. */
	static void find() {
		Minecraft mc = Minecraft.getInstance();
		if (finding || mc.player == null || !leaveVault(mc)) return;
		if (!(Ui.screen(mc) instanceof VaultScreen)) Ui.setScreen(mc, new VaultScreen());
		wanted = sent = asked = 0;
		lo = 0;
		hi = MAX + 1;
		finding = true;
		status = "Finding your PVs...";
		refresh(mc);
	}

	/** Closes the vault on the server without going back to the game in between (that would recenter the mouse). */
	private static boolean leaveVault(Minecraft mc) {
		if (!(Ui.screen(mc) instanceof AbstractContainerScreen<?> cs)) return true;
		if (!cs.getMenu().getCarried().isEmpty()) {
			VaultPanel.status("Put down the item you're holding first");
			return false;
		}
		VaultPanel.stopDeposit();
		if (Vaults.read(Text.norm(cs.getTitle().getString()), cs)) State.save();
		mc.getConnection().send(new ServerboundContainerClosePacket(cs.getMenu().containerId));
		mc.player.containerMenu = mc.player.inventoryMenu;
		return true;
	}

	static void tick(Minecraft mc) {
		if (mc.player == null) return;
		long now = System.currentTimeMillis();
		Screen screen = Ui.screen(mc);
		boolean gateFree = CommandGate.waitMs() == 0 && CommandGate.queued() == 0;

		if (finding) {
			if (!(screen instanceof VaultScreen)) {
				stopFinding("");
			} else if (asked > 0) {
				if (now - askedAt > ANSWER_MS) stopFinding("The server didn't answer. Try again in a moment.");
			} else if (hi - lo <= 1) {
				finding = false;
				State.saved.pvCount.put(Relics.me(), lo);
				State.save();
				status = lo == 0 ? "You don't have any PVs yet." : "You have " + lo + (lo == 1 ? " PV." : " PVs.");
				refresh(mc);
			} else if (gateFree) {
				asked = (lo + hi) / 2;
				askedAt = now;
				CommandGate.send("pv " + asked);
			}
			return;
		}

		if (!(screen instanceof VaultSwitchScreen)) {
			wanted = sent = 0; // you closed it, or the PV opened
			return;
		}
		if (wanted > 0 && gateFree) {
			sent = wanted;
			sentAt = now;
			wanted = 0;
			CommandGate.send("pv " + sent);
		} else if (sent > 0 && now - sentAt > ANSWER_MS) {
			status = "PV " + sent + " didn't open. Click it to try again.";
			sent = 0;
		}
	}

	private static void stopFinding(String why) {
		if (asked > 0) strayUntil = System.currentTimeMillis() + ANSWER_MS;
		finding = false;
		asked = 0;
		status = why;
		refresh(Minecraft.getInstance());
	}

	private static void refresh(Minecraft mc) {
		if (Ui.screen(mc) instanceof VaultScreen s) s.refresh();
	}

	/** Called (game thread) when the server opens a menu. True = one of our checks, don't show it. */
	public static boolean onOpenScreen(int containerId, Component title) {
		boolean stray = System.currentTimeMillis() < strayUntil;
		if (asked <= 0 && !stray || !Vaults.isVaultTitle(Text.norm(title.getString()))) return false;
		if (asked > 0) lo = asked;
		asked = 0;
		strayUntil = 0;
		Minecraft.getInstance().getConnection().send(new ServerboundContainerClosePacket(containerId));
		return true;
	}

	/** Every chat line, normalised. False = the answer to one of our checks: hide it. */
	static boolean allow(String n) {
		boolean combat = n.contains(COMBAT);
		boolean no = n.startsWith("[vaults] • you don't have permission") || n.startsWith("[vaults] • you need to specify a valid number");
		if (!combat && !no) return true;
		if (asked > 0) {
			if (combat) {
				asked = 0; // refused, so no PV is on its way
				stopFinding("You're in combat. Try again after.");
				return true;
			}
			hi = asked;
			asked = 0;
			return false;
		}
		if (no && System.currentTimeMillis() < strayUntil) {
			strayUntil = 0;
			return false;
		}
		if (sent > 0) {
			status = combat ? "You can't open PVs in combat." : "You don't have PV " + sent + ".";
			if (no) Vaults.missing(sent);
			sent = 0;
		}
		return true;
	}
}
