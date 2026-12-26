package dev.lscontracts;

import java.util.ArrayDeque;
import java.util.Deque;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Buttons on an open vault: one per PV on the left, and "Deposit", which shift-clicks
 * every stack in your inventory that this PV already has some of.
 */
public final class VaultPanel {
	private VaultPanel() {}

	private static final int BW = 20, BH = 16, GAP = 2, MENU_W = 176;
	/** One stack every this many ticks. */
	private static final int CLICK_TICKS = 2;
	private static final long STATUS_MS = 4_000;

	/** Rows of the last vault, so the buttons don't jump while the next one opens. */
	private static int rows = 6;
	private static String status = "";
	private static long statusAt;

	private static AbstractContainerScreen<?> depositing;
	private static final Deque<Slot> todo = new ArrayDeque<>();
	private static int moved, left, tick;

	static void status(String text) {
		status = text;
		statusAt = System.currentTimeMillis();
	}

	public static void afterInit(Minecraft mc, Screen screen, int width, int height) {
		if (!State.saved.pvButtons || !LsContracts.onLightSkies()) return;
		int current = 0;
		AbstractContainerScreen<?> vault = null;
		if (screen instanceof AbstractContainerScreen<?> cs) {
			String title = Text.norm(cs.getTitle().getString());
			if (!Vaults.isVaultTitle(title)) return;
			long slots = cs.getMenu().slots.stream().filter(s -> !(s.container instanceof Inventory)).count();
			if (slots < 9 || slots % 9 != 0) return;
			vault = cs;
			rows = (int) (slots / 9);
			current = Vaults.number(title);
		} else if (!(screen instanceof VaultSwitchScreen)) {
			return;
		}
		int x = (width - MENU_W) / 2, y = (height - (114 + rows * 18)) / 2;
		addNumbers(screen, x, y, height, current);
		if (vault == null) return;
		AbstractContainerScreen<?> cs = vault;
		// In the gap between the vault and your inventory, on the right.
		Screens.getWidgets(screen).add(Button.builder(Component.literal("Deposit"), b -> deposit(cs))
				.bounds(x + MENU_W - 58, y + rows * 18 + 18, 50, 12)
				.tooltip(Tooltip.create(Component.literal("Moves every stack in your inventory that this PV already has some of.")))
				.build());
		Gfx.afterExtract(screen, g -> {
			if (System.currentTimeMillis() - statusAt < STATUS_MS) g.centeredText(mc.font, status, width / 2, Math.max(2, y - 11), 0xFFFFD866);
		});
	}

	/** PV numbers to the left of the menu, as many columns as needed to fit the height. */
	private static void addNumbers(Screen screen, int menuX, int menuY, int height, int current) {
		int count = Vaults.count();
		boolean find = !Vaults.countKnown();
		int maxCols = (menuX - 4) / (BW + GAP), maxRows = (height - 8 - (find ? BH + GAP : 0)) / (BH + GAP);
		if (maxCols < 1 || maxRows < 1) return;
		int cols = Math.min(maxCols, 5);
		while (cols < maxCols && (count + cols - 1) / cols > maxRows) cols++;
		int shown = Math.min(count, cols * maxRows);
		int used = Math.min(cols, Math.max(shown, find ? 2 : 1));
		int x0 = menuX - 2 - used * (BW + GAP);
		int gridH = ((shown + cols - 1) / cols + (find ? 1 : 0)) * (BH + GAP);
		int y0 = Math.max(4, Math.min(menuY, height - 4 - gridH));
		for (int i = 0; i < shown; i++) {
			int n = i + 1;
			boolean here = n == current;
			Component label = here ? Component.literal(String.valueOf(n)).withStyle(ChatFormatting.YELLOW) : Component.literal(String.valueOf(n));
			Button b = Button.builder(label, btn -> VaultSwitch.open(n))
					.bounds(x0 + i % cols * (BW + GAP), y0 + i / cols * (BH + GAP), BW, BH).build();
			b.active = !here;
			Screens.getWidgets(screen).add(b);
		}
		if (!find) return;
		int w = Math.max(used, 2) * (BW + GAP) - GAP;
		Screens.getWidgets(screen).add(Button.builder(Component.literal("Find"), btn -> VaultSwitch.find())
				.bounds(Math.max(2, menuX - 4 - w), y0 + gridH - BH - GAP, w, BH)
				.tooltip(Tooltip.create(Component.literal("Finds out how many PVs your rank has, so they all get a button. Takes about 8 seconds, once.")))
				.build());
	}

	// ---------------------------------------------------------------- deposit

	/** Same item with the same data as something in this vault. Items that don't stack (tools, armor) are left alone. */
	private static boolean vaultHas(AbstractContainerScreen<?> cs, ItemStack st) {
		if (st.isEmpty() || st.getMaxStackSize() <= 1) return false;
		for (Slot s : cs.getMenu().slots) {
			if (!(s.container instanceof Inventory) && ItemStack.isSameItemSameComponents(s.getItem(), st)) return true;
		}
		return false;
	}

	private static void deposit(AbstractContainerScreen<?> cs) {
		if (depositing != null) return;
		if (!cs.getMenu().getCarried().isEmpty()) {
			status("Put down the item you're holding first");
			return;
		}
		todo.clear();
		for (Slot s : cs.getMenu().slots) {
			if (!(s.container instanceof Inventory)) continue;
			if (!State.saved.pvDepositHotbar && s.getContainerSlot() < 9) continue;
			if (vaultHas(cs, s.getItem())) todo.add(s);
		}
		if (todo.isEmpty()) {
			status("Nothing you carry is already in this PV");
			return;
		}
		moved = left = 0;
		depositing = cs;
	}

	static void stopDeposit() {
		depositing = null;
		todo.clear();
	}

	static void tick(Minecraft mc) {
		if (depositing == null) return;
		if (Ui.screen(mc) != depositing || mc.player == null || mc.player.containerMenu != depositing.getMenu()) {
			stopDeposit();
			return;
		}
		if (++tick % CLICK_TICKS != 0 || !depositing.getMenu().getCarried().isEmpty()) return;
		Slot s = todo.poll();
		if (s == null) {
			status("Deposited " + moved + (moved == 1 ? " stack" : " stacks") + (left > 0 ? ", " + left + " stayed (PV full or slot locked)" : ""));
			stopDeposit();
			return;
		}
		if (!vaultHas(depositing, s.getItem())) return; // changed since you clicked
		Gfx.quickMove(depositing, s);
		if (s.getItem().isEmpty()) moved++;
		else left++;
	}
}
