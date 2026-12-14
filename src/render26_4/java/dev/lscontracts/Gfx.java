package dev.lscontracts;

import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientSuggestionContext;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/** Drawing, sound and suggestion calls that changed in Minecraft 26.4 (this copy: 26.4+). */
public final class Gfx {
	private Gfx() {}

	public static void sprite(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h) {
		g.blitSprite(GuiPipeline.TEXTURED, id, x, y, w, h);
	}

	public static SimpleSoundInstance uiSound(Holder<SoundEvent> sound, float pitch) {
		return SimpleSoundInstance.forUI(sound, pitch, 0.25f);
	}

	public static void chatCompletions(ClientPacketListener conn, ClientboundCustomChatCompletionsPacket.Action action, List<String> list) {
		if (conn.getSuggestionsProvider() instanceof ClientSuggestionContext c) c.modifyCustomCompletions(action, list);
	}

	public static void afterExtract(Screen screen, Consumer<GuiGraphicsExtractor> draw) {
		ScreenEvents.afterExtract(screen).register((s, g) -> draw.accept(g));
	}

	public static void addHud(Identifier id, Consumer<GuiGraphicsExtractor> draw) {
		HudElementRegistry.addLast(id, draw::accept);
	}
}
