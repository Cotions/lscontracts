package dev.lscontracts.mixin;

import dev.lscontracts.ChatTags;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** After each edit of the chat box: open the [tag] list while you type "[fo" (vanilla only does that for commands). */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin {
	@Shadow protected EditBox input;
	@Shadow private CommandSuggestions commandSuggestions;

	@Inject(method = "onEdited", at = @At("TAIL"), require = 0)
	private void lscontracts$tagPopup(String value, CallbackInfo ci) {
		ChatTags.afterEdit(commandSuggestions, input);
	}
}
