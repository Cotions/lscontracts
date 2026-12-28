package dev.lscontracts;

/**
 * Decides when the AFK pet goes on and when the pet you had comes back.
 * AFK = no mouse or key input for a while. At a boss the boss pet wins, so nothing happens here until that's over.
 */
final class AutoPetAfk {
	String owed = "";
	private long lastInput;
	private boolean tried;
	private boolean restoring;

	void onInput(long now) {
		lastInput = now;
		tried = false;
		if (!owed.isEmpty()) restoring = true;
	}

	boolean away(long now, long afkMs) {
		if (lastInput == 0) lastInput = now;
		return now - lastInput >= afkMs;
	}

	boolean restoring() {
		return restoring;
	}

	void afterFight(String back) {
		if (!back.isEmpty()) owed = back;
		tried = true;
	}

	void onJoin() {
		tried = false;
	}

	String tick(long now, long afkMs, String afkPet, String current, String putBack, boolean busy, boolean nearBoss) {
		boolean away = away(now, afkMs);
		if (busy || nearBoss) return null;
		if (restoring) {
			restoring = false;
			String back = owed;
			owed = "";
			if (!back.isEmpty() && !afkPet.isEmpty() && current.equals(afkPet) && !back.equals(afkPet)) return back;
			return null;
		}
		if (!away || tried || afkPet.isEmpty() || current.equals(afkPet)) return null;
		tried = true;
		if (putBack.isEmpty()) return null;
		owed = putBack;
		return afkPet;
	}
}
