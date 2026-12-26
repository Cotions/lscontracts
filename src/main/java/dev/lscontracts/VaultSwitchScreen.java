package dev.lscontracts;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Shown between two vaults, with the same PV buttons in the same place (see VaultPanel). */
public class VaultSwitchScreen extends LsScreen {
	public VaultSwitchScreen() {
		super(Component.literal("Player vaults"));
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		g.centeredText(this.font, VaultSwitch.status, this.width / 2, this.height / 2 - 4, 0xFFE8EAED);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
