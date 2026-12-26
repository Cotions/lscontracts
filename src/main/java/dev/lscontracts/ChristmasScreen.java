package dev.lscontracts;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Christmas quest spots (Reindeer, Rudolph, Gifts, Pages); click one to tick it off or back on. */
public class ChristmasScreen extends LsScreen {
	private static final int CELL_W = 124, CELL_H = 16, GAP = 2, TAB_W = 84;
	private static String category;

	private final Screen parent;
	private int left, top, bottom, cols;
	private double scroll;

	public ChristmasScreen(Screen parent) {
		super(Component.literal("Christmas Quests"));
		this.parent = parent;
		if (category == null && !Christmas.categories().isEmpty()) {
			category = Christmas.categories().iterator().next();
		}
	}

	@Override
	protected void init() {
		top = 84;
		bottom = this.height - 32;
		cols = Math.max(1, Math.min(4, (this.width - 20) / (CELL_W + GAP)));
		left = (this.width - cols * (CELL_W + GAP) + GAP) / 2;
		int tabW = Math.min(TAB_W, (this.width - 8) / Math.max(1, Christmas.categories().size()) - 2);
		int x = (this.width - Christmas.categories().size() * (tabW + 2)) / 2;
		for (String c : Christmas.categories()) {
			Button b = addRenderableWidget(Button.builder(Component.literal(c), btn -> {
				category = c;
				scroll = 0;
				rebuildWidgets();
			}).bounds(x, 22, tabW, 18).build());
			b.active = !c.equals(category);
			x += tabW + 2;
		}
		boolean shown = Christmas.visible(category);
		addRenderableWidget(Button.builder(Component.literal(shown ? "Markers: ON" : "Markers: OFF"), b -> {
			Christmas.toggleVisible(category);
			rebuildWidgets();
		}).bounds(this.width / 2 - 114, 44, 110, 18).build());
		addRenderableWidget(Button.builder(Component.literal("Reset tab"), b -> {
			Christmas.markAll(category, false);
		}).bounds(this.width / 2 + 4, 44, 110, 18).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(this.width / 2 - 75, this.height - 25, 150, 20).build());
		clampScroll();
	}

	private List<Christmas.Spot> list() {
		return Christmas.in(category);
	}

	private void clampScroll() {
		int rows = (list().size() + cols - 1) / cols;
		scroll = Math.max(0, Math.min(scroll, Math.max(0, rows * (CELL_H + GAP) - (bottom - top))));
	}

	private int cellX(int i) {
		return left + i % cols * (CELL_W + GAP);
	}

	private int cellY(int i) {
		return top + i / cols * (CELL_H + GAP) - (int) scroll;
	}

	private int cellAt(double mx, double my) {
		if (my < top || my >= bottom) return -1;
		for (int i = 0; i < list().size(); i++) {
			int x = cellX(i), y = cellY(i);
			if (mx >= x && mx < x + CELL_W && my >= y && my < y + CELL_H) return i;
		}
		return -1;
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		List<Christmas.Spot> l = list();
		g.centeredText(this.font, category + ": " + Christmas.foundCount(category) + " / " + l.size() + " found", this.width / 2, 8, Christmas.color(category));
		g.centeredText(this.font, "Green = found. Click one to change it.", this.width / 2, 68, 0xFF9CA3AF);
		int hover = cellAt(mouseX, mouseY);
		g.enableScissor(0, top, this.width, bottom);
		for (int i = 0; i < l.size(); i++) {
			int x = cellX(i), y = cellY(i);
			if (y + CELL_H < top || y > bottom) continue;
			Christmas.Spot s = l.get(i);
			boolean found = Christmas.isFound(s);
			g.fill(x, y, x + CELL_W, y + CELL_H, found ? 0xC0144D2A : 0xC01A1D23);
			if (i == hover) g.outline(x, y, CELL_W, CELL_H, 0xFFFFFFFF);
			g.text(this.font, String.valueOf(s.number()), x + 4, y + 4, 0xFF8A919C, false);
			g.text(this.font, s.coords(), x + 24, y + 4, found ? 0xFF4ADE80 : 0xFFE8EAED, false);
		}
		g.disableScissor();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
		if (super.mouseClicked(e, doubleClick)) return true;
		if (e.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
		int i = cellAt(e.x(), e.y());
		if (i < 0) return false;
		Christmas.Spot s = list().get(i);
		Christmas.setFound(s, !Christmas.isFound(s));
		this.minecraft.getSoundManager().play(Gfx.uiSound(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
		return true;
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double dx, double dy) {
		scroll -= dy * 20;
		clampScroll();
		return true;
	}

	@Override
	public void onClose() {
		Ui.setScreen(this.minecraft, parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
