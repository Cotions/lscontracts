package dev.lscontracts;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Drag cards to move them, scroll over one to resize, right-click to put it back in the default stack. */
public class HudEditScreen extends LsScreen {
	private final Screen parent;
	private String dragging;
	private double offX, offY;

	public HudEditScreen(Screen parent) {
		super(Component.literal("Move HUD"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		Hud.editing = true;
		int y = this.height - 28;
		addRenderableWidget(Button.builder(Component.literal("Reset all"), b -> {
			State.saved.cardPos.clear();
			State.saved.hudScale = 1f;
			State.save();
		}).bounds(this.width / 2 - 104, y, 100, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(this.width / 2 + 4, y, 100, 20).build());
	}

	private Hud.Placed at(double mx, double my) {
		for (int i = Hud.placed.size() - 1; i >= 0; i--) {
			Hud.Placed p = Hud.placed.get(i);
			if (p.contains(mx, my)) return p;
		}
		return null;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		Hud.Placed p = at(event.x(), event.y());
		if (p == null) return false;
		// Button numbers differ between Minecraft versions (26.3 moved them), so use its own constants.
		if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) { // right-click: back to default stack
			State.saved.cardPos.remove(p.key());
			State.save();
			return true;
		}
		if (event.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return false;
		dragging = p.key();
		offX = event.x() - p.x();
		offY = event.y() - p.y();
		State.saved.cardPos.put(p.key(), new int[] {(int) p.x(), (int) p.y(), Math.round(p.scale() * 100)});
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (dragging == null) return super.mouseDragged(event, dx, dy);
		int[] pos = State.saved.cardPos.get(dragging);
		if (pos != null) {
			pos[0] = (int) Math.round(event.x() - offX);
			pos[1] = (int) Math.round(event.y() - offY);
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (dragging != null) {
			dragging = null;
			State.save();
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		Hud.Placed p = at(x, y);
		if (p == null || scrollY == 0) return false;
		int[] pos = State.saved.cardPos.computeIfAbsent(p.key(), k -> new int[] {(int) p.x(), (int) p.y(), Math.round(p.scale() * 100)});
		pos[2] = Math.max(50, Math.min(200, pos[2] + (scrollY > 0 ? 10 : -10)));
		State.save();
		return true;
	}

	@Override
	protected boolean dimBackground() {
		return false; // No blur/dim: the HUD has to stay visible while you move it.
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		Hud.Placed hover = at(mouseX, mouseY);
		for (Hud.Placed p : Hud.placed) {
			int col = p == hover || p.key().equals(dragging) ? 0xFFFFFFFF : 0x80FFFFFF;
			int x1 = (int) p.x() - 1, y1 = (int) p.y() - 1, x2 = (int) (p.x() + p.w()) + 1, y2 = (int) (p.y() + p.h()) + 1;
			g.fill(x1, y1, x2, y1 + 1, col);
			g.fill(x1, y2 - 1, x2, y2, col);
			g.fill(x1, y1, x1 + 1, y2, col);
			g.fill(x2 - 1, y1, x2, y2, col);
		}
		String help = "Drag to move  •  Scroll to resize  •  Right-click to reset a card";
		g.centeredText(this.font, help, this.width / 2, this.height - 42, 0xFFE8EAED);
		if (hover != null) {
			int[] pos = State.saved.cardPos.get(hover.key());
			int pct = pos != null ? pos[2] : Math.round(hover.scale() * 100);
			g.text(this.font, pct + "%", mouseX + 8, mouseY - 10, 0xFFFFFFFF, true);
		}
	}

	@Override
	public void onClose() {
		Hud.editing = false;
		State.save();
		Ui.setScreen(this.minecraft, parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
