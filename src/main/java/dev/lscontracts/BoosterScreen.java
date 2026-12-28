package dev.lscontracts;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Booster picker for Auto Booster.
 * Left-click = set Mining booster (click again to clear).
 * Right-click = set Mob / Combat booster (click again to clear).
 */
public class BoosterScreen extends LsScreen {
	private static final int CELL_W = 166;
	private static final int CELL_H = 28;
	private static final int GAP = 5;

	private final Screen parent;
	private List<String> boosters = List.of();
	private int cols = 2;
	private int gridX, gridY, visibleRows;
	private int scroll;

	public BoosterScreen(Screen parent) {
		super(Component.literal("Auto Booster"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		boosters = AutoBooster.orderedBoosters();
		cols = Math.max(1, Math.min(3, (this.width - 24) / (CELL_W + GAP)));
		int totalRows = (boosters.size() + cols - 1) / cols;
		int maxH = Math.max(CELL_H, this.height - 96);
		visibleRows = Math.max(1, maxH / (CELL_H + GAP));
		int shownRows = Math.min(totalRows, visibleRows);
		int gridW = cols * CELL_W + (cols - 1) * GAP;
		int gridH = shownRows * CELL_H + Math.max(0, shownRows - 1) * GAP;
		gridX = (this.width - gridW) / 2;
		gridY = Math.max(48, (this.height - 32 - gridH) / 2);
		scroll = Math.max(0, Math.min(scroll, Math.max(0, totalRows - visibleRows)));

		int by = this.height - 26;
		int bw = 82, bgap = 5;
		int totalW = bw * 4 + bgap * 3;
		int bx = this.width / 2 - totalW / 2;
		addRenderableWidget(Button.builder(Component.literal(State.saved.autoBooster ? "Auto: ON" : "Auto: OFF"), b -> {
			State.saved.autoBooster = !State.saved.autoBooster;
			AutoBooster.clearMissing();
			State.save();
			refresh();
		}).bounds(bx, by, bw, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Refresh list"), b -> AutoBooster.scanAll())
				.bounds(bx + (bw + bgap), by, bw, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Cancel now"), b -> AutoBooster.cancelNow())
				.bounds(bx + (bw + bgap) * 2, by, bw, 20).build());
		addRenderableWidget(Button.builder(Component.literal(parent == null ? "Close" : "Back"), b -> onClose())
				.bounds(bx + (bw + bgap) * 3, by, bw, 20).build());
	}

	public void refresh() {
		clearWidgets();
		init();
	}

	@Override
	public void onClose() {
		Ui.setScreen(Minecraft.getInstance(), parent);
	}

	private int cellAt(double mx, double my) {
		if (boosters.isEmpty()) return -1;
		int relX = (int) mx - gridX;
		int relY = (int) my - gridY;
		if (relX < 0 || relY < 0) return -1;
		int stepX = CELL_W + GAP, stepY = CELL_H + GAP;
		int col = relX / stepX;
		int row = relY / stepY;
		if (col >= cols || row >= visibleRows) return -1;
		if (relX % stepX >= CELL_W || relY % stepY >= CELL_H) return -1;
		int idx = (row + scroll) * cols + col;
		return idx < boosters.size() ? idx : -1;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		int idx = cellAt(event.x(), event.y());
		if (idx < 0) return false;
		String key = boosters.get(idx);
		if (event.button() == 0) {
			AutoBooster.toggle(true, key);
			return true;
		}
		if (event.button() == 1) {
			AutoBooster.toggle(false, key);
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sx, double sy) {
		int totalRows = (boosters.size() + cols - 1) / cols;
		int maxScroll = Math.max(0, totalRows - visibleRows);
		if (maxScroll <= 0) return false;
		scroll = Math.max(0, Math.min(maxScroll, scroll - (int) Math.signum(sy)));
		return true;
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		int cx = this.width / 2;
		boolean anyActive = !AutoBooster.activeBoosters().isEmpty();
		String statusLine = "Active: " + AutoBooster.activeSummary() + "  |  Idle cancel: " + State.saved.boosterIdleSec + "s";
		g.centeredText(this.font, "Auto Booster  (Left-click: Mining, Right-click: Mobs — max 1 per type)", cx, 10, 0xFF38BDF8);
		g.centeredText(this.font, statusLine, cx, 23, anyActive ? 0xFF86EFAC : 0xFF9CA3AF);
		g.centeredText(this.font,
				"Mining: " + AutoBooster.listSummary(State.saved.miningBoosters)
						+ "   |   Mobs: " + AutoBooster.listSummary(State.saved.mobBoosters),
				cx, 35, 0xFFE8EAED);

		if (boosters.isEmpty()) {
			g.centeredText(this.font, "No boosters saved yet.", cx, this.height / 2 - 10, 0xFFE8EAED);
			g.centeredText(this.font, "Click \"Refresh list\" below (or open /" + State.saved.boosterCommand + " once).", cx, this.height / 2 + 4, 0xFF8A919C);
			return;
		}

		int hovered = cellAt(mouseX, mouseY);
		int totalRows = (boosters.size() + cols - 1) / cols;
		int shownRows = Math.min(totalRows - scroll, visibleRows);

		for (int r = 0; r < shownRows; r++) {
			for (int c = 0; c < cols; c++) {
				int idx = (r + scroll) * cols + c;
				if (idx >= boosters.size()) break;
				String key = boosters.get(idx);
				int x = gridX + c * (CELL_W + GAP);
				int y = gridY + r * (CELL_H + GAP);
				boolean isMine = State.saved.miningBoosters.contains(key);
				boolean isMob = State.saved.mobBoosters.contains(key);
				boolean isActive = AutoBooster.isActive(key);
				boolean hover = idx == hovered;

				int bg = isActive ? (hover ? 0xD01F4D35 : 0xB8163A28)
						: hover ? 0xD02D3542 : 0xB0141820;
				int border = isActive ? 0xFF4ADE80
						: (isMine && isMob) ? 0xFFFBBF24
						: isMine ? 0xFF38BDF8
						: isMob ? 0xFFF97316
						: hover ? 0xFF64748B : 0xFF282E3A;
				g.fill(x, y, x + CELL_W, y + CELL_H, bg);
				g.fill(x, y, x + CELL_W, y + 1, border);
				g.fill(x, y + CELL_H - 1, x + CELL_W, y + CELL_H, border);
				g.fill(x, y, x + 1, y + CELL_H, border);
				g.fill(x + CELL_W - 1, y, x + CELL_W, y + CELL_H, border);

				int tx = x + 6;
				ItemStack icon = AutoBooster.icon(key);
				if (!icon.isEmpty()) {
					g.item(icon, tx, y + 6);
					tx += 20;
				}

				g.text(this.font, AutoBooster.nice(key), tx, y + 5, isActive ? 0xFF86EFAC : 0xFFE8EAED, true);
				String len = AutoBooster.lengthOf(key);
				if (!len.isEmpty()) {
					g.text(this.font, len, tx, y + 16, 0xFF9CA3AF, false);
				}

				int rx = x + CELL_W - 5;
				if (isMob) {
					String tag = "[MOB]";
					rx -= this.font.width(tag);
					g.text(this.font, tag, rx, y + 16, 0xFFF97316, true);
					rx -= 4;
				}
				if (isMine) {
					String tag = "[MINE]";
					rx -= this.font.width(tag);
					g.text(this.font, tag, rx, y + 16, 0xFF38BDF8, true);
				}
			}
		}

		if (totalRows > visibleRows) {
			g.centeredText(this.font, "scroll for more", cx, gridY + shownRows * (CELL_H + GAP) + 2, 0xFF8A919C);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
