package dev.lscontracts.mixin;

import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The game's own "slot was clicked" step, for the Deposit button (26.4 changed what it takes). */
@Mixin(AbstractContainerScreen.class)
public interface SlotClickInvoker {
	@Invoker("slotClicked")
	void lscontracts$slotClicked(SlotWidget slot, int slotId, int button, ContainerInput input);
}
