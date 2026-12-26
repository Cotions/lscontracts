package dev.lscontracts;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** Manage tracked shop items (all learned shop recipes; click to track/untrack). */
public class ShopTrackerScreen extends LsScreen {
	private static final int ROW_H = 18, GAP = 2;

	private final Screen parent;
	private List<String> keys = List.of();
	private int left, widthBox, top, bottom;
	private double scroll;

	public ShopTrackerScreen(Screen parent) {
		super(Component.literal("Shop Tracker"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		widthBox = Math.min(340, this.width - 24);
		left = (this.width - widthBox) / 2;
		top = 46;
		bottom = this.height - 34;

		keys = new ArrayList<>(State.saved.shopRecipes.keySet());
		keys.sort(Comparator.comparing((String k) -> !ShopTracker.isTracked(k))
				.thenComparing(k -> {
					ShopTracker.Recipe r = State.saved.shopRecipes.get(k);
					return r == null ? "" : (r.shop == null ? "" : r.shop) + "|" + r.name;
				}));

		addRenderableWidget(Button.builder(Component.literal("Clear tracked"), b -> {
			ShopTracker.clearTracked();
			rebuildWidgets();
		}).bounds(this.width / 2 - 154, this.height - 26, 150, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
				.bounds(this.width / 2 + 4, this.height - 26, 150, 20).build());
		clampScroll();
	}

	private void clampScroll() {
		int totalH = keys.size() * (ROW_H + GAP);
		scroll = Math.max(0, Math.min(scroll, Math.max(0, totalH - (bottom - top))));
	}

	private int rowAt(double mx, double my) {
		if (mx < left || mx >= left + widthBox || my < top || my >= bottom) return -1;
		int idx = (int) ((my - top + scroll) / (ROW_H + GAP));
		if (idx < 0 || idx >= keys.size()) return -1;
		int ry = top + idx * (ROW_H + GAP) - (int) scroll;
		return my < ry + ROW_H ? idx : -1;
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		g.centeredText(this.font, "Shop Tracker (" + State.saved.trackedShopItems.size() + " tracked)", this.width / 2, 10, 0xFF38BDF8);
		g.centeredText(this.font, "Click to track/untrack. You can also middle-click items inside any shop.", this.width / 2, 26, 0xFF9CA3AF);

		if (keys.isEmpty()) {
			g.centeredText(this.font, "Open any NPC shop to learn its items.", this.width / 2, (top + bottom) / 2, 0xFF8A919C);
			return;
		}

		int hover = rowAt(mouseX, mouseY);
		g.enableScissor(0, top, this.width, bottom);
		for (int i = 0; i < keys.size(); i++) {
			int y = top + i * (ROW_H + GAP) - (int) scroll;
			if (y + ROW_H < top || y > bottom) continue;
			String k = keys.get(i);
			ShopTracker.Recipe r = State.saved.shopRecipes.get(k);
			if (r == null) continue;
			boolean tracked = ShopTracker.isTracked(k);
			g.fill(left, y, left + widthBox, y + ROW_H, tracked ? 0xC0123A4A : 0xC01A1D23);
			if (i == hover) g.outline(left, y, widthBox, ROW_H, 0xFFFFFFFF);
			g.text(this.font, (tracked ? "★ " : "  ") + r.name, left + 6, y + 5, tracked ? 0xFF38BDF8 : 0xFFE8EAED, false);
			if (r.shop != null && !r.shop.isEmpty()) {
				int sw = this.font.width(r.shop);
				g.text(this.font, r.shop, left + widthBox - sw - 6, y + 5, 0xFF8A919C, false);
			}
		}
		g.disableScissor();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
		if (super.mouseClicked(e, doubleClick)) return true;
		if (e.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
		int idx = rowAt(e.x(), e.y());
		if (idx < 0) return false;
		ShopTracker.toggleTrack(keys.get(idx));
		this.minecraft.getSoundManager().play(Gfx.uiSound(SoundEvents.UI_BUTTON_CLICK, 1f));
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
