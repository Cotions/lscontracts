package dev.lscontracts;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Fast pet picker: press the pet key, then click any pet or press 1-9.
 * Shows all known pets on one grid (even page 2+ pets from /pets).
 * Right-click a pet to pin it to the top (keys 1-9).
 */
public class PetSwapScreen extends LsScreen {
	private static final int[] NUMBER_KEYS = {
			InputConstants.KEY_1, InputConstants.KEY_2, InputConstants.KEY_3,
			InputConstants.KEY_4, InputConstants.KEY_5, InputConstants.KEY_6,
			InputConstants.KEY_7, InputConstants.KEY_8, InputConstants.KEY_9};
	private static final int[] NUMPAD_KEYS = {
			InputConstants.KEY_NUMPAD1, InputConstants.KEY_NUMPAD2, InputConstants.KEY_NUMPAD3,
			InputConstants.KEY_NUMPAD4, InputConstants.KEY_NUMPAD5, InputConstants.KEY_NUMPAD6,
			InputConstants.KEY_NUMPAD7, InputConstants.KEY_NUMPAD8, InputConstants.KEY_NUMPAD9};

	private static final int CELL_W = 132;
	private static final int CELL_H = 20;
	private static final int GAP = 4;

	private List<String> pets = List.of();
	private int cols = 3;
	private int gridX, gridY, visibleRows;
	private int scroll;

	public PetSwapScreen() {
		super(Component.literal("Pets"));
	}

	@Override
	protected void init() {
		pets = PetSwap.orderedPets();
		cols = Math.max(1, Math.min(3, (this.width - 24) / (CELL_W + GAP)));
		int totalRows = (pets.size() + cols - 1) / cols;
		int maxH = Math.max(CELL_H, this.height - 76);
		visibleRows = Math.max(1, maxH / (CELL_H + GAP));
		int shownRows = Math.min(totalRows, visibleRows);
		int gridW = cols * CELL_W + (cols - 1) * GAP;
		int gridH = shownRows * CELL_H + Math.max(0, shownRows - 1) * GAP;
		gridX = (this.width - gridW) / 2;
		gridY = Math.max(34, (this.height - 32 - gridH) / 2);
		scroll = Math.max(0, Math.min(scroll, Math.max(0, totalRows - visibleRows)));

		int by = this.height - 26;
		int bw = 88, bgap = 6;
		int bx = this.width / 2 - (bw * 3 + bgap * 2) / 2;
		addRenderableWidget(Button.builder(Component.literal("Refresh list"), b -> PetSwap.scanAll())
				.bounds(bx, by, bw, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Open /pets"), b -> {
			onClose();
			LsContracts.send(Minecraft.getInstance(), "pets");
		}).bounds(bx + bw + bgap, by, bw, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
				.bounds(bx + (bw + bgap) * 2, by, bw, 20).build());
	}

	public void refresh() {
		clearWidgets();
		init();
	}

	private void pick(int idx) {
		if (idx < 0 || idx >= pets.size()) return;
		String key = pets.get(idx);
		onClose();
		PetSwap.swapTo(key);
	}

