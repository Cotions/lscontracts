package dev.lscontracts;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/** Daily reward reminder from the join message ("Daily reward ready in 3h 12m!" / "is READY!"). Alert only. */
public final class Daily {
	private Daily() {}

	private static final Pattern IN = Pattern.compile("daily reward ready in ((\\d+)h)? ?((\\d+)m)?");
	private static final long BANNER_MS = 10_000;
	private static long bannerUntil;

	public static void onChat(String n) {
		if (n.contains("daily reward is ready")) {
			State.saved.dailyReadyAt = System.currentTimeMillis();
			State.saved.dailyAlerted = false;
			State.save();
			return;
		}
		Matcher m = IN.matcher(n);
		if (m.find() && (m.group(2) != null || m.group(4) != null)) {
			long h = m.group(2) != null ? Long.parseLong(m.group(2)) : 0;
			long min = m.group(4) != null ? Long.parseLong(m.group(4)) : 0;
			// Server rounds down to the minute; add one so we never alert early.
			State.saved.dailyReadyAt = System.currentTimeMillis() + (h * 60 + min + 1) * 60_000;
			State.saved.dailyAlerted = false;
			State.save();
		}
	}

	public static void tick(Minecraft mc) {
		State.Saved s = State.saved;
		if (!s.dailyAlert || s.dailyReadyAt <= 0 || s.dailyAlerted || mc.player == null) return;
		if (System.currentTimeMillis() >= s.dailyReadyAt) {
			s.dailyAlerted = true;
			State.save();
			bannerUntil = System.currentTimeMillis() + BANNER_MS;
			mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.2f));
		}
	}

	public static boolean bannerVisible() {
		return System.currentTimeMillis() < bannerUntil;
	}

	/** HUD line: "in 2:14:05" before, "READY" after; null when unknown. */
	public static String status() {
		long at = State.saved.dailyReadyAt;
		if (at <= 0) return null;
		long left = (at - System.currentTimeMillis()) / 1000;
		if (left <= 0) return "READY";
		return left >= 3600 ? (left / 3600) + "h " + (left % 3600) / 60 + "m" : Bosses.mmss(left);
	}
}
