package dev.lscontracts;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.screens.Screen;

/** Screen access for Minecraft 26.1 (screens live on Minecraft itself). */
public final class Ui {
	private Ui() {}

	public static Screen screen(Minecraft mc) {
		return mc.screen;
	}

	public static void setScreen(Minecraft mc, Screen screen) {
		mc.setScreen(screen);
	}

	public static BossHealthOverlay bossOverlay(Minecraft mc) {
		return mc.gui.getBossOverlay();
	}
}
