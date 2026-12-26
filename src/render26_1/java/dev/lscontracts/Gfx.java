package dev.lscontracts;

import dev.lscontracts.mixin.SlotClickInvoker;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;

/** Drawing, sound, suggestion and slot click calls that changed in Minecraft 26.4 (this copy: 26.1 to 26.3). */
public final class Gfx {
	private Gfx() {}

	public static void sprite(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h) {
		g.blitSprite(RenderPipelines.GUI_TEXTURED, id, x, y, w, h);
	}

	public static SimpleSoundInstance uiSound(Holder<SoundEvent> sound, float pitch) {
		return SimpleSoundInstance.forUI(sound, pitch);
	}

	public static void chatCompletions(ClientPacketListener conn, ClientboundCustomChatCompletionsPacket.Action action, List<String> list) {
		conn.getSuggestionsProvider().modifyCustomCompletions(action, list);
	}

	public static void afterExtract(Screen screen, Consumer<GuiGraphicsExtractor> draw) {
		ScreenEvents.afterExtract(screen).register((s, g, mx, my, d) -> draw.accept(g));
	}

	public static void addHud(Identifier id, Consumer<GuiGraphicsExtractor> draw) {
		HudElementRegistry.addLast(id, (g, d) -> draw.accept(g));
	}

	/** Shift-click, the same way the game does it, so mods that lock slots (ItemLocks) can still refuse it. */
	public static void quickMove(AbstractContainerScreen<?> screen, Slot slot) {
		((SlotClickInvoker) screen).lscontracts$slotClicked(slot, slot.index, 0, ContainerInput.QUICK_MOVE);
	}
}
