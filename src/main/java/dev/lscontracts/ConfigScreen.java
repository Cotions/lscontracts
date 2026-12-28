package dev.lscontracts;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * All settings in one list: categories on the left, a search box on top, a short explanation under each setting.
 * Left click = next value, right click = previous value.
 */
public class ConfigScreen extends LsScreen {
	// ---- settings model ----

	private abstract static class Opt {
		final String cat, name, desc;

		Opt(String cat, String name, String desc) {
			this.cat = cat;
			this.name = name;
			this.desc = desc;
		}

		abstract String value();

		int valueColor() {
			return 0xFFFFFFFF;
		}

		/** dir = +1 (left click) or -1 (right click). */
		abstract void click(int dir);

		boolean matches(String q) {
			return (cat + " " + name + " " + desc).toLowerCase(Locale.ROOT).contains(q);
		}
	}

	private static final class Toggle extends Opt {
		final BooleanSupplier get;
		final Consumer<Boolean> set;

		Toggle(String cat, String name, String desc, BooleanSupplier get, Consumer<Boolean> set) {
			super(cat, name, desc);
			this.get = get;
			this.set = set;
		}

		@Override
		String value() {
			return get.getAsBoolean() ? "ON" : "OFF";
		}

		@Override
		int valueColor() {
			return get.getAsBoolean() ? 0xFF55FF55 : 0xFFFF5555;
		}

		@Override
		void click(int dir) {
			set.accept(!get.getAsBoolean());
		}
	}

	private static final class Choice extends Opt {
		final double[] values;
		final DoubleFunction<String> label;
		final DoubleSupplier get;
		final DoubleConsumer set;

		Choice(String cat, String name, String desc, double[] values, DoubleFunction<String> label, DoubleSupplier get, DoubleConsumer set) {
			super(cat, name, desc);
			this.values = values;
			this.label = label;
			this.get = get;
			this.set = set;
		}

		@Override
		String value() {
			return label.apply(get.getAsDouble());
		}

		@Override
		void click(int dir) {
			double cur = get.getAsDouble();
			int i = -1;
			for (int k = 0; k < values.length; k++) if (Math.abs(values[k] - cur) < 1e-9) i = k;
			// A saved value that isn't in the list: start from the closest end.
			if (i < 0) i = dir > 0 ? -1 : values.length;
			set.accept(values[Math.floorMod(i + dir, values.length)]);
		}
	}

	private static final class Action extends Opt {
		final String button;
		final Consumer<ConfigScreen> run;

		Action(String cat, String name, String desc, String button, Consumer<ConfigScreen> run) {
			super(cat, name, desc);
			this.button = button;
			this.run = run;
		}

		@Override
		String value() {
			return button;
		}

		@Override
		int valueColor() {
			return 0xFFFFD866;
		}

		/** Run by the screen (it needs the screen to open others). */
		@Override
		void click(int dir) {}
	}

	private static final String MENU = "Menu", HUD = "HUD", ALERTS = "Alerts", FILTER = "Chat filter", PETS = "Pets", BOOSTERS = "Boosters", BOSSES = "Bosses", CHAT = "Chat & commands", AFK = "AFK", RELICS = "Relics";