	private int cellAt(double mx, double my) {
		if (pets.isEmpty()) return -1;
		int relX = (int) mx - gridX;
		int relY = (int) my - gridY;
		if (relX < 0 || relY < 0) return -1;
		int stepX = CELL_W + GAP, stepY = CELL_H + GAP;
		int col = relX / stepX;
		int row = relY / stepY;
		if (col >= cols || row >= visibleRows) return -1;
		if (relX % stepX >= CELL_W || relY % stepY >= CELL_H) return -1;
		int idx = (row + scroll) * cols + col;
		return idx < pets.size() ? idx : -1;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int k = event.key();
		for (int i = 0; i < NUMBER_KEYS.length; i++) {
			if (k == NUMBER_KEYS[i] || k == NUMPAD_KEYS[i]) {
				pick(i);
				return true;
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		int idx = cellAt(event.x(), event.y());
		if (idx < 0) return false;
		if (event.button() == 1) {
			PetSwap.togglePin(pets.get(idx));
			refresh();
			return true;
		}
		if (event.button() == 0) {
			pick(idx);
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sx, double sy) {
		int totalRows = (pets.size() + cols - 1) / cols;
		int maxScroll = Math.max(0, totalRows - visibleRows);
		if (maxScroll <= 0) return false;
		scroll = Math.max(0, Math.min(maxScroll, scroll - (int) Math.signum(sy)));
		return true;
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		if (pets.isEmpty()) {
			g.centeredText(this.font, "No pets saved yet.", this.width / 2, this.height / 2 - 12, 0xFFE8EAED);
			g.centeredText(this.font, "Click \"Refresh list\" below (or open /pets once).", this.width / 2, this.height / 2 + 2, 0xFF8A919C);
			return;
		}

		int nKeys = Math.min(9, pets.size());
		String header = "Pets  (click or 1-" + nKeys + ", right-click to pin, Esc to cancel)";
		g.centeredText(this.font, header, this.width / 2, Math.max(10, gridY - 16), 0xFF38BDF8);

		int hovered = cellAt(mouseX, mouseY);
		int totalRows = (pets.size() + cols - 1) / cols;
		int shownRows = Math.min(totalRows - scroll, visibleRows);

		for (int r = 0; r < shownRows; r++) {
			for (int c = 0; c < cols; c++) {
				int idx = (r + scroll) * cols + c;
				if (idx >= pets.size()) break;
				String key = pets.get(idx);
				int x = gridX + c * (CELL_W + GAP);
				int y = gridY + r * (CELL_H + GAP);
				boolean equipped = State.saved.petEquipped && key.equals(State.saved.petName);
				boolean pinned = PetSwap.isPinned(key);
				boolean hover = idx == hovered;

				int bg = equipped ? (hover ? 0xD01F4D35 : 0xB8163A28)
						: hover ? 0xD02D3542 : 0xB0141820;
				int border = equipped ? 0xFF4ADE80 : pinned ? 0xFF38BDF8 : hover ? 0xFF64748B : 0xFF282E3A;
				g.fill(x, y, x + CELL_W, y + CELL_H, bg);
				g.fill(x, y, x + CELL_W, y + 1, border);
				g.fill(x, y + CELL_H - 1, x + CELL_W, y + CELL_H, border);
				g.fill(x, y, x + 1, y + CELL_H, border);
				g.fill(x + CELL_W - 1, y, x + CELL_W, y + CELL_H, border);

				int tx = x + 5;
				if (idx < 9) {
					String num = String.valueOf(idx + 1);
					g.text(this.font, num, tx, y + 6, pinned ? 0xFF38BDF8 : 0xFF8A919C, true);
					tx += this.font.width(num) + 5;
				} else if (pinned) {
					g.text(this.font, "*", tx, y + 6, 0xFF38BDF8, true);
					tx += this.font.width("*") + 4;
				}

				ItemStack icon = PetSwap.icon(key);
				if (!icon.isEmpty()) {
					g.item(icon, tx, y + 2);
					tx += 18;
				}

				String label = PetSwap.nice(key);
				int maxW = (x + CELL_W - 6) - tx - (equipped ? 10 : 0);
				while (this.font.width(label) > maxW && label.length() > 3) {
					label = label.substring(0, label.length() - 4) + "...";
				}
				g.text(this.font, label, tx, y + 6, equipped ? 0xFF86EFAC : 0xFFE8EAED, true);
				if (equipped) {
					g.text(this.font, "✓", x + CELL_W - 11, y + 6, 0xFF4ADE80, true);
				}
			}
		}

		if (totalRows > visibleRows) {
			g.centeredText(this.font, "scroll for more", this.width / 2, gridY + shownRows * (CELL_H + GAP) + 2, 0xFF8A919C);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
