package dev.lscontracts;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * Small picker: press the warp key, then 1-8 (or click). Sends "/warp <name>" once, like typing it.
 * The list comes from the last time you opened the server's /warp menu.
 */
public class WarpScreen extends LsScreen {
	private static final int MAX = 8;
	/** Number keys 1-8. Minecraft's own constants: the raw numbers changed in 26.3. */
	private static final int[] NUMBER_KEYS = {
			com.mojang.blaze3d.platform.InputConstants.KEY_1, com.mojang.blaze3d.platform.InputConstants.KEY_2,
			com.mojang.blaze3d.platform.InputConstants.KEY_3, com.mojang.blaze3d.platform.InputConstants.KEY_4,
			com.mojang.blaze3d.platform.InputConstants.KEY_5, com.mojang.blaze3d.platform.InputConstants.KEY_6,
			com.mojang.blaze3d.platform.InputConstants.KEY_7, com.mojang.blaze3d.platform.InputConstants.KEY_8};

	public WarpScreen() {
		super(Component.literal("Warps"));
	}

	@Override
	protected void init() {
		List<String[]> w = State.saved.warps;
		int bw = 180, bh = 20, gap = 3;
		int n = Math.min(MAX, w.size());
		int top = this.height / 2 - (n * (bh + gap)) / 2;
		for (int i = 0; i < n; i++) {
			String[] warp = w.get(i);
			int idx = i;
			addRenderableWidget(Button.builder(Component.literal((i + 1) + "  " + warp[0]), b -> go(idx))
					.bounds(this.width / 2 - bw / 2, top + i * (bh + gap), bw, bh).build());
		}
	}

	private void go(int i) {
		List<String[]> w = State.saved.warps;
		if (i < 0 || i >= w.size()) return;
		String cmd = State.saved.warpCommand + " " + w.get(i)[1];
		Minecraft mc = Minecraft.getInstance();
		onClose();
		LsContracts.send(mc, cmd);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int k = event.key();
		for (int i = 0; i < NUMBER_KEYS.length; i++) {
			if (k == NUMBER_KEYS[i]) {
				go(i);
				return true;
			}
		}
		return super.keyPressed(event);
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		if (State.saved.warps.isEmpty()) {
			g.centeredText(this.font, "No warps yet. Open /warp once so the list gets saved.", this.width / 2, this.height / 2, 0xFFE8EAED);
		} else {
			int n = Math.min(MAX, State.saved.warps.size());
			g.centeredText(this.font, "Warps  (press 1-" + n + ", Esc to cancel)", this.width / 2, this.height / 2 - (n * 23) / 2 - 16, 0xFF38BDF8);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