	private static List<Opt> options() {
		State.Saved s = State.saved;
		List<Opt> o = new ArrayList<>();

		o.add(new Action(MENU, "Contracts", "Open the server's contracts menu (/" + s.contractsCommand + ").", "Open", c -> c.runCommand(s.contractsCommand)));
		o.add(new Action(MENU, "Clan pursuits", "Open the server's clan pursuits menu (/" + s.pursuitsCommand + ").", "Open", c -> c.runCommand(s.pursuitsCommand)));
		o.add(new Action(MENU, "Warps", "Warp anywhere from a list.", "Open", c -> c.open(new WarpScreen())));
		o.add(new Action(MENU, "Pet swapper", "Fast pet picker (click or 1-9, even across pages).", "Open", c -> c.open(new PetSwapScreen())));
		o.add(new Action(MENU, "Auto Booster", "Pick mining / mob boosters and toggle automatic pause on idle.", "Open", c -> c.open(new BoosterScreen(c))));
		o.add(new Action(MENU, "PV switcher and search", "Open any of your PVs with one click, or find an item in them.", "Open", c -> c.open(new VaultScreen())));
		o.add(new Toggle(MENU, "Buttons on PVs", "On an open PV: a button for each of your PVs, and Deposit, which moves every stack you carry that this PV already has some of (not tools or armor).",
				() -> s.pvButtons, v -> s.pvButtons = v));
		o.add(new Toggle(MENU, "Deposit from hotbar", "Deposit also takes stacks from your hotbar.", () -> s.pvDepositHotbar, v -> s.pvDepositHotbar = v));
		o.add(new Toggle(MENU, "Trash button", "On an open /trash menu: middle-click items to mark them as junk, then click Trash to move them all in.",
				() -> s.trashButton, v -> s.trashButton = v));
		o.add(new Toggle(MENU, "Trash from hotbar", "Trash also takes marked items from your hotbar (off by default for safety).",
				() -> s.trashHotbar, v -> s.trashHotbar = v));
		o.add(new Action(MENU, "Clear trash list", "Remove all " + s.trashItems.size() + " items marked as trash.", "Clear", c -> {
			State.saved.trashItems.clear();
			State.save();
		}));
		o.add(new Action(MENU, "Clan chat", "Open chat in clan chat mode.", "Open", c -> ClanChat.openClanChat(c.minecraft)));
		o.add(new Action(MENU, "Money tracker", "Credits, XP and blocks per hour, where the money came from, and everything that went off (Forge, Serendipity, pets...).", "Open", c -> c.open(new MoneyScreen(c))));
		o.add(new Action(MENU, "Deaths", "Your last deaths: when, where and what killed you (" + s.deaths.size() + " saved).", "Open",
				c -> c.open(new DeathsScreen(c))));
		o.add(new Action(MENU, "AFK log", "Hits while AFK (screenshots + who was near) and what you got while AFK (" + s.afkLog.size() + " saved).", "Open",
				c -> c.open(new AfkScreen(c))));
		o.add(new Toggle(MENU, "Show HUD", "All the cards on screen.", () -> s.hudVisible, v -> s.hudVisible = v));
		o.add(new Action(MENU, "Move / resize cards", "Drag the cards where you want them.", "Open", c -> c.open(new HudEditScreen(c))));

		o.add(new Toggle(HUD, "Show HUD", "All the cards on screen. Also on the Esc menu.", () -> s.hudVisible, v -> s.hudVisible = v));
		o.add(new Action(HUD, "Move / resize cards", "Drag the cards where you want them.", "Open", c -> c.open(new HudEditScreen(c))));
		o.add(new Toggle(HUD, "Contracts", "Your contracts and how far along they are.", () -> s.showContracts, v -> s.showContracts = v));
		o.add(new Toggle(HUD, "Pursuits", "Your clan pursuits.", () -> s.showPursuits, v -> s.showPursuits = v));
		o.add(new Toggle(HUD, "Bosses", "Boss timers: alive, or how long until the next spawn.", () -> s.showBosses, v -> s.showBosses = v));
		o.add(new Toggle(HUD, "Boss health %", "Health of the boss you're fighting, from its boss bar.", () -> s.showBossHp, v -> s.showBossHp = v));
		o.add(new Toggle(HUD, "Money", "Credits you make. Pick the period and the lines below; everything is on the Money tracker screen.", () -> s.showMoney, v -> s.showMoney = v));
		o.add(new Choice(HUD, "Money: period", "The one period the money card shows. Per hour, blocks and XP are worked out over it too.",
				new double[] {60, 600, 3600, 0}, Hud::moneyPeriod, () -> s.moneyPeriodSec, v -> s.moneyPeriodSec = (int) v));
		o.add(new Toggle(HUD, "Money: blocks per minute", "Line on the money card.", () -> s.moneyBlocks, v -> s.moneyBlocks = v));
		o.add(new Toggle(HUD, "Money: Forge Pet", "Line on the money card, once it hits: how often and how much.", () -> s.moneyForge, v -> s.moneyForge = v));
		o.add(new Toggle(HUD, "Money: XP per hour", "Line on the money card.", () -> s.moneyXp, v -> s.moneyXp = v));
		o.add(new Toggle(HUD, "Money: last block", "Line on the money card: credits and XP from the last block.", () -> s.moneyLastBlock, v -> s.moneyLastBlock = v));
		o.add(new Toggle(HUD, "Mined blocks", "Blocks mined and blocks per minute.", () -> s.showBlocks, v -> s.showBlocks = v));
		o.add(new Choice(HUD, "Block types shown", "How many kinds of block the mined blocks card lists.",
				new double[] {0, 3, 5, 8, 10}, v -> v == 0 ? "None" : String.valueOf((int) v), () -> s.blockTypesShown, v -> s.blockTypesShown = (int) v));
		o.add(new Toggle(HUD, "Tool progress", "Your tool's passive counter (Heavenly offering...).", () -> s.showTool, v -> s.showTool = v));
		o.add(new Toggle(HUD, "Mined materials", "Tracks compressed materials (Comp -> Omega) gained while mining this session + rate/h.", () -> s.showMaterials, v -> s.showMaterials = v));
		o.add(new Action(HUD, "Reset materials", "Clear this session's mined materials totals.", "Reset", c -> Materials.reset()));
		o.add(new Toggle(HUD, "Shop tracker", "Card showing tracked NPC shop goals, sub-item chains, and live progress from your inventory + PVs.", () -> s.showShopTracker, v -> s.showShopTracker = v));
		o.add(new Action(HUD, "Shop tracker list", "Pick which learned shop items to track (you can also middle-click items inside any NPC shop).", "Open", c -> c.open(new ShopTrackerScreen(c))));

		o.add(new Action(AFK, "AFK log", "Hits while AFK and AFK session summaries (" + s.afkLog.size() + " saved).", "Open",
				c -> c.open(new AfkScreen(c))));
		o.add(new Toggle(AFK, "Hit screenshots", "Something hurts you while you stand still: take screenshots (about 5 s) and write down every player in view, what they hold, who is drawing a bow or facing you.",
				() -> s.afkShots, v -> s.afkShots = v));
		o.add(new Toggle(AFK, "Hit video", "While you stand still, keep recording your game (rolling, about the last minute). A hit saves a video: ~30 s before + 15 s after, with the time and the players near you (who faces you, who uses a crossbow) shown in the corner. Needs ffmpeg.",
				() -> s.afkRecording, v -> s.afkRecording = v));
		o.add(new Action(AFK, "Test hit", "Acts like you just got hit: screenshots, AFK log entry, and a video if the REC box is showing (stand still 20 s first). Close this menu right after so the screenshots show the game.",
				"Test", c -> {
					c.onClose();
					AfkWatch.testHit(c.minecraft);
				}));
		o.add(new Toggle(AFK, "Look at suspect", "After a hit, turn your camera to the top suspect (aiming at you, facing you, crossbow/bow...) for about 3 s so the video shows them, then turn back. Moving your mouse stops it. The server sees your head turn.",
				() -> s.afkTurnToSuspect, v -> s.afkTurnToSuspect = v));
		o.add(new Toggle(AFK, "Only with PvP off", "Only watch for hits while your PvP is off (read from the server's \"You have disabled your pvp\" message). Now: "
				+ (s.pvp.isEmpty() ? "unknown" : s.pvp) + ".", () -> s.afkShotsPvpOffOnly, v -> s.afkShotsPvpOffOnly = v));
		o.add(new Toggle(AFK, "Session summary", "When you come back from AFK: XP, credits and items you got, PvP state, hits, deaths, sidebar changes.",
				() -> s.afkSummary, v -> s.afkSummary = v));
		o.add(new Choice(AFK, "AFK after", "Standing still (no movement keys, no mouse look) this long starts an AFK session.",
				new double[] {1, 2, 5, 10, 15}, v -> (int) v + " min", () -> s.afkSessionMinutes, v -> s.afkSessionMinutes = (int) v));

		o.add(new Toggle(ALERTS, "Mining drops", "Flash on screen when you find something rare while mining.", () -> s.alertDrops, v -> s.alertDrops = v));
		o.add(new Choice(ALERTS, "Mining drop chance", "Only flash drops this rare or rarer.",
				new double[] {0.001, 0.003, 0.005, 0.01, 0.05, 0.1, 100}, v -> v >= 100 ? "Everything" : "≤ " + Alerts.pctText(v),
				() -> s.alertDropPct, v -> s.alertDropPct = v));
		o.add(new Toggle(ALERTS, "Boss drops", "Flash your rare loot after a boss kill.", () -> s.alertBossDrops, v -> s.alertBossDrops = v));
		o.add(new Choice(ALERTS, "Boss drop chance", "Only flash boss loot this rare or rarer.",
				new double[] {1, 5, 10, 25, 100}, v -> v >= 100 ? "Everything" : "≤ " + Alerts.pctText(v),
				() -> s.alertBossDropPct, v -> s.alertBossDropPct = v));
		o.add(new Toggle(ALERTS, "Boss spawning soon", "Warn before a boss spawns.", () -> s.alertBossSoon, v -> s.alertBossSoon = v));
		o.add(new Choice(ALERTS, "Warn before spawn", "How early the boss warning comes.",
				new double[] {10, 15, 20, 30, 60}, v -> (int) v + "s", () -> s.alertBossLeadSec, v -> s.alertBossLeadSec = (int) v));
		o.add(new Toggle(ALERTS, "Tool passive", "Flash when your tool's passive goes off (Heavenly offering, Buried treasure...).",
				() -> s.alertTreasure, v -> s.alertTreasure = v));
		o.add(new Toggle(ALERTS, "Deaths", "Flash when you die, with what killed you.", () -> s.alertDeaths, v -> s.alertDeaths = v));
		o.add(new Toggle(ALERTS, "Daily reminder", "Tell you when your daily reward is ready.", () -> s.dailyAlert, v -> s.dailyAlert = v));
		o.add(new Toggle(ALERTS, "Auto /daily", "Automatically runs /daily when your daily reward is ready (skipped while in combat).", () -> s.autoDaily, v -> s.autoDaily = v));
		o.add(new Toggle(ALERTS, "Auto /claim", "Automatically runs /claim when your rank reward is ready (GALAXY+ rank). Learns your cooldown from the server and stops automatically on accounts without permission.",
				() -> s.autoClaim, v -> {
					s.autoClaim = v;
					if (v) Daily.resetClaimForMe();
				}));
		o.add(new Toggle(ALERTS, "Auto /keyall", "Automatically runs /keyall when ready. Learns your cooldown from the server and stops automatically on accounts without permission.",
				() -> s.autoKeyall, v -> {
					s.autoKeyall = v;
					if (v) Daily.resetKeyallForMe();
				}));
		o.add(new Toggle(ALERTS, "Sound", "Play a sound with the flashes.", () -> s.alertSound, v -> s.alertSound = v));
		o.add(new Action(ALERTS, "Test flash", "Shows what a flash looks like.", "Test",
				c -> Alerts.flash("RARE DROP!", "Test Key  (0.01%)", Alerts.GOLD)));

		o.add(new Toggle(FILTER, "Hide small coinflips", "Hide other people's coinflips under the amounts below. Yours always show.",
				() -> s.filterCoinflips, v -> s.filterCoinflips = v));
		o.add(new Choice(FILTER, "Coinflips ☀ under", "Credits coinflips smaller than this are hidden. 0 shows them all.",
				new double[] {0, 500_000, 1_000_000, 2_000_000, 5_000_000, 10_000_000, 50_000_000}, ConfigScreen::amount,
				() -> s.coinflipMinCredits, v -> s.coinflipMinCredits = (long) v));
		o.add(new Choice(FILTER, "Coinflips ¢ under", "LightCoin coinflips smaller than this are hidden. 0 shows them all.",
				new double[] {0, 50, 100, 250, 500, 1000}, ConfigScreen::amount,
				() -> s.coinflipMinCoins, v -> s.coinflipMinCoins = (long) v));
		o.add(new Toggle(FILTER, "Hide common runes", "Hide rare find and crate lines that are only: " + String.join(", ", s.hiddenDrops) + ".",
				() -> s.filterDrops, v -> s.filterDrops = v));
		o.add(new Toggle(FILTER, "Hide common Relic finds", "Hide \"Relic Pet dug up X!\" for: " + String.join(", ", s.relicHidden) + ".",
				() -> s.filterPetProcs, v -> s.filterPetProcs = v));
		o.add(new Toggle(FILTER, "Hide server promos", "Hide recurring server announcements (Report a Bug, Looking for Staff, Join Discord, Simple Voice Chat). Keeps chat minigames, bosses, and GG broadcasts.",
				() -> s.filterAnnouncements, v -> s.filterAnnouncements = v));

		o.add(new Toggle(PETS, "Hide pets", "Don't draw floating pets (yours and everyone else's).", () -> s.hidePets, v -> s.hidePets = v));
		o.add(new Toggle(PETS, "Pet icon", "Your pet as an icon in the top right, next to your effects.", () -> s.petBadge, v -> s.petBadge = v));

		List<String> bossPets = new ArrayList<>(PetSwap.orderedPets());
		if (!s.bossPet.isEmpty() && !bossPets.contains(s.bossPet)) bossPets.add(0, s.bossPet);
		bossPets.add(0, "");
		double[] petIndex = new double[bossPets.size()];
		for (int i = 0; i < petIndex.length; i++) petIndex[i] = i;
		o.add(new Choice(PETS, "Boss pet reminder", "Flash and chat line telling you to put this pet on, 30 s before a boss spawns where you are. You swap it yourself. Pinned pets come first; a pet you don't own never reminds.",
				petIndex, v -> v == 0 ? "OFF" : PetSwap.nice(bossPets.get((int) v)), () -> bossPets.indexOf(s.bossPet), v -> s.bossPet = bossPets.get((int) v)));
		o.add(new Toggle(PETS, "Swap back reminder", "After the boss, tells you to put the pet you had before back on.", () -> s.petBackReminder, v -> s.petBackReminder = v));
		List<String> minePets = new ArrayList<>(PetSwap.orderedPets());
		if (!s.miningPet.isEmpty() && !s.miningPet.equals(PetReminder.ANY) && !minePets.contains(s.miningPet)) minePets.add(0, s.miningPet);
		minePets.add(0, PetReminder.ANY);
		minePets.add(0, "");
		double[] mineIndex = new double[minePets.size()];
		for (int i = 0; i < mineIndex.length; i++) mineIndex[i] = i;
		o.add(new Choice(PETS, "Mining pet reminder", "Flash and chat line when you start mining with the wrong pet. \"Any\": only if your pet does nothing for mining. Or pick the one pet you want on. You swap it yourself.",
				mineIndex, v -> v == 0 ? "OFF" : v == 1 ? "Any" : PetSwap.nice(minePets.get((int) v)), () -> minePets.indexOf(s.miningPet), v -> s.miningPet = minePets.get((int) v)));
		o.add(new Action(PETS, "Test reminder", "Shows what the boss pet reminder looks like.", "Test", c -> PetReminder.test()));

		if (AutoPet.standaloneLoaded()) {
			o.add(new Action(PETS, "Auto Pet (standalone active)", "Disabled automatically because the old standalone lsautopet mod is installed. Remove lsautopet to use the built-in Auto Pet.",
					"External", c -> {}));
		} else {
			o.add(new Toggle(PETS, "Auto Pet", "Automatically swaps to your boss pet 30s before a boss spawns (or when a boss bar appears), back to your normal pet after the kill, and optionally to an AFK pet when idle. Also opens with /autopet.",
					() -> s.autoPet, v -> s.autoPet = v));
			List<String> apBoss = new ArrayList<>(PetSwap.orderedPets());
			if (!s.autoPetBoss.isEmpty() && !apBoss.contains(s.autoPetBoss)) apBoss.add(0, s.autoPetBoss);
			apBoss.add(0, "");
			double[] apBossIdx = new double[apBoss.size()];
			for (int i = 0; i < apBossIdx.length; i++) apBossIdx[i] = i;
			o.add(new Choice(PETS, "Auto Pet: Boss pet", "Pet to wear during boss fights (e.g. Halo Pet).",
					apBossIdx, v -> v == 0 ? "OFF" : PetSwap.nice(apBoss.get((int) v)),
					() -> Math.max(0, apBoss.indexOf(s.autoPetBoss)), v -> s.autoPetBoss = apBoss.get((int) v)));

			List<String> apNorm = new ArrayList<>(PetSwap.orderedPets());
			if (!s.autoPetNormal.isEmpty() && !apNorm.contains(s.autoPetNormal)) apNorm.add(0, s.autoPetNormal);
			apNorm.add(0, "");
			double[] apNormIdx = new double[apNorm.size()];
			for (int i = 0; i < apNormIdx.length; i++) apNormIdx[i] = i;
			o.add(new Choice(PETS, "Auto Pet: Normal pet", "Pet to put back after the boss (or whichever pet you had on before).",
					apNormIdx, v -> v == 0 ? "Whichever you wore" : PetSwap.nice(apNorm.get((int) v)),
					() -> Math.max(0, apNorm.indexOf(s.autoPetNormal)), v -> s.autoPetNormal = apNorm.get((int) v)));

			List<String> apAfk = new ArrayList<>(PetSwap.orderedPets());
			if (!s.autoPetAfk.isEmpty() && !apAfk.contains(s.autoPetAfk)) apAfk.add(0, s.autoPetAfk);
			apAfk.add(0, "");
			double[] apAfkIdx = new double[apAfk.size()];
			for (int i = 0; i < apAfkIdx.length; i++) apAfkIdx[i] = i;
			o.add(new Choice(PETS, "Auto Pet: AFK pet", "Pet to swap to when you stop moving/clicking; puts your pet back when you return.",
					apAfkIdx, v -> v == 0 ? "OFF" : PetSwap.nice(apAfk.get((int) v)),
					() -> Math.max(0, apAfk.indexOf(s.autoPetAfk)), v -> s.autoPetAfk = apAfk.get((int) v)));

			o.add(new Choice(PETS, "Auto Pet: AFK after", "Minutes with no mouse or key input before swapping to your AFK pet.",
					new double[] {1, 2, 5, 10, 15}, v -> (int) v + " min",
					() -> s.autoPetAfkMinutes, v -> s.autoPetAfkMinutes = (int) v));
		}

		o.add(new Toggle(BOOSTERS, "Auto Booster", "Automatically activates your mining or mob booster when you mine / fight mobs, and runs /booster cancel after you stop. Off by default.",
				() -> s.autoBooster, v -> {
					s.autoBooster = v;
					AutoBooster.clearMissing();
				}));
		o.add(new Action(BOOSTERS, "Booster picker",
				"Pick one or more boosters (max 1 per type) for Mining (left-click) and Mobs (right-click). Mining: "
						+ AutoBooster.listSummary(s.miningBoosters) + "  |  Mobs: " + AutoBooster.listSummary(s.mobBoosters),
				"Open", c -> c.open(new BoosterScreen(c))));
		o.add(new Choice(BOOSTERS, "Idle cancel delay", "Runs /booster cancel after this many seconds with no mining or mob activity.",
				new double[] {3, 5, 8, 10, 15, 30}, v -> (int) v + "s",
				() -> s.boosterIdleSec, v -> s.boosterIdleSec = (int) v));
		o.add(new Action(BOOSTERS, "Refresh boosters", "Silently opens /booster to learn your available boosters.", "Scan", c -> AutoBooster.scanAll()));
		o.add(new Action(BOOSTERS, "Cancel active booster", "Immediately runs /" + s.boosterCommand + " cancel.", "Cancel", c -> AutoBooster.cancelNow()));

		o.add(new Action(BOSSES, "Per boss settings", "Alerts, timers and auto warp for each boss.", "Open", c -> c.open(new BossesScreen(c))));
		Set<String> areas = new LinkedHashSet<>();
		for (Bosses.Boss b : Bosses.BOSSES.values()) areas.add(b.area);
		for (String a : areas) {
			o.add(new Toggle(BOSSES, "Timer card: " + a, "Show " + a + " bosses on the bosses card.", () -> Bosses.areaShown(a), v -> Bosses.toggleArea(a)));
		}
		o.add(new Toggle(BOSSES, "Tell clan 60s before", "Sends \"Boss alert: Witch Queen in 60s (Overworld)\" in clan chat before a boss spawns, when you know its timer. If several clan members use this, only one sends it. In combat it only works if you typed /cc first (clan chat on). Accounts without a clan never send.",
				() -> s.bossCallouts, v -> s.bossCallouts = v));
		for (String a : areas) {
			o.add(new Toggle(BOSSES, "Tell clan: " + a, "Include " + a + " bosses in those clan messages.", () -> Callouts.on(a), v -> Callouts.toggle(a)));
		}
		o.add(new Choice(BOSSES, "Auto warp", "When auto warp sends you to a boss (turn it on per boss).",
				new double[] {0, 5, 10, 15, 30}, v -> v == 0 ? "When it spawns" : (int) v + "s before",
				() -> s.autoWarpLeadSec, v -> s.autoWarpLeadSec = (int) v));

		o.add(new Toggle(RELICS, "Relic finder", "Point to the relics you still need in the area you're in (or Christmas quest spots in Christmas). Also on a key (N unless you changed it).",
				() -> s.relicFinder, v -> s.relicFinder = v));
		o.add(new Action(RELICS, "Relic list", "Every relic with its coordinates. Relics you click in the world are ticked off by themselves, ones you already had too. Tick others by hand here.",
				"Open", c -> c.open(new RelicsScreen(c))));
		o.add(new Action(RELICS, "Christmas quests", "Reindeer, Rudolph, Gifts (Special Delivery), and Naughty List Pages. Toggle categories, reset a tab, or tick spots by hand.",
				"Open", c -> c.open(new ChristmasScreen(c))));
		o.add(new Toggle(RELICS, "Santa present beams", "Show a vertical beam through walls where Santa drops a present in Christmas.",
				() -> s.santaBeams, v -> s.santaBeams = v));
		o.add(new Choice(RELICS, "Markers on screen", "How many of the nearest relics get a marker you can see through walls.",
				new double[] {0, 1, 3, 5, 10, 1000}, v -> v == 0 ? "None" : v >= 1000 ? "All" : String.valueOf((int) v),
				() -> s.relicMarkers, v -> s.relicMarkers = (int) v));
		o.add(new Toggle(RELICS, "Relics card", "Card with how many you found and the way to the nearest three.", () -> s.showRelics, v -> s.showRelics = v));

		o.add(new Toggle(CHAT, "Suggest chat [tags]", "Tab-complete [bal], [item], [pt]... while typing in chat.", () -> s.chatTagSuggest, v -> s.chatTagSuggest = v));
		o.add(new Action(CHAT, "Chat [tags] list", "See every [tag] the mod suggests (built in, learned from your messages, hidden because they didn't work). Add your own or hide one.",
				"Open", c -> c.open(new ChatTagsScreen(c))));
		o.add(new Toggle(CHAT, "Clan chat button", "Button next to the chat box to switch to clan chat.", () -> s.clanChatButton, v -> s.clanChatButton = v));
		o.add(new Choice(CHAT, "Command spacing", "Smallest gap between two commands, so the server doesn't kick you for sending them too fast.",
				new double[] {0, 500, 750, 1000, 1500, 2000}, v -> v <= 0 ? "OFF" : String.format(Locale.ROOT, "%.2gs", v / 1000),
				() -> s.commandGapMs, v -> s.commandGapMs = (int) v));
		o.add(new Toggle(CHAT, "Hidden contract refresh", "Read /contracts in the background to keep the card up to date.",
				() -> s.silentContracts, v -> s.silentContracts = v));
		o.add(new Toggle(CHAT, "Hidden pursuit refresh", "Read clan pursuits in the background to keep the card up to date.",
				() -> s.silentPursuits, v -> s.silentPursuits = v));
		return o;
	}

