package dev.lscontracts;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** On/off and thresholds for the on-screen flashes. */
public class AlertsScreen extends LsScreen {
	private final Screen parent;
	private int x1, x2, y, top;
	private static final int W = 150, H = 20, GAP = 4;

	private static final double[] DROP_PCTS = {0.001, 0.003, 0.005, 0.01, 0.05, 0.1};
	private static final double[] BOSS_PCTS = {1, 5, 10, 25};
	private static final int[] LEADS = {10, 15, 20, 30, 60};
	private static final double[] CREDIT_MINS = {500_000, 1_000_000, 2_000_000, 5_000_000, 10_000_000, 50_000_000};
	private static final double[] COIN_MINS = {50, 100, 250, 500, 1000};

	public AlertsScreen(Screen parent) {
		super(Component.literal("Alerts, chat filter & pets"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		State.Saved s = State.saved;
		x1 = this.width / 2 - W - 5;
		x2 = this.width / 2 + 5;
		y = top = Math.max(22, (this.height - 9 * (H + GAP) - 30) / 2);

		toggle(x1, "Mining drops", () -> s.alertDrops, v -> s.alertDrops = v);
		cycle(x2, () -> "Drops at or under " + Alerts.pctText(s.alertDropPct), () -> s.alertDropPct = next(DROP_PCTS, s.alertDropPct));
		y += H + GAP;
		toggle(x1, "Boss drops", () -> s.alertBossDrops, v -> s.alertBossDrops = v);
		cycle(x2, () -> "Boss drops under " + Alerts.pctText(s.alertBossDropPct), () -> s.alertBossDropPct = next(BOSS_PCTS, s.alertBossDropPct));
		y += H + GAP;
		toggle(x1, "Boss spawning soon", () -> s.alertBossSoon, v -> s.alertBossSoon = v);
		cycle(x2, () -> "Warn " + s.alertBossLeadSec + "s before", () -> s.alertBossLeadSec = (int) next(toD(LEADS), s.alertBossLeadSec));
		y += H + GAP;
		toggle(x1, "Deaths", () -> s.alertDeaths, v -> s.alertDeaths = v);
		toggle(x2, "Sound", () -> s.alertSound, v -> s.alertSound = v);
		y += H + GAP;
		toggle(x1, "Buried treasure", () -> s.alertTreasure, v -> s.alertTreasure = v);
		toggle(x2, "Hide small coinflips", () -> s.filterCoinflips, v -> s.filterCoinflips = v);
		y += H + GAP;
		toggle(x1, "Hide common runes", () -> s.filterDrops, v -> s.filterDrops = v);
		toggle(x2, "Hide pets", () -> s.hidePets, v -> s.hidePets = v);
		y += H + GAP;
		toggle(x1, "Pet icon (top right)", () -> s.petBadge, v -> s.petBadge = v);
		toggle(x2, "Hide common Relic finds", () -> s.filterPetProcs, v -> s.filterPetProcs = v);
		y += H + GAP;
		toggle(x1, "Auto GG (free LightCoin)", () -> s.autoGG, v -> s.autoGG = v);
		toggle(x2, "Suggest chat [tags]", () -> s.chatTagSuggest, v -> s.chatTagSuggest = v);
		y += H + GAP;
		cycle(x1, () -> "Coinflip ☀ under " + shortNum(s.coinflipMinCredits), () -> s.coinflipMinCredits = (long) next(CREDIT_MINS, s.coinflipMinCredits));
		cycle(x2, () -> "Coinflip ¢ under " + shortNum(s.coinflipMinCoins), () -> s.coinflipMinCoins = (long) next(COIN_MINS, s.coinflipMinCoins));
		y += H + GAP + 10;

		int w3 = (W * 2 + 10 - 8) / 3;
		addRenderableWidget(Button.builder(Component.literal("Test"), b -> Alerts.flash("RARE DROP!", "Test Key  (0.01%)", Alerts.GOLD))
				.bounds(x1, y, w3, H).build());
		addRenderableWidget(Button.builder(Component.literal("Per boss..."), b -> Ui.setScreen(this.minecraft, new BossesScreen(this)))
				.bounds(x1 + w3 + 4, y, w3, H).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(x1 + (w3 + 4) * 2, y, w3, H).build());
	}

	private void toggle(int x, String label, BooleanSupplier get, Consumer<Boolean> set) {
		addRenderableWidget(Button.builder(onOff(label, get), b -> {
			set.accept(!get.getAsBoolean());
			State.save();
			b.setMessage(onOff(label, get));
		}).bounds(x, y, W, H).build());
	}

	private void cycle(int x, Supplier<String> label, Runnable advance) {
		addRenderableWidget(Button.builder(Component.literal(label.get()), b -> {
			advance.run();
			State.save();
			b.setMessage(Component.literal(label.get()));
		}).bounds(x, y, W, H).build());
	}

	private static Component onOff(String label, BooleanSupplier get) {
		return Component.literal(label + ": " + (get.getAsBoolean() ? "ON" : "OFF"));
	}

	private static double next(double[] options, double current) {
		for (int i = 0; i < options.length; i++) if (Math.abs(options[i] - current) < 1e-9) return options[(i + 1) % options.length];
		return options[0];
	}

	private static String shortNum(long n) {
		if (n >= 1_000_000) return (n % 1_000_000 == 0 ? String.valueOf(n / 1_000_000) : String.valueOf(n / 1_000_000.0)) + "M";
		if (n >= 1_000) return (n % 1_000 == 0 ? String.valueOf(n / 1_000) : String.valueOf(n / 1_000.0)) + "k";
		return String.valueOf(n);
	}

	private static double[] toD(int[] a) {
		double[] d = new double[a.length];
		for (int i = 0; i < a.length; i++) d[i] = a[i];
		return d;
	}

	@Override
	public void onClose() {
		Ui.setScreen(this.minecraft, parent);
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		g.centeredText(this.font, this.title, this.width / 2, top - 13, 0xFFFFFFFF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
