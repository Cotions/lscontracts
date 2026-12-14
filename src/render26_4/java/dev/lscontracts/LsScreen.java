package dev.lscontracts;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Base for the mod's screens (Minecraft 26.4+ drawing calls). */
public abstract class LsScreen extends Screen {
	protected LsScreen(Component title) {
		super(title);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g) {
		super.extractRenderState(g);
		draw(g, g.mouseX(), g.mouseY());
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g) {
		if (dimBackground()) super.extractBackground(g);
	}

	/** Draw on top of the buttons. */
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {}

	/** False keeps the world fully visible behind the screen. */
	protected boolean dimBackground() {
		return true;
	}
}
