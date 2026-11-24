package dev.lscontracts;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;

/** Everything the HUD shows, plus the file it is cached in (config/lscontracts.json). */
public final class State {
	private State() {}

	/** Saved part. Holds only menu text and settings, never player names. */
	public static final class Saved {
		public List<Entry> contracts = new ArrayList<>();
		public List<Entry> pursuits = new ArrayList<>();
		public long contractsSyncedAt;
		public long pursuitsSyncedAt;
		public boolean hudVisible = true;
		public int hudX = 4;
		public int hudY = 4;
		public float hudScale = 1.0f;
		public boolean showTool = true;
		/** Commands the hotkeys send (without the slash). */
		public String contractsCommand = "contracts";
		public String pursuitsCommand = "clan pursuits";
		/** Hidden refresh right after "found a contract" / "completed a clan pursuit". */
		public boolean silentContracts = true;
		public boolean silentPursuits = true;

		// HUD sections
		public boolean showContracts = true;
		public boolean showPursuits = true;
		public boolean showBosses = true;
		public boolean showBlocks = true;
		public int blockTypesShown = 5;

		// Bosses
		public List<String> hiddenBossAreas = new ArrayList<>();
		public Map<String, Integer> bossRespawnSec = new java.util.HashMap<>();

		// Daily reward reminder (alert only)
		public boolean dailyAlert = true;
		public long dailyReadyAt;
		public boolean dailyAlerted;

		/** Warp names seen in the /warp menu (display name, command name). */
		public List<String[]> warps = new ArrayList<>();
		public String warpCommand = "warp";

		/** Card spots set in the move screen: key -> {x, y, scale%}. Missing = default stack. */
		public Map<String, int[]> cardPos = new java.util.HashMap<>();
		public boolean showBossHp = true;
		/** Floating boss timer spots -> boss area, learned when a boss spawns while you see the timer. */
		public Map<String, String> timerSpots = new java.util.HashMap<>();

		/** Your own player vaults as last seen: vault number -> items. */
		public Map<Integer, List<VaultItem>> vaults = new java.util.TreeMap<>();
		public Map<Integer, Long> vaultsSeenAt = new java.util.HashMap<>();
	}

	public static final class VaultItem {
		public String id;
		public String name;
		public int count;
		public int max;
		/** Same key = same item with same data (stackable together). */
		public String key;
	}

	public static Saved saved = new Saved();

	/** Session counters of confirmed local activity, per task type. Only ever go up. */
	public static final Map<TaskType, Long> counters = new EnumMap<>(TaskType.class);

	static {
		for (TaskType t : TaskType.values()) counters.put(t, 0L);
	}

	public static long counter(TaskType t) {
		return counters.get(t);
	}

	public static void add(TaskType t, long n) {
		if (n > 0) counters.merge(t, n, Long::sum);
	}

	/** Which counters come straight from server-side numbers (scoreboard) rather than client guesses. */
	public static final Map<TaskType, Boolean> exactSource = new EnumMap<>(TaskType.class);

	// ---- block tracker (this session) ----
	public static final Map<String, Long> sessionBlocks = new java.util.HashMap<>();
	public static long sessionBlockTotal;
	public static final Map<String, net.minecraft.world.item.ItemStack> sessionBlockIcons = new java.util.HashMap<>();
	public static long sessionStart;

	// ---- held tool ("Progress: 440/2k" in lore) ----
	public static String toolLabel;
	public static long toolProgress = -1, toolGoal = -1;
	/** Confirmed breaks with the tool since its lore last changed. */
	public static long toolLocal;
	/** Set to 0 when the tool's treasure chest pops ("Buried treasure!"), until the lore itself changes. -1 = unused. */
	public static long toolBase = -1;

	/** Tool progress to show: lore value (or 0 after a proc) plus confirmed breaks since. */
	public static long toolNow() {
		long base = toolBase >= 0 ? toolBase : toolProgress;
		return Math.min(toolGoal, base + toolLocal);
	}

	// ---- persistence ----
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("lscontracts.json");
	}

	public static void load() {
		Path f = file();
		if (Files.exists(f)) {
			try (Reader r = Files.newBufferedReader(f)) {
				Saved s = GSON.fromJson(r, Saved.class);
				if (s != null) saved = s;
			} catch (Exception e) {
				LsContracts.LOG.warn("Could not read {}: {}", f, e.toString());
			}
		}
		if (saved.contracts == null) saved.contracts = new ArrayList<>();
		if (saved.pursuits == null) saved.pursuits = new ArrayList<>();
		if (saved.hiddenBossAreas == null) saved.hiddenBossAreas = new ArrayList<>();
		if (saved.bossRespawnSec == null) saved.bossRespawnSec = new java.util.HashMap<>();
		if (saved.timerSpots == null) saved.timerSpots = new java.util.HashMap<>();
		if (saved.cardPos == null) saved.cardPos = new java.util.HashMap<>();
		if (saved.vaults == null) saved.vaults = new java.util.TreeMap<>();
		if (saved.vaultsSeenAt == null) saved.vaultsSeenAt = new java.util.HashMap<>();
		if (saved.warps == null) saved.warps = new ArrayList<>();
		for (Entry e : saved.pursuits) if (e.known()) e.type = TaskType.guess(Text.norm(e.task));
		rebase(saved.contracts);
		rebase(saved.pursuits);
	}

	public static void save() {
		try (Writer w = Files.newBufferedWriter(file())) {
			GSON.toJson(saved, w);
		} catch (Exception e) {
			LsContracts.LOG.warn("Could not save: {}", e.toString());
		}
	}

	public static void rebase(List<Entry> list) {
		for (Entry e : list) e.baseline = counter(e.type);
	}
}
