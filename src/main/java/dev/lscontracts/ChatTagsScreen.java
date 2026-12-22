package dev.lscontracts;

import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Every chat [tag] the mod knows: built in, learned from your messages, or added here.
 * Click a tag to hide it from suggestions (or show it again). Type a name on top to add one.
 */
public class ChatTagsScreen extends LsScreen {
	private static final int ROW = 13, COLS = 3;

	private final Screen parent;
	private EditBox name;
	private String note = "";
	private double scroll;
	private int px, pw, top, bottom, colW;

	public ChatTagsScreen(Screen parent) {
		super(Component.literal("Chat [tags]"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		pw = Math.min(this.width - 20, 420);
		px = (this.width - pw) / 2;
		top = 58;
		bottom = this.height - 32;
		colW = pw / COLS;

		name = new EditBox(this.font, px, 22, pw - 64, 18, Component.literal("Tag"));
		name.setHint(Component.literal("Add a tag, like dices"));
		name.setMaxLength(24);
		addRenderableWidget(name);
		setInitialFocus(name);
		addRenderableWidget(Button.builder(Component.literal("Add"), b -> add()).bounds(px + pw - 60, 21, 60, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(this.width / 2 - 75, this.height - 26, 150, 20).build());
	}

	private void add() {
		String t = ChatTags.add(name.getValue());
		note = t == null ? "Only letters a-z, like dices or lucifer." : t + " added.";
		if (t != null) name.setValue("");
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int k = event.key();
		if (name.isFocused() && (k == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN || k == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER)) {
			add();
			return true;
		}
		return super.keyPressed(event);
	}

	private int contentH() {
		int n = ChatTags.everything().size();
		return (n + COLS - 1) / COLS * ROW;
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		g.centeredText(this.font, this.title, this.width / 2, 8, 0xFFFFFFFF);
		g.text(this.font, note.isEmpty() ? "White: suggested.  Green: learned or added.  Red: hidden (click to toggle)." : note,
				px, 46, note.isEmpty() ? 0xFF9A9A9A : 0xFFFFD866, false);

		g.fill(px, top, px + pw, bottom, 0x80101010);
		g.enableScissor(px, top, px + pw, bottom);
		List<ChatTags.Entry> list = ChatTags.everything();
		for (int i = 0; i < list.size(); i++) {
			ChatTags.Entry e = list.get(i);
			int x = px + (i % COLS) * colW, y = top + (i / COLS) * ROW - (int) scroll;
			if (y + ROW < top || y > bottom) continue;
			boolean hover = mouseY >= top && mouseY < bottom && mouseX >= x && mouseX < x + colW && mouseY >= y && mouseY < y + ROW;
			if (hover) g.fill(x, y, x + colW, y + ROW, 0x40FFFFFF);
			int color = e.hidden() ? 0xFFFF5555 : e.builtIn() ? 0xFFFFFFFF : 0xFF55FF55;
			g.text(this.font, (e.hidden() ? "✗ " : "") + e.tag(), x + 4, y + 2, color, false);
		}
		g.disableScissor();

		int viewH = bottom - top, contentH = contentH();
		if (contentH > viewH) {
			int barH = Math.max(16, viewH * viewH / contentH);
			int barY = top + (int) ((viewH - barH) * scroll / (contentH - viewH));
			g.fill(px + pw + 2, barY, px + pw + 5, barY + barH, 0xFFA0A0A0);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
		if (super.mouseClicked(e, doubleClick)) return true;
		if (e.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return false;
		double mx = e.x(), my = e.y();
		if (my < top || my >= bottom || mx < px || mx >= px + pw) return false;
		int col = (int) ((mx - px) / colW), row = (int) ((my - top + scroll) / ROW);
		int i = row * COLS + col;
		List<ChatTags.Entry> list = ChatTags.everything();
		if (col >= COLS || i < 0 || i >= list.size()) return false;
		ChatTags.Entry t = list.get(i);
		ChatTags.setHidden(t.tag(), !t.hidden());
		note = t.tag() + (t.hidden() ? " suggested again." : " hidden.");
		this.minecraft.getSoundManager().play(Gfx.uiSound(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
		return true;
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double dx, double dy) {
		scroll = Math.max(0, Math.min(scroll - dy * 20, Math.max(0, contentH() - (bottom - top))));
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
