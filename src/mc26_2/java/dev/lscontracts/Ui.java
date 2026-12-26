package dev.lscontracts;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.screens.Screen;

/** Screen access for Minecraft 26.2 and newer (screens live on mc.gui). */
public final class Ui {
	private Ui() {}

	public static Screen screen(Minecraft mc) {
		return mc.gui.screen();
	}

	public static void setScreen(Minecraft mc, Screen screen) {
		mc.gui.setScreen(screen);
	}

	public static BossHealthOverlay bossOverlay(Minecraft mc) {
		return mc.gui.hud.getBossOverlay();
	}

	public static net.minecraft.client.gui.components.ChatComponent chat(Minecraft mc) {
		return mc.gui.hud.getChat();
	}

	public static net.minecraft.client.Camera camera(Minecraft mc) {
		return mc.gameRenderer.mainCamera();
	}

	/** The game's main frame (for screenshots). */
	public static com.mojang.blaze3d.pipeline.RenderTarget mainTarget(Minecraft mc) {
		return mc.gameRenderer.mainRenderTarget();
	}
}
