package dev.lscontracts;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.Deque;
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
 * Auto-trash panel on an open /trash menu ("Trash", "Trash Log #1", "Disposal"...):
 * - Middle-click any item to mark/unmark it as junk (red outline on marked slots).
 * - Click "Trash" to shift-click every marked item from your inventory into the trash chest.
 */
public final class TrashPanel {
	private TrashPanel() {}

	private static final int MENU_W = 176;
	private static final int CLICK_TICKS = 2;
	private static final long STATUS_MS = 4_000;

	private static String status = "";
	private static long statusAt;

	private static AbstractContainerScreen<?> trashing;
	private static final Deque<Slot> todo = new ArrayDeque<>();
	private static int moved, left, tick;

	static void status(String text) {
		status = text;
		statusAt = System.currentTimeMillis();
	}

	public static boolean isTrashTitle(String normTitle) {
		return normTitle.contains("trash") || normTitle.contains("disposal");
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
		if (!isTrashTitle(title)) return;
		long containerSlots = cs.getMenu().slots.stream().filter(s -> !(s.container instanceof Inventory)).count();
		if (containerSlots < 9 || containerSlots % 9 != 0) return;

		int rows = (int) (containerSlots / 9);
		int menuX = (width - MENU_W) / 2;
		int menuY = (height - (114 + rows * 18)) / 2;

		// Same spot as VaultPanel's Deposit button: in the gap between the chest and your inventory.
		Screens.getWidgets(screen).add(Button.builder(Component.literal("Trash"), b -> trash(cs))
				.bounds(menuX + MENU_W - 58, menuY + rows * 18 + 18, 50, 12)
				.tooltip(Tooltip.create(Component.literal("Moves every marked junk item from your inventory into trash. Middle-click items to mark/unmark.")))
				.build());

		ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> {
			if (event.button() != InputConstants.MOUSE_BUTTON_MIDDLE) return true;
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
			} else {
				int n = State.saved.trashItems.size();
				g.centeredText(mc.font, "Middle-click items to mark as trash (" + n + " marked)", width / 2, topY, 0xFF9CA3AF);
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
			status("Middle-click items first to mark them as trash");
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
