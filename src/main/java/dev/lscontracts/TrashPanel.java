package dev.lscontracts;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Auto-trash panel on an open /trash menu:
 * - Recognises the menu by title OR because you just ran /trash (works regardless of server menu title).
 * - Middle-click any item (or toggle "Mark" and left-click) to mark/unmark it as junk (red outline).
 * - Click "Trash" to shift-click every marked item from your inventory into the trash chest.
 */
public final class TrashPanel {
	private TrashPanel() {}

	private static final int MENU_W = 176;
	private static final int CLICK_TICKS = 2;
	private static final long STATUS_MS = 4_000;
	private static final long CMD_WINDOW_MS = 5_000;

	private static long lastTrashCmdAt;
	private static AbstractContainerScreen<?> attachedScreen;
	private static String status = "";
	private static long statusAt;
	private static boolean markMode;

	private static AbstractContainerScreen<?> trashing;
	private static final Deque<Slot> todo = new ArrayDeque<>();
	private static int moved, left, tick;

	static void status(String text) {
		status = text;
		statusAt = System.currentTimeMillis();
	}

	/** Remembers when you typed /trash (or alias), and clears it on any other command like /pv. */
	public static void onCommand(String command) {
		if (!LsContracts.onLightSkies() || command == null) return;
		String c = command.trim().toLowerCase(Locale.ROOT);
		String base = c.contains(" ") ? c.substring(0, c.indexOf(' ')) : c;
		if (base.equals("trash") || base.equals("disposal") || base.equals("bin")
				|| base.equals("garbage") || base.equals("rubbish") || base.equals("incinerator")
				|| base.equals("trashcan") || base.equals("dump")) {
			lastTrashCmdAt = System.currentTimeMillis();
		} else {
			lastTrashCmdAt = 0;
		}
	}

	public static boolean isTrashTitle(String normTitle) {
		return normTitle.contains("trash") || normTitle.contains("disposal")
				|| normTitle.contains("garbage") || normTitle.contains("incinerat")
				|| normTitle.contains("rubbish") || normTitle.contains("delete")
				|| normTitle.contains("drop items") || normTitle.equals("bin");
	}

	private static boolean isKnownOtherMenu(String normTitle) {
		return Vaults.isVaultTitle(normTitle)
				|| PetSwap.isPetsMenuTitle(normTitle)
				|| AutoBooster.isBoostersMenuTitle(normTitle)
				|| normTitle.contains("contract")
				|| normTitle.contains("pursuit")
				|| normTitle.contains("warp")
				|| normTitle.contains("quest");
	}

	public static boolean isTrashScreen(String normTitle) {
		if (isKnownOtherMenu(normTitle)) return false;
		return isTrashTitle(normTitle) || System.currentTimeMillis() - lastTrashCmdAt < CMD_WINDOW_MS;
	}

	private static String itemKey(ItemStack st) {
		return st.isEmpty() ? "" : Text.norm(st.getHoverName().getString());
	}

	private static boolean isMarked(ItemStack st) {
		String k = itemKey(st);
		return !k.isEmpty() && State.saved.trashItems.contains(k);
	}

