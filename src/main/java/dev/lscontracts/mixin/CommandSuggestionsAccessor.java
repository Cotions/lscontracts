package dev.lscontracts.mixin;

import com.mojang.brigadier.suggestion.Suggestions;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.components.CommandSuggestions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the [tag] list replace the (empty) server suggestions inside "/cc ...". */
@Mixin(CommandSuggestions.class)
public interface CommandSuggestionsAccessor {
	@Accessor("pendingSuggestions")
	void lscontracts$setPending(CompletableFuture<Suggestions> pending);
}
