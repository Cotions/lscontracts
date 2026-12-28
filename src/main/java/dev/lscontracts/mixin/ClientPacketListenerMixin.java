package dev.lscontracts.mixin;

import dev.lscontracts.AutoBooster;
import dev.lscontracts.PetSwap;
import dev.lscontracts.SilentRefresh;
import dev.lscontracts.Trackers;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reads the action bar text the server sends (e.g. "+1XP · 2,605/57,855"). Changes nothing. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	@Inject(method = "setActionBarText", at = @At("TAIL"))
	private void lscontracts$actionBar(ClientboundSetActionBarTextPacket packet, CallbackInfo ci) {
		Trackers.onActionBar(packet.text().getString());
	}

	@Inject(method = "setTitleText", at = @At("TAIL"))
	private void lscontracts$title(ClientboundSetTitleTextPacket packet, CallbackInfo ci) {
		Trackers.onTitle("title", packet.text().getString());
	}

	@Inject(method = "setSubtitleText", at = @At("TAIL"))
	private void lscontracts$subtitle(ClientboundSetSubtitleTextPacket packet, CallbackInfo ci) {
		Trackers.onTitle("subtitle", packet.text().getString());
	}

	/** You got hurt: AFK watch notes what did it (runs after the game handled it, on the game thread). */
	@Inject(method = "handleDamageEvent", at = @At("TAIL"), require = 0)
	private void lscontracts$damage(net.minecraft.network.protocol.game.ClientboundDamageEventPacket packet, CallbackInfo ci) {
		if (Minecraft.getInstance().isSameThread()) dev.lscontracts.AfkWatch.onDamagePacket(packet);
	}

	/** The server changed the chat completion list (it may have wiped our [tags]): put them back next tick. */
	@Inject(method = "handleCustomChatCompletions", at = @At("TAIL"), require = 0)
	private void lscontracts$completions(net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket packet, CallbackInfo ci) {
		if (Minecraft.getInstance().isSameThread()) dev.lscontracts.ChatTags.onServerCompletions();
	}

	/** Server rejected a local break (protected block snapped back): discard it so it isn't counted as mined. */
	@Inject(method = "handleBlockUpdate", at = @At("TAIL"), require = 0)
	private void lscontracts$blockUpdate(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
		if (Minecraft.getInstance().isSameThread()) Trackers.onServerBlockUpdate(packet.getPos(), packet.getBlockState());
	}

	/** Hidden refresh / manual pet swap / auto booster / counting your PVs: don't show the menu we asked for. Runs only on the game thread. */
	@Inject(method = "handleOpenScreen", at = @At("HEAD"), cancellable = true)
	private void lscontracts$openScreen(ClientboundOpenScreenPacket packet, CallbackInfo ci) {
		if (!Minecraft.getInstance().isSameThread()) return;
		if (SilentRefresh.onOpenScreen(packet.getContainerId(), packet.getTitle())
				|| dev.lscontracts.VaultSwitch.onOpenScreen(packet.getContainerId(), packet.getTitle())
				|| PetSwap.onOpenScreen(packet.getType(), packet.getContainerId(), packet.getTitle())
				|| AutoBooster.onOpenScreen(packet.getType(), packet.getContainerId(), packet.getTitle())) ci.cancel();
	}

	@Inject(method = "handleContainerContent", at = @At("HEAD"), cancellable = true)
	private void lscontracts$content(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
		if (!Minecraft.getInstance().isSameThread()) return;
		if (SilentRefresh.onContent(packet.containerId(), packet.items())) ci.cancel();
	}

	@Inject(method = "handleContainerContent", at = @At("TAIL"))
	private void lscontracts$contentTail(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
		if (!Minecraft.getInstance().isSameThread()) return;
		PetSwap.onContent(packet.containerId());
		AutoBooster.onContent(packet.containerId());
	}
}