	private static final String[] CATS = {MENU, HUD, ALERTS, AFK, FILTER, PETS, BOOSTERS, BOSSES, RELICS, CHAT};

	private static String amount(double v) {
		if (v <= 0) return "0 (show all)";
		long n = (long) v;
		if (n >= 1_000_000) return (n % 1_000_000 == 0 ? String.valueOf(n / 1_000_000) : String.valueOf(n / 1_000_000.0)) + "M";
		if (n >= 1_000) return (n % 1_000 == 0 ? String.valueOf(n / 1_000) : String.valueOf(n / 1_000.0)) + "k";
		return String.valueOf(n);
	}

	// ---- screen ----

	private static String lastCat = MENU;

	private final Screen parent;
	private final List<Opt> all = options();
	private EditBox search;
	private String cat = lastCat;
	private double scroll;

	/** One drawn line of the list: a category header (opt == null) or a setting. */
	private record Row(Opt opt, String header, List<FormattedCharSequence> desc, int y, int h) {}

	private final List<Row> rows = new ArrayList<>();
	private int contentH;

	// Layout (set in init).
	private int px, pw, top, bottom, listX, catW;
	private static final int CAT_ROW = 22, BTN_W = 96, BTN_H = 16;
	private int catRow = CAT_ROW;

	public ConfigScreen(Screen parent) {
		this(parent, lastCat);
	}

