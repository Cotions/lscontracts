package dev.lscontracts.mixin;

import dev.lscontracts.Trackers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observes the client's own block breaks so they can be confirmed against the server later. Changes nothing. */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
	@Shadow @Final private Minecraft minecraft;

	@Unique private BlockState lscontracts$before;

	@Inject(method = "destroyBlock", at = @At("HEAD"))
	private void lscontracts$head(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		lscontracts$before = minecraft.level != null ? minecraft.level.getBlockState(pos) : null;
	}

	@Inject(method = "destroyBlock", at = @At("RETURN"))
	private void lscontracts$ret(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValueZ() && lscontracts$before != null) Trackers.onLocalBreak(pos, lscontracts$before);
		lscontracts$before = null;
	}
}
