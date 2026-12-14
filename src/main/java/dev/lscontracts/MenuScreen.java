package dev.lscontracts;

import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Everything the mod does, in one place: opened from a button on the Esc menu,
 * so you don't need to remember a key for each thing (the keys still work).
 */
public class MenuScreen extends LsScreen {
	private final Screen parent;

	public MenuScreen(Screen parent) {
		super(Component.literal("LS Contracts HUD"));
		this.parent = parent;
	}

	/** Adds the "LS Contracts HUD" button to the top-left of the Esc menu. */
	public static void afterInit(Minecraft mc, Screen screen, int width, int height) {
		if (!(screen instanceof PauseScreen ps) || !ps.showsPauseMenu() || !LsContracts.onLightSkies()) return;
		Screens.getWidgets(screen).add(Button.builder(Component.literal("LS Contracts HUD"), b -> Ui.setScreen(mc, new MenuScreen(screen)))
				.bounds(4, 4, 110, 20).build());
	}

	@Override
	protected void init() {
		State.Saved s = State.saved;
		int w = 150, h = 20, gap = 4;
		int x1 = this.width / 2 - w - 5, x2 = this.width / 2 + 5;
		int y = Math.max(36, this.height / 2 - 70);

		// Row 1: menus the server opens (closes this screen, then sends the command).
		addRenderableWidget(Button.builder(Component.literal("Contracts"), b -> runCommand(s.contractsCommand)).bounds(x1, y, w, h).build());
		addRenderableWidget(Button.builder(Component.literal("Clan pursuits"), b -> runCommand(s.pursuitsCommand)).bounds(x2, y, w, h).build());
		y += h + gap;

		// Row 2: the mod's own screens.
		addRenderableWidget(Button.builder(Component.literal("Warps"), b -> Ui.setScreen(this.minecraft, new WarpScreen())).bounds(x1, y, w, h).build());
		addRenderableWidget(Button.builder(Component.literal("Vault search"), b -> Ui.setScreen(this.minecraft, new VaultScreen())).bounds(x2, y, w, h).build());
		y += h + gap;

		// Row 3: HUD.
		addRenderableWidget(Button.builder(hudLabel(), b -> {
			s.hudVisible = !s.hudVisible;
			State.save();
			b.setMessage(hudLabel());
		}).bounds(x1, y, w, h).build());
		addRenderableWidget(Button.builder(Component.literal("Move / resize cards"), b -> Ui.setScreen(this.minecraft, new HudEditScreen(this)))
				.bounds(x2, y, w, h).build());
		y += h + gap;

		// Row 4: chat + settings.
		addRenderableWidget(Button.builder(Component.literal("Open clan chat"), b -> ClanChat.openClanChat(this.minecraft))
				.bounds(x1, y, w, h).build());
		addRenderableWidget(Button.builder(Component.literal("Settings"), b -> Ui.setScreen(this.minecraft, new SettingsScreen(this)))
				.bounds(x2, y, w, h).build());
		y += h + gap;

		// Row 5: alerts + deaths.
		addRenderableWidget(Button.builder(Component.literal("Alerts & pets"), b -> Ui.setScreen(this.minecraft, new AlertsScreen(this)))
				.bounds(x1, y, w, h).build());
		addRenderableWidget(Button.builder(Component.literal("Deaths (" + s.deaths.size() + ")"), b -> Ui.setScreen(this.minecraft, new DeathsScreen(this)))
				.bounds(x2, y, w, h).build());
		y += h + gap + 10;

		addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(this.width / 2 - 100, y, 200, h).build());
	}

	private void runCommand(String command) {
		Ui.setScreen(this.minecraft, null);
		this.minecraft.mouseHandler.grabMouse();
		CommandGate.send(command);
	}

	private static Component hudLabel() {
		return Component.literal("HUD: " + (State.saved.hudVisible ? "shown" : "hidden"));
	}

	@Override
	public void onClose() {
		Ui.setScreen(this.minecraft, parent);
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		g.centeredText(this.font, this.title, this.width / 2, Math.max(16, this.height / 2 - 92), 0xFFFFFFFF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