	public ConfigScreen(Screen parent, String initialCat) {
		super(Component.literal("LS Contracts HUD settings"));
		this.parent = parent;
		this.cat = initialCat == null ? lastCat : initialCat;
		lastCat = this.cat;
	}

	@Override
	protected void init() {
		pw = Math.min(this.width - 20, 460);
		px = (this.width - pw) / 2;
		catW = 96;
		listX = px + catW + 6;
		top = 42;
		bottom = this.height - 30;
		// Small windows: squeeze the category buttons so all of them fit.
		catRow = Math.max(14, Math.min(CAT_ROW, (bottom - top) / CATS.length));

		String q = search == null ? "" : search.getValue();
		search = new EditBox(this.font, listX, 20, px + pw - listX, 16, Component.literal("Search"));
		search.setHint(Component.literal("Search settings..."));
		search.setValue(q);
		search.setResponder(v -> {
			scroll = 0;
			layout();
		});
		addRenderableWidget(search);
		setInitialFocus(search);

		catButtons.clear();
		for (int i = 0; i < CATS.length; i++) {
			String c = CATS[i];
			catButtons.add(addRenderableWidget(Button.builder(catLabel(c), b -> pickCat(c)).bounds(px, top + i * catRow, catW, catRow - 2).build()));
		}

		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(this.width / 2 - 75, this.height - 24, 150, 20).build());
		layout();
	}

	private void open(Screen s) {
		Ui.setScreen(this.minecraft, s);
	}

	/** Closes the menu, then sends the command (the server opens its own menu). */
	private void runCommand(String command) {
		Ui.setScreen(this.minecraft, null);
		this.minecraft.mouseHandler.grabMouse();
		CommandGate.send(command);
	}

	/** Adds the "LS Contracts HUD" button to the top-left of the Esc menu. */
	public static void afterInit(net.minecraft.client.Minecraft mc, Screen screen, int width, int height) {
		if (!(screen instanceof net.minecraft.client.gui.screens.PauseScreen ps) || !ps.showsPauseMenu() || !LsContracts.onLightSkies()) return;
		net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen).add(
				Button.builder(Component.literal("LS Contracts HUD"), b -> Ui.setScreen(mc, new ConfigScreen(screen))).bounds(4, 4, 110, 20).build());
	}

	private final List<Button> catButtons = new ArrayList<>();

	private Component catLabel(String c) {
		boolean sel = query().isEmpty() && c.equals(cat);
		return sel ? Component.literal("› " + c + " ‹").withStyle(net.minecraft.ChatFormatting.YELLOW) : Component.literal(c);
	}

	private void pickCat(String c) {
		cat = lastCat = c;
		scroll = 0;
		search.setValue(""); // re-lays out via the responder
		layout();
	}

	private String query() {
		return search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
	}

	private void layout() {
		rows.clear();
		String q = query();
		int textW = px + pw - listX - BTN_W - 14;
		int y = 0;
		for (String c : CATS) {
			if (q.isEmpty() && !c.equals(cat)) continue;
			boolean header = false;
			for (Opt o : all) {
				if (!o.cat.equals(c) || (!q.isEmpty() && !o.matches(q))) continue;
				if (!q.isEmpty() && !header) {
					rows.add(new Row(null, c, List.of(), y, 14));
					y += 14;
					header = true;
				}
				List<FormattedCharSequence> d = this.font.split(Component.literal(o.desc), textW);
				int h = 16 + d.size() * 10;
				rows.add(new Row(o, null, d, y, h));
				y += h + 2;
			}
		}
		contentH = y;
		clampScroll();
		for (int i = 0; i < catButtons.size(); i++) catButtons.get(i).setMessage(catLabel(CATS[i]));
	}

	private void clampScroll() {
		scroll = Math.max(0, Math.min(scroll, Math.max(0, contentH - (bottom - top))));
	}

	private int[] buttonRect(Row r) {
		int ry = top + r.y - (int) scroll;
		int bx = px + pw - BTN_W - 4;
		int by = ry + (r.h - BTN_H) / 2;
		return new int[] {bx, by, BTN_W, BTN_H};
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		g.centeredText(this.font, this.title, this.width / 2, 6, 0xFFFFFFFF);

		if (top + CATS.length * catRow + 4 <= bottom - 20) {
			g.text(this.font, "Right click:", px + 2, bottom - 20, 0xFF808080, false);
			g.text(this.font, "previous value", px + 2, bottom - 10, 0xFF808080, false);
		}

		// Settings list.
		g.fill(listX, top, px + pw, bottom, 0x80101010);
		g.enableScissor(listX, top, px + pw, bottom);
		for (Row r : rows) {
			int ry = top + r.y - (int) scroll;
			if (ry + r.h < top || ry > bottom) continue;
			if (r.opt == null) {
				g.text(this.font, r.header, listX + 4, ry + 4, 0xFFFFD866, false);
				continue;
			}
			boolean rowHover = mouseY >= top && mouseY < bottom && in(mouseX, mouseY, listX, ry, px + pw - listX, r.h);
			if (rowHover) g.fill(listX, ry, px + pw, ry + r.h, 0x40FFFFFF);
			g.text(this.font, r.opt.name, listX + 6, ry + 4, 0xFFFFFFFF, false);
			int dy = ry + 15;
			for (FormattedCharSequence line : r.desc) {
				g.text(this.font, line, listX + 6, dy, 0xFF9A9A9A, false);
				dy += 10;
			}
			int[] b = buttonRect(r);
			g.fill(b[0], b[1], b[0] + b[2], b[1] + b[3], rowHover ? 0xFF3A3A3A : 0xFF2A2A2A);
			g.outline(b[0], b[1], b[2], b[3], rowHover ? 0xFFFFFFFF : 0xFF606060);
			String v = this.font.plainSubstrByWidth(r.opt.value(), b[2] - 6);
			g.centeredText(this.font, v, b[0] + b[2] / 2, b[1] + 4, r.opt.valueColor());
		}
		if (rows.isEmpty()) g.text(this.font, "Nothing matches \"" + search.getValue() + "\"", listX + 6, top + 6, 0xFF9A9A9A, false);
		g.disableScissor();

		// Scrollbar.
		int viewH = bottom - top;
		if (contentH > viewH) {
			int barH = Math.max(16, viewH * viewH / contentH);
			int barY = top + (int) ((viewH - barH) * scroll / (contentH - viewH));
			g.fill(px + pw + 2, barY, px + pw + 5, barY + barH, 0xFFA0A0A0);
		}
	}

	private static boolean in(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
		if (super.mouseClicked(e, doubleClick)) return true;
		// Button numbers differ between Minecraft versions (26.3 moved them), so use its own constants.
		int button = e.button();
		boolean left = button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
		boolean right = button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;
		if (!left && !right) return false;
		double mx = e.x(), my = e.y();
		if (my < top || my >= bottom) return false;
		for (Row r : rows) {
			if (r.opt == null) continue;
			int ry = top + r.y - (int) scroll;
			if (in(mx, my, listX, ry, px + pw - listX, r.h)) {
				if (r.opt instanceof Action a) {
					if (left) a.run.accept(this);
				} else {
					r.opt.click(right ? -1 : 1);
					State.save();
				}
				this.minecraft.getSoundManager().play(Gfx.uiSound(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f));
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double dx, double dy) {
		scroll -= dy * 20;
		clampScroll();
		return true;
	}

	@Override
	public void onClose() {
		Ui.setScreen(this.minecraft, parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
