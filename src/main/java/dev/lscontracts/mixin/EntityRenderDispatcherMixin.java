package dev.lscontracts.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.lscontracts.Pets;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Skips drawing pets you chose to hide. The entity is still there; it just isn't drawn.
 * Only asks for the entity, so it fits every version (26.3 added a partialTicks parameter).
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"))
	private boolean lscontracts$hidePet(boolean original, @Local(argsOnly = true) Entity entity) {
		return original && !Pets.hide(entity);
	}
}
