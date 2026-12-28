package dev.lscontracts;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.item.ItemStack;

/**
 * Refreshes contracts / pursuits without showing the menu, only right after the server
 * announces something new ("found a contract", "completed a clan pursuit").
 * Sends the same command the player would type, hides the menu, reads it, closes it.
 */
public final class SilentRefresh {
	private SilentRefresh() {}

	private static final int DELAY_TICKS = 30; // let the server update first (1.5 s)
	private static final int GIVE_UP_TICKS = 20 * 120; // stop waiting for a free moment after 2 min
	private static final int OPEN_TIMEOUT = 100; // 5 s for the server to answer
	/** Only refresh after no command (yours or anyone's) for this long, so we never stack up. */
	private static final long QUIET_MS = 3000;

	private static long tick;
	private static long contractsDue = -1, pursuitsDue = -1, contractsAsked, pursuitsAsked;

	/** Waiting for the server's menu: which one, until when, and its container id once opened. */
	private static Boolean awaitingContracts;
	private static long awaitUntil;
	private static int silentId = -1;

	private static long lastCombatTick = -100_000;

	/** Reading contracts / pursuits in the background right now: true = contracts, false = pursuits, null = no. */
	public static Boolean busy() {
		return awaitingContracts;
	}

	public static void request(boolean contracts) {
		if (contracts ? !State.saved.silentContracts : !State.saved.silentPursuits) return;
		if (contracts) {
			contractsDue = tick + DELAY_TICKS;
			contractsAsked = tick;
		} else {
			pursuitsDue = tick + DELAY_TICKS;
			pursuitsAsked = tick;
		}
	}

	/** Hit or hit something in the last 12 seconds (the server's combat tag). */
	public static boolean inCombat() {
		return tick - lastCombatTick <= 20 * 12;
	}

	/** Marks the player as in combat (called on attacking an entity, taking damage, or combat refusal). */
	public static void markCombat() {
		lastCombatTick = tick;
	}

	/** Action bar "combat! 10 seconds remaining." keeps us from opening anything mid-fight. */
	public static void onActionBar(String norm) {
		if (norm.startsWith("combat!")) {
			lastCombatTick = norm.contains("safely log out") ? -100_000 : tick;
		}
	}

	public static void tick(Minecraft mc) {
		tick++;
		if (mc.player != null && mc.player.hurtTime > 0) lastCombatTick = tick;
		if (awaitingContracts != null && tick > awaitUntil) { // server never answered, or no content came
			closeSilent(mc);
			awaitingContracts = null;
		}
		if (awaitingContracts != null) return;
		if (contractsDue >= 0 && tick - contractsAsked > GIVE_UP_TICKS) contractsDue = -1;
		if (pursuitsDue >= 0 && tick - pursuitsAsked > GIVE_UP_TICKS) pursuitsDue = -1;

		boolean free = mc.player != null && mc.getConnection() != null && Ui.screen(mc) == null
				&& mc.player.isAlive() && tick - lastCombatTick > 20 * 12 && CommandGate.quietFor(QUIET_MS)
				&& !PetSwap.busy() && !AutoBooster.busy();
		if (!free) return;
		if (contractsDue >= 0 && tick >= contractsDue) {
			contractsDue = -1;
			send(mc, true);
		} else if (pursuitsDue >= 0 && tick >= pursuitsDue) {
			pursuitsDue = -1;
			send(mc, false);
		}
	}

	private static void send(Minecraft mc, boolean contracts) {
		String cmd = contracts ? State.saved.contractsCommand : State.saved.pursuitsCommand;
		if (cmd == null || cmd.isBlank()) return;
		awaitingContracts = contracts;
		awaitUntil = tick + OPEN_TIMEOUT;
		silentId = -1;
		CommandGate.send(cmd);
	}

	/** Called (main thread) when the server opens a menu. True = hide it, it's ours. */
	public static boolean onOpenScreen(int containerId, Component title) {
		if (awaitingContracts == null || silentId != -1) return false;
		String t = Text.norm(title.getString());
		boolean match = awaitingContracts ? t.contains("contract") : t.contains("pursuit");
		if (!match) return false;
		silentId = containerId;
		awaitUntil = tick + 60;
		return true;
	}

	/** Called (main thread) with a menu's items. True = it was our hidden menu (handled). */
	public static boolean onContent(int containerId, List<ItemStack> items) {
		if (awaitingContracts == null || containerId != silentId || containerId <= 0) return false;
		// Items end with the player's own 36 inventory slots; the menu's slots come first.
		int n = items.size() > 36 ? items.size() - 36 : items.size();
		MenuReader.apply(awaitingContracts, items.subList(0, n));
		MenuReader.saveIfDirty();
		closeSilent(Minecraft.getInstance());
		awaitingContracts = null;
		return true;
	}

	private static void closeSilent(Minecraft mc) {
		ClientPacketListener conn = mc.getConnection();
		if (silentId > 0 && conn != null) conn.send(new ServerboundContainerClosePacket(silentId));
		silentId = -1;
	}

	public static boolean isHiddenId(int containerId) {
		return silentId > 0 && containerId == silentId;
	}
}
