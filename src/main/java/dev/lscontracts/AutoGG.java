package dev.lscontracts;

import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;

/**
 * Store purchases say "All players that say 'GG' in chat will receive a LightCoin!".
 * Says "gg" once, 1.5 to 4 seconds later (like a person would), at most once every 15 seconds.
 */
public final class AutoGG {
	private AutoGG() {}

	private static final Pattern GG_WAVE = Pattern.compile("say\\W{0,3}gg\\W{0,3} in chat will receive");
	private static long sendAt, lastSent;

	/** n = normalized chat line. */
	public static void onChat(String n) {
		// Player messages contain " » ": someone typing the phrase doesn't count.
		if (!State.saved.autoGG || sendAt != 0 || n.contains(" » ") || !GG_WAVE.matcher(n).find()) return;
		long now = System.currentTimeMillis();
		if (now - lastSent < 15_000) return;
		sendAt = now + ThreadLocalRandom.current().nextLong(1500, 4000);
	}

	public static void tick(Minecraft mc) {
		if (sendAt == 0 || System.currentTimeMillis() < sendAt) return;
		sendAt = 0;
		if (!State.saved.autoGG || mc.player == null || mc.getConnection() == null) return;
		lastSent = System.currentTimeMillis();
		// Goes through the normal chat path, so clan-chat mode is handled like a typed message.
		mc.getConnection().sendChat("gg");
	}
}
