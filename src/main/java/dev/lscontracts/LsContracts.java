package dev.lscontracts;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LsContracts implements ClientModInitializer {
	public static final String MOD_ID = "lscontracts";
	public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

	private static KeyMapping openContracts, openPursuits, toggleHud, settings, warps, vaults;

	@Override
	public void onInitializeClient() {
		State.load();

		KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		openContracts = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.open_contracts", InputConstants.Type.KEYBOARD, InputConstants.KEY_J, cat));
		openPursuits = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.open_pursuits", InputConstants.Type.KEYBOARD, InputConstants.KEY_U, cat));
		toggleHud = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.toggle_hud", InputConstants.Type.KEYBOARD, InputConstants.KEY_H, cat));

		settings = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.settings", InputConstants.Type.KEYBOARD, InputConstants.KEY_Y, cat));

		warps = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.warps", InputConstants.Type.KEYBOARD, InputConstants.KEY_K, cat));

		vaults = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.vaults", InputConstants.Type.KEYBOARD, InputConstants.KEY_V, cat));
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.COMMAND.register(Vaults::onCommand);

		ClientTickEvents.END_CLIENT_TICK.register(LsContracts::tick);
		ClientReceiveMessageEvents.GAME.register(ChatWatcher::onGame);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "hud"), Hud::render);
	}

	/** The mod only does anything while you're connected to LightSkies. */
	public static boolean onLightSkies() {
		var server = Minecraft.getInstance().getCurrentServer();
		return server != null && server.ip != null && server.ip.toLowerCase(java.util.Locale.ROOT).contains("lightskies");
	}

	private static void tick(Minecraft mc) {
		if (!onLightSkies()) {
			// Swallow key presses so nothing fires later when you join LightSkies.
			for (KeyMapping k : new KeyMapping[] {openContracts, openPursuits, settings, warps, vaults, toggleHud}) while (k.consumeClick()) {}
			return;
		}
		Trackers.tick(mc);
		MenuReader.tick(mc);
		SilentRefresh.tick(mc);
		Daily.tick(mc);
		WorldTimers.tick(mc);

		// One key press sends one command, exactly like typing it. Nothing repeats or runs on its own.
		while (openContracts.consumeClick()) send(mc, State.saved.contractsCommand);
		while (openPursuits.consumeClick()) send(mc, State.saved.pursuitsCommand);
		while (settings.consumeClick()) {
			if (mc.gui.screen() == null) mc.gui.setScreen(new SettingsScreen());
		}
		while (warps.consumeClick()) {
			if (mc.gui.screen() == null) mc.gui.setScreen(new WarpScreen());
		}
		while (vaults.consumeClick()) {
			if (mc.gui.screen() == null) mc.gui.setScreen(new VaultScreen());
		}
		while (toggleHud.consumeClick()) {
			State.saved.hudVisible = !State.saved.hudVisible;
			State.save();
		}
	}

	static void send(Minecraft mc, String command) {
		ClientPacketListener conn = mc.getConnection();
		if (conn == null || mc.player == null || mc.gui.screen() != null || command == null || command.isBlank()) return;
		conn.sendCommand(command.startsWith("/") ? command.substring(1) : command);
	}
}
