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

		/** Smallest gap between two commands (ms). 0 = off. Stops "sending commands too fast" kicks. */
		public int commandGapMs = 1000;
		/** Clan chat switch on the chat screen, and the server command it sends. */
		public boolean clanChatButton = true;
		public String clanChatCommand = "clan c";
		/** One message to the clan: "/cc <message>". */
		public String clanChatSendCommand = "cc";

		// On-screen alerts
		public boolean alertDrops = true;
		/** Flash your own mining finds at or below this chance (%). Server "RARE FIND" broadcasts about you always flash. */
		public double alertDropPct = 0.003;
		public boolean alertBossDrops = true;
		/** Flash boss rewards at or below this chance (%). */
		public double alertBossDropPct = 5;
		public boolean alertBossSoon = true;
		public int alertBossLeadSec = 15;
		public boolean alertDeaths = true;
		public boolean alertSound = true;
		public boolean alertTreasure = true;

		// Chat filter: hide other people's coinflips under these amounts (credits ☀ / lightcoins ¢).
		public boolean filterCoinflips = false;
		public long coinflipMinCredits = 2_000_000;
		public long coinflipMinCoins = 100;
		/** Rare find / crate lines for these items are hidden (yours too): too common to care. */
		public boolean filterDrops = false;
		public List<String> hiddenDrops = new ArrayList<>(List.of("Fortunate Rune", "Efficient Rune", "Greedy Rune", "Scholar Rune"));
		// Pets: hide the floating pet, show it as a potion-style icon instead.
		public boolean hidePets = false;
		/** Hide "Relic Pet dug up X!" when X is in hiddenDrops or relicHidden. */
		public boolean filterPetProcs = false;
		/** Hide server promo announcements (Report a Bug, Looking for Staff, Join Discord, Simple Voice Chat). */
		public boolean filterAnnouncements = false;
		public List<String> relicHidden = new ArrayList<>(List.of("Golden Axolotl Stone", "Golden Spider Stone", "Golden Rabbit Stone",
				"Tier 2 Crystal", "Tier 3 Crystal", "Sunken Key"));
		public boolean petBadge = true;
		/** Pet from the last "You equipped X!" line, lowercase ("" = not seen yet). */
		public String petName = "";
		public boolean petEquipped = true;
		/** Pets seen in /pets, lowercase without tier, for the fast pet picker. */
		public List<String> knownPets = new ArrayList<>();
		/** Pinned pets shown first in the pet picker (slots 1-9). */
		public List<String> pinnedPets = new ArrayList<>();
		/** Pet to wear at bosses, for the reminder ("" = no reminder). Only used if it's in knownPets. */
		public String bossPet = "halo pet";
		/** After the boss, remind you to put petBeforeBoss back on. */
		public boolean petBackReminder = true;
		/** Pet you had on before the boss pet. */
		public String petBeforeBoss = "";
		/** Mining reminder: "" = off, "any" = any pet that helps mining is fine, or the one pet you want on. */
		public String miningPet = PetReminder.ANY;
		/** Last mining pet you had on, to suggest it. */
		public String lastMiningPet = "";
		/** Your last deaths (time + what the server said). */
		public List<Death> deaths = new ArrayList<>();

		// AFK watch
		/** Your PvP as the server last said: "on", "off" or "" (not seen yet). */
		public String pvp = "";
		/** Screenshots + who was near when something hits you while standing still. */
		public boolean afkShots = true;
		public boolean afkShotsPvpOffOnly = true;
		/** Rolling video while AFK; a hit saves ~30 s before + 15 s after (needs ffmpeg). */
		/* Was "afkVideo" (on by default); renamed so everyone starts with it off. */
		public boolean afkRecording = false;
		/** After a hit, turn the camera to the top suspect for ~3 s, then back. */
		public boolean afkTurnToSuspect = true;
		/** Summary of what you got while AFK, when you come back. */
		public boolean afkSummary = true;
		public int afkSessionMinutes = 2;
		public List<AfkEntry> afkLog = new ArrayList<>();

		// HUD sections
		public boolean showContracts = true;
		public boolean showPursuits = true;
		public boolean showBosses = true;
		public boolean showBlocks = true;
		public int blockTypesShown = 5;
		public boolean showMoney = false;
		/** Period the money card shows, in seconds (0 = since you started). */
		public int moneyPeriodSec = 600;
		public boolean moneyBlocks = true;
		public boolean moneyForge = true;
		public boolean moneyXp = false;
		public boolean moneyLastBlock = false;

		/** Tell the clan about a boss 60 s before it spawns (one person with the mod sends it). */
		public boolean bossCallouts = false;
		public List<String> calloutMutedAreas = new ArrayList<>();
		/** Player ids seen in a clan (clan chat showed up). Only these send callouts, so an alt without a clan never tries. */
		public java.util.Set<String> inClan = new java.util.HashSet<>();

		// Relic finder
		/** Markers + card for the relics you still need in the area you're in. */
		public boolean relicFinder = false;
		/** On-screen markers for this many of the nearest relics (0 = card only). */
		public int relicMarkers = 5;
		public boolean showRelics = true;
		/** Player id (alts have their own relics) -> found relics as "x y z". */
		public Map<String, java.util.Set<String>> relicsFound = new java.util.HashMap<>();
		/** Player id -> area -> the server's own count ("Found 40/125"). */
		public Map<String, Map<String, Integer>> relicCounts = new java.util.HashMap<>();
		/** Player id -> found Christmas quest spots as "Category:x y z". */
		public Map<String, java.util.Set<String>> christmasFound = new java.util.HashMap<>();
		/** Player id -> active Christmas quest categories currently shown (auto-updated from chat & /quests). */
		public Map<String, java.util.Set<String>> christmasActive = new java.util.HashMap<>();
		/** Draw a vertical beam through walls where Santa drops a present in Christmas. */
		public boolean santaBeams = true;

		// Bosses
		public List<String> hiddenBossAreas = new ArrayList<>();
		/** Areas whose boss gets no "spawning soon" flash (timer still shown). */
		public List<String> mutedBossAreas = new ArrayList<>();
		public Map<String, Integer> bossRespawnSec = new java.util.HashMap<>();
		/** Bosses not built in (e.g. the frozen boss), learned from "[Bosses] X has spawned in the Y!": name -> area. */
		public Map<String, String> extraBosses = new java.util.LinkedHashMap<>();
		/** Areas you auto-warp to when their boss is about to spawn (empty = auto warp off). */
		public List<String> autoWarpAreas = new ArrayList<>();
		/** Warp this many seconds before the spawn (0 = when it spawns). */
		public int autoWarpLeadSec = 10;

		// Chat
		/** Suggest chat [tags] like [bal] while typing. */
		public boolean chatTagSuggest = true;
		/** Extra [tags] learned from your own messages (the server replaced them). */
		public List<String> chatTagsLearned = new ArrayList<>();
		/** [tags] you sent that the server left as plain text: not real, so not suggested. */
		public List<String> chatTagsBad = new ArrayList<>();

		// Daily, rank (/claim), and /keyall rewards
		public boolean dailyAlert = true;
		public boolean autoDaily = false;
		public boolean autoClaim = false;
		public boolean autoKeyall = false;
		public long dailyReadyAt;
		public boolean dailyAlerted;
		/** Player id -> next /claim ready time (epoch ms). */
		public Map<String, Long> claimReadyAt = new java.util.HashMap<>();
		/** Player ids that don't have permission for /claim (e.g. below GALAXY rank). */
		public java.util.Set<String> claimNoPerm = new java.util.HashSet<>();
		/** Player id -> next /keyall ready time (epoch ms). */
		public Map<String, Long> keyallReadyAt = new java.util.HashMap<>();
		/** Player ids that don't have permission for /keyall. */
		public java.util.Set<String> keyallNoPerm = new java.util.HashSet<>();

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
		/** Player id -> how many vaults the rank gives, once "Find my PVs" was used. */
		public Map<String, Integer> pvCount = new java.util.HashMap<>();
		/** PV numbers and the Deposit button on an open vault. */
		public boolean pvButtons = true;
		public boolean pvDepositHotbar = true;
		/** "Trash" button on /trash menus + middle-click to mark junk items. */
		public boolean trashButton = true;
		public boolean trashHotbar = false;
		/** Normalised item names marked as junk for the Trash button. */
		public java.util.Set<String> trashItems = new java.util.HashSet<>();

		// Shop goal tracker & compressed materials HUD
		public boolean showShopTracker = true;
		public boolean showMaterials = false;
		/** Normalised item name -> shop recipe (learned automatically when opening NPC shops). */
		public Map<String, ShopTracker.Recipe> shopRecipes = new java.util.LinkedHashMap<>();
		/** Normalised keys of shop items currently pinned to the HUD tracker. */
		public List<String> trackedShopItems = new ArrayList<>();

		// Auto booster (off by default)
		public boolean autoBooster = false;
		/** Legacy single-booster fields (migrated into miningBoosters / mobBoosters). */
		public String miningBooster = "";
		public String mobBooster = "";
		/** Booster keys ("<type> <mult>", max 1 per type) for mining. */
		public List<String> miningBoosters = new ArrayList<>();
		/** Booster keys ("<type> <mult>", max 1 per type) for fighting/killing mobs. */
		public List<String> mobBoosters = new ArrayList<>();
		/** Cancel active boosters after this many seconds of no mining or mob activity. */
		public int boosterIdleSec = 5;
		/** Server command for boosters ("booster" -> /booster and /booster cancel). */
		public String boosterCommand = "booster";
		/** Boosters seen in /booster: key -> last seen remaining length (e.g. "2d 22h 3m"). */
		public Map<String, String> knownBoosters = new java.util.LinkedHashMap<>();

		// Integrated Auto Pet (replaces standalone lsautopet; off by default unless migrated from lsautopet.json)
		public boolean autoPet = false;
		public boolean autoPetMigrated = false;
		/** Pet to swap to 30s before a boss spawns ("" = off). */
		public String autoPetBoss = "";
		/** Pet to swap back to after a boss ("" = whichever pet you wore before). */
		public String autoPetNormal = "";
		/** Pet to swap to while AFK ("" = off). */
		public String autoPetAfk = "";
		public int autoPetAfkMinutes = 2;
		/** Pet owed when returning from AFK (saved across restarts). */
		public String autoPetAfkOwed = "";
	}

	public static final class Death {
		public long at;
		public String text;
	}

	public static final class AfkEntry {
		public long at;
		/** "hit" or "session". */
		public String kind;
		public String title;
		public List<String> lines = new ArrayList<>();
		/** Screenshot file names (in .minecraft/screenshots). */
		public List<String> shots = new ArrayList<>();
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

	/** XP from blocks you broke yourself (AFK mining stations don't count toward clan pursuits). */
	public static long xpMined;

	/** Counter an entry's progress follows: pursuits' XP ignores AFK station XP, contracts' doesn't. */
	public static long counterFor(Entry e) {
		return e.pursuit && e.type == TaskType.XP ? xpMined : counter(e.type);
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

	/** Warps in the order they unlock. */
	private static final List<String> WARP_ORDER = List.of("overworld", "deepmines", "beach", "heaven", "volcano", "frozen");

	/** You can't unlock a warp without the ones before it: adds any missing before the furthest one in this list. */
	static void fillWarps(List<String[]> warps) {
		int furthest = -1;
		for (String[] w : warps) furthest = Math.max(furthest, WARP_ORDER.indexOf(w[1]));
		int at = 0;
		for (int i = 0; i <= furthest; i++) {
			String cmd = WARP_ORDER.get(i);
			int have = -1;
			for (int k = 0; k < warps.size(); k++) if (warps.get(k)[1].equals(cmd)) have = k;
			if (have >= 0) at = have + 1;
			else warps.add(at++, new String[] {Character.toUpperCase(cmd.charAt(0)) + cmd.substring(1), cmd});
		}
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
		if (saved.mutedBossAreas == null) saved.mutedBossAreas = new ArrayList<>();
		if (saved.autoWarpAreas == null) saved.autoWarpAreas = new ArrayList<>();
		if (saved.petName == null) saved.petName = "";
		if (saved.knownPets == null) saved.knownPets = new ArrayList<>();
		saved.knownPets.removeIf(p -> !PetSwap.isValidPetKey(p));
		if (saved.pinnedPets == null) saved.pinnedPets = new ArrayList<>();
		if (saved.chatTagsLearned == null) saved.chatTagsLearned = new ArrayList<>();
		if (saved.chatTagsBad == null) saved.chatTagsBad = new ArrayList<>();
		if (saved.bossRespawnSec == null) saved.bossRespawnSec = new java.util.HashMap<>();
		if (saved.extraBosses == null) saved.extraBosses = new java.util.LinkedHashMap<>();
		if (saved.timerSpots == null) saved.timerSpots = new java.util.HashMap<>();
		if (saved.cardPos == null) saved.cardPos = new java.util.HashMap<>();
		if (saved.vaults == null) saved.vaults = new java.util.TreeMap<>();
		if (saved.vaultsSeenAt == null) saved.vaultsSeenAt = new java.util.HashMap<>();
		if (saved.pvCount == null) saved.pvCount = new java.util.HashMap<>();
		if (saved.bossPet == null) saved.bossPet = "";
		if (saved.petBeforeBoss == null) saved.petBeforeBoss = "";
		if (saved.miningPet == null) saved.miningPet = "";
		if (saved.lastMiningPet == null) saved.lastMiningPet = "";
		if (saved.inClan == null) saved.inClan = new java.util.HashSet<>();
		if (saved.relicsFound == null) saved.relicsFound = new java.util.HashMap<>();
		if (saved.relicCounts == null) saved.relicCounts = new java.util.HashMap<>();
		if (saved.christmasFound == null) saved.christmasFound = new java.util.HashMap<>();
		if (saved.christmasActive == null) saved.christmasActive = new java.util.HashMap<>();
		if (saved.claimReadyAt == null) saved.claimReadyAt = new java.util.HashMap<>();
		if (saved.claimNoPerm == null) saved.claimNoPerm = new java.util.HashSet<>();
		if (saved.keyallReadyAt == null) saved.keyallReadyAt = new java.util.HashMap<>();
		if (saved.keyallNoPerm == null) saved.keyallNoPerm = new java.util.HashSet<>();
		if (saved.shopRecipes == null) saved.shopRecipes = new java.util.LinkedHashMap<>();
		if (saved.trackedShopItems == null) saved.trackedShopItems = new ArrayList<>();
		if (saved.miningBooster == null) saved.miningBooster = "";
		if (saved.mobBooster == null) saved.mobBooster = "";
		if (saved.miningBoosters == null) saved.miningBoosters = new ArrayList<>();
		if (saved.mobBoosters == null) saved.mobBoosters = new ArrayList<>();
		if (!saved.miningBooster.isEmpty() && saved.miningBoosters.isEmpty()) {
			saved.miningBoosters.add(saved.miningBooster);
			saved.miningBooster = "";
		}
		if (!saved.mobBooster.isEmpty() && saved.mobBoosters.isEmpty()) {
			saved.mobBoosters.add(saved.mobBooster);
			saved.mobBooster = "";
		}
		if (saved.boosterIdleSec < 2) saved.boosterIdleSec = 5;
		if (saved.boosterCommand == null || saved.boosterCommand.isBlank()) saved.boosterCommand = "booster";
		if (saved.knownBoosters == null) saved.knownBoosters = new java.util.LinkedHashMap<>();
		if (saved.autoPetBoss == null) saved.autoPetBoss = "";
		if (saved.autoPetNormal == null) saved.autoPetNormal = "";
		if (saved.autoPetAfk == null) saved.autoPetAfk = "";
		if (saved.autoPetAfkMinutes <= 0) saved.autoPetAfkMinutes = 2;
		if (saved.autoPetAfkOwed == null) saved.autoPetAfkOwed = "";
		if (saved.trashItems == null) saved.trashItems = new java.util.HashSet<>();
		if (saved.calloutMutedAreas == null) saved.calloutMutedAreas = new ArrayList<>();
		if (saved.warps == null) saved.warps = new ArrayList<>();
		fillWarps(saved.warps);
		if (saved.hiddenDrops == null) saved.hiddenDrops = new ArrayList<>();
		if (saved.relicHidden == null) saved.relicHidden = new ArrayList<>();
		if (saved.deaths == null) saved.deaths = new ArrayList<>();
		if (saved.afkLog == null) saved.afkLog = new ArrayList<>();
		if (saved.pvp == null) saved.pvp = "";
		if (saved.afkSessionMinutes <= 0) saved.afkSessionMinutes = 2;
		if (saved.clanChatCommand == null || saved.clanChatCommand.isBlank()) saved.clanChatCommand = "clan c";
		if (saved.clanChatSendCommand == null || saved.clanChatSendCommand.isBlank() || saved.clanChatSendCommand.equals("clan chat")) saved.clanChatSendCommand = "cc";
		for (Entry e : saved.pursuits) {
			e.pursuit = true;
			if (e.known()) e.type = TaskType.guess(Text.norm(e.task));
		}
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
		for (Entry e : list) e.baseline = counterFor(e);
	}
}
