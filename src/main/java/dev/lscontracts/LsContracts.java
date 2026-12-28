package dev.lscontracts;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LsContracts implements ClientModInitializer {
	public static final String MOD_ID = "lscontracts";
	public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

	private static KeyMapping openContracts, openPursuits, toggleHud, settings, warps, vaults, clanChat, relics, money, pets;
	private static boolean openAutoPetSettings;

	@Override
	public void onInitializeClient() {
		State.load();
		Bosses.loadExtra();
		AutoPet.init();

		KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		openContracts = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.open_contracts", InputConstants.KEY_J, cat));
		openPursuits = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.open_pursuits", InputConstants.KEY_U, cat));
		toggleHud = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.toggle_hud", InputConstants.KEY_H, cat));

		settings = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.settings", InputConstants.KEY_Y, cat));

		warps = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.warps", InputConstants.KEY_K, cat));

		vaults = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.vaults", InputConstants.KEY_V, cat));
		// Opens the chat box aimed at your clan (T stays public).
		clanChat = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.clan_chat_open", InputConstants.KEY_Z, cat));
		relics = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.relics", InputConstants.KEY_N, cat));
		// No key by default: set one in Controls.
		money = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.money", InputConstants.UNKNOWN.getValue(), cat));
		pets = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.lscontracts.pets", InputConstants.KEY_R, cat));
		Relics.init();
		Christmas.init();
		ShopTracker.init();
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.CHAT.register(ChatTags::onSend);
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.ALLOW_CHAT.register(ClanChat::allowChat);
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.COMMAND.register(Vaults::onCommand);
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.COMMAND.register(TrashPanel::onCommand);
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.ALLOW_COMMAND.register(ClanGuard::allow);
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.ALLOW_COMMAND.register(ClanChat::allowCommand);
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.ALLOW_COMMAND.register(CommandGate::allow);
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.COMMAND.register(CommandGate::onSent);
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.COMMAND.register(ClanChat::onCommand);
		net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents.COMMAND.register(ChatTags::onCommand);
		if (!AutoPet.standaloneLoaded()) {
			net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) ->
					dispatcher.register(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("autopet").executes(c -> {
						openAutoPetSettings = true;
						return 1;
					})));
		}
		net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level.isClientSide() && onLightSkies()) {
				AutoPet.onAttack();
				if (entity instanceof net.minecraft.world.entity.LivingEntity
						&& !(entity instanceof net.minecraft.world.entity.player.Player)) {
					AutoBooster.onMobActivity();
				}
			}
			return net.minecraft.world.InteractionResult.PASS;
		});
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			ClanChat.onJoin();
			Pets.onJoin();
			PetSwap.onJoin();
			AutoPet.onJoin();
			PetReminder.onJoin();
			AutoBooster.onJoin();
			VaultSwitch.onJoin();
			AfkWatch.onJoin();
			CommandGate.reset();
			Callouts.onJoin();
			Daily.onJoin();
			Christmas.onJoin();
			Materials.onJoin();
		});
		net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register(ClanChat::afterInit);
		net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register(ConfigScreen::afterInit);
		net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register(VaultPanel::afterInit);
		net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register(TrashPanel::afterInit);
		net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register(ShopTracker::afterInit);

		ClientTickEvents.END_CLIENT_TICK.register(LsContracts::tick);
		ClientReceiveMessageEvents.GAME.register(ChatWatcher::onGame);
		ClientReceiveMessageEvents.ALLOW_GAME.register(ChatFilter::allow);
		Gfx.addHud(Identifier.fromNamespaceAndPath(MOD_ID, "relics"), g -> {
			Relics.render(g);
			Christmas.render(g);
		});
		Gfx.addHud(Identifier.fromNamespaceAndPath(MOD_ID, "hud"), Hud::render);
		Gfx.addHud(Identifier.fromNamespaceAndPath(MOD_ID, "alerts"), g -> {
			if (LsContracts.onLightSkies()) {
				Pets.render(g);
				Alerts.render(g);
				AfkRecorder.render(g);
			}
		});
	}

	/** The mod only does anything while you're connected to LightSkies. */
	public static boolean onLightSkies() {
		var server = Minecraft.getInstance().getCurrentServer();
		return server != null && server.ip != null && server.ip.toLowerCase(java.util.Locale.ROOT).contains("lightskies");
	}

	private static void tick(Minecraft mc) {
		if (!onLightSkies()) {
			// Swallow key presses so nothing fires later when you join LightSkies.
			for (KeyMapping k : new KeyMapping[] {openContracts, openPursuits, settings, warps, vaults, toggleHud, clanChat, relics, money, pets}) while (k.consumeClick()) {}
			AfkRecorder.tick(mc, false);
			return;
		}
		CommandGate.tick(mc);
		ClanChat.tick();
		ClanGuard.tick(mc);
		ChatTags.tick(mc);
		AutoWarp.tick(mc);
		Alerts.tick(mc);
		Deaths.tick(mc);
		AfkWatch.tick(mc);
		MiningRate.tick();
		Materials.tick(mc);
		if (openAutoPetSettings) {
			openAutoPetSettings = false;
			Ui.setScreen(mc, new ConfigScreen(null, "Pets"));
		}
		Pets.tick(mc);
		PetSwap.tick(mc);
		AutoPet.tick(mc);
		AutoBooster.tick(mc);
		Trackers.tick(mc);
		MenuReader.tick(mc);
		SilentRefresh.tick(mc);
		Daily.tick(mc);
		WorldTimers.tick(mc);
		Callouts.tick(mc); // after the timers are up to date
		PetReminder.tick(mc); // same
		VaultSwitch.tick(mc);
		VaultPanel.tick(mc);
		TrashPanel.tick(mc);
		Relics.tick(mc);
		Christmas.tick(mc);

		// One key press sends one command, exactly like typing it. Nothing repeats or runs on its own.
		while (openContracts.consumeClick()) send(mc, State.saved.contractsCommand);
		while (openPursuits.consumeClick()) send(mc, State.saved.pursuitsCommand);
		while (settings.consumeClick()) {
			if (Ui.screen(mc) == null) Ui.setScreen(mc, new ConfigScreen(null));
		}
		while (warps.consumeClick()) {
			if (Ui.screen(mc) == null) Ui.setScreen(mc, new WarpScreen());
		}
		while (vaults.consumeClick()) {
			if (Ui.screen(mc) == null) Ui.setScreen(mc, new VaultScreen());
		}
		while (money.consumeClick()) {
			if (Ui.screen(mc) == null) Ui.setScreen(mc, new MoneyScreen(null));
		}
		while (pets.consumeClick()) {
			if (Ui.screen(mc) == null) Ui.setScreen(mc, new PetSwapScreen());
		}
		while (clanChat.consumeClick()) ClanChat.openClanChat(mc);
		while (relics.consumeClick()) {
			State.saved.relicFinder = !State.saved.relicFinder;
			State.save();
		}
		while (toggleHud.consumeClick()) {
			State.saved.hudVisible = !State.saved.hudVisible;
			State.save();
		}
	}

	/** How to open the pet swapper: "Press R" (your key), or "Use /pets" if it has no key. */
	static String petsKey() {
		return pets.isUnbound() ? "Use /pets" : "Press " + pets.getTranslatedKeyMessage().getString();
	}

	/** A line in your own chat. Nothing is sent. */
	static void say(String text) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) return;
		Ui.chat(mc).addClientSystemMessage(Component.literal("[LS HUD] ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(text).withStyle(ChatFormatting.WHITE)));
	}

	static void send(Minecraft mc, String command) {
		ClientPacketListener conn = mc.getConnection();
		if (conn == null || mc.player == null || Ui.screen(mc) != null || command == null || command.isBlank()) return;
		CommandGate.send(command);
	}
}