	public static void afterInit(Minecraft mc, Screen screen, int width, int height) {
		if (!State.saved.trashButton || !LsContracts.onLightSkies()) return;
		if (!(screen instanceof AbstractContainerScreen<?> cs)) return;
		String title = Text.norm(cs.getTitle().getString());
		if (cs != attachedScreen && !isTrashScreen(title)) return;
		long containerSlots = cs.getMenu().slots.stream().filter(s -> !(s.container instanceof Inventory)).count();
		if (containerSlots < 9 || containerSlots % 9 != 0) return;

		// Consume the recent /trash command flag so the next chest opened (e.g. /pv 2) never inherits it.
		lastTrashCmdAt = 0;
		attachedScreen = cs;
		markMode = false;
		int rows = (int) (containerSlots / 9);
		int menuX = (width - MENU_W) / 2;
		int menuY = (height - (114 + rows * 18)) / 2;
		LsContracts.LOG.info("[lscontracts] trash panel attached: title='{}', rows={}", title, rows);

		int btnY = menuY + rows * 18 + 18;
		Button markBtn = Button.builder(Component.literal("Mark"), b -> {
			markMode = !markMode;
			b.setMessage(Component.literal(markMode ? "Mark*" : "Mark"));
			status(markMode ? "Mark mode ON: left-click items to mark/unmark" : "Mark mode OFF");
		}).bounds(menuX + MENU_W - 92, btnY, 38, 12)
				.tooltip(Tooltip.create(Component.literal("Toggle mark mode so left-clicking items marks/unmarks them as trash (or just middle-click anytime).")))
				.build();
		Screens.getWidgets(screen).add(markBtn);

		Screens.getWidgets(screen).add(Button.builder(Component.literal("Trash"), b -> trash(cs))
				.bounds(menuX + MENU_W - 52, btnY, 44, 12)
				.tooltip(Tooltip.create(Component.literal("Moves every marked junk item from your inventory into trash.")))
				.build());

		ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> {
			boolean isMiddle = event.button() == InputConstants.MOUSE_BUTTON_MIDDLE;
			boolean isMarkLeft = markMode && event.button() == InputConstants.MOUSE_BUTTON_LEFT;
			if (!isMiddle && !isMarkLeft) return true;
			Slot hit = slotAt(cs, menuX, menuY, event.x(), event.y());
			if (hit == null || hit.getItem().isEmpty()) return true;
			ItemStack st = hit.getItem();
			String key = itemKey(st);
			if (key.isEmpty()) return true;
			String cleanName = st.getHoverName().getString().replaceAll("§.", "").trim();
			boolean added;
			if (State.saved.trashItems.contains(key)) {
				State.saved.trashItems.remove(key);
				added = false;
			} else {
				State.saved.trashItems.add(key);
				added = true;
			}
			State.save();
			mc.getSoundManager().play(Gfx.uiSound(SoundEvents.UI_BUTTON_CLICK, added ? 1.2f : 0.8f));
			status((added ? "Marked as trash: " : "Unmarked: ") + cleanName);
			return false;
		});

		Gfx.afterExtract(screen, g -> {
			for (Slot slot : cs.getMenu().slots) {
				if (slot.getItem().isEmpty()) continue;
				if (!isMarked(slot.getItem())) continue;
				int sx = menuX + slot.x;
				int sy = menuY + slot.y;
				g.outline(sx - 1, sy - 1, 18, 18, 0xFFF87171);
			}
			int topY = Math.max(2, menuY - 11);
			if (System.currentTimeMillis() - statusAt < STATUS_MS && !status.isEmpty()) {
				g.centeredText(mc.font, status, width / 2, topY, 0xFFFFD866);
			} else if (markMode) {
				g.centeredText(mc.font, "MARK MODE: left-click items to mark/unmark (" + State.saved.trashItems.size() + " marked)", width / 2, topY, 0xFFF87171);
			} else {
				int n = State.saved.trashItems.size();
				g.centeredText(mc.font, "Middle-click or press Mark to select trash (" + n + " marked)", width / 2, topY, 0xFF9CA3AF);
			}
		});
	}

	private static Slot slotAt(AbstractContainerScreen<?> cs, int menuX, int menuY, double mx, double my) {
		for (Slot slot : cs.getMenu().slots) {
			int sx = menuX + slot.x;
			int sy = menuY + slot.y;
			if (mx >= sx - 1 && mx < sx + 17 && my >= sy - 1 && my < sy + 17) return slot;
		}
		return null;
	}

	private static void trash(AbstractContainerScreen<?> cs) {
		if (trashing != null) return;
		if (!cs.getMenu().getCarried().isEmpty()) {
			status("Put down the item you're holding first");
			return;
		}
		if (State.saved.trashItems.isEmpty()) {
			status("Mark items first (middle-click or click Mark)");
			return;
		}
		todo.clear();
		for (Slot s : cs.getMenu().slots) {
			if (!(s.container instanceof Inventory)) continue;
			if (!State.saved.trashHotbar && s.getContainerSlot() < 9) continue;
			if (isMarked(s.getItem())) todo.add(s);
		}
		if (todo.isEmpty()) {
			status("No marked trash in your inventory");
			return;
		}
		moved = left = 0;
		trashing = cs;
	}

	static void stopTrash() {
		trashing = null;
		todo.clear();
	}

	static void tick(Minecraft mc) {
		if (trashing == null) return;
		if (Ui.screen(mc) != trashing || mc.player == null || mc.player.containerMenu != trashing.getMenu()) {
			stopTrash();
			return;
		}
		if (++tick % CLICK_TICKS != 0 || !trashing.getMenu().getCarried().isEmpty()) return;
		Slot s = todo.poll();
		if (s == null) {
			status("Trashed " + moved + (moved == 1 ? " stack" : " stacks") + (left > 0 ? ", " + left + " stayed (full or locked)" : ""));
			stopTrash();
			return;
		}
		if (!isMarked(s.getItem())) return;
		Gfx.quickMove(trashing, s);
		if (s.getItem().isEmpty()) moved++;
		else left++;
	}
}
