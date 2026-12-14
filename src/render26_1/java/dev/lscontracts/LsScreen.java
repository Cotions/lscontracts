package dev.lscontracts;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Base for the mod's screens (Minecraft 26.1 to 26.3 drawing calls). */
public abstract class LsScreen extends Screen {
	protected LsScreen(Component title) {
		super(title);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		super.extractRenderState(g, mouseX, mouseY, a);
		draw(g, mouseX, mouseY);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		if (dimBackground()) super.extractBackground(g, mouseX, mouseY, a);
	}

	/** Draw on top of the buttons. */
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {}

	/** False keeps the world fully visible behind the screen. */
	protected boolean dimBackground() {
		return true;
	}
}
