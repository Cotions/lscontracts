package dev.lscontracts;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** On/off toggles for HUD sections and boss areas. */
public class SettingsScreen extends Screen {
	private record Toggle(String label, BooleanSupplier get, Consumer<Boolean> set) {}

	public SettingsScreen() {
		super(Component.literal("LS Contracts HUD"));
	}

	@Override
	protected void init() {
		State.Saved s = State.saved;
		List<Toggle> left = new ArrayList<>();
		left.add(new Toggle("Contracts", () -> s.showContracts, v -> s.showContracts = v));
		left.add(new Toggle("Pursuits", () -> s.showPursuits, v -> s.showPursuits = v));
		left.add(new Toggle("Bosses", () -> s.showBosses, v -> s.showBosses = v));
		left.add(new Toggle("Mined blocks", () -> s.showBlocks, v -> s.showBlocks = v));
		left.add(new Toggle("Tool progress", () -> s.showTool, v -> s.showTool = v));
		left.add(new Toggle("Boss health %", () -> s.showBossHp, v -> s.showBossHp = v));
		left.add(new Toggle("Daily reminder", () -> s.dailyAlert, v -> s.dailyAlert = v));
		left.add(new Toggle("Hidden contract refresh", () -> s.silentContracts, v -> s.silentContracts = v));
		left.add(new Toggle("Hidden pursuit refresh", () -> s.silentPursuits, v -> s.silentPursuits = v));

		List<Toggle> right = new ArrayList<>();
		Set<String> areas = new LinkedHashSet<>();
		for (Bosses.Boss b : Bosses.BOSSES.values()) areas.add(b.area);
		for (String a : areas) right.add(new Toggle("Bosses: " + a, () -> Bosses.areaShown(a), v -> Bosses.toggleArea(a)));

		int w = 170, h = 20, gap = 4;
		int x1 = this.width / 2 - w - 5, x2 = this.width / 2 + 5, top = 40;
		column(left, x1, top, w, h, gap);
		column(right, x2, top, w, h, gap);
		int bottom = top + Math.max(left.size(), right.size()) * (h + gap) + 10;
		addRenderableWidget(Button.builder(Component.literal("Move / resize cards"), b -> this.minecraft.gui.setScreen(new HudEditScreen(this)))
				.bounds(this.width / 2 - 155, bottom, 150, h).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(this.width / 2 + 5, bottom, 150, h).build());
	}

	private void column(List<Toggle> list, int x, int y, int w, int h, int gap) {
		for (Toggle t : list) {
			addRenderableWidget(Button.builder(label(t), b -> {
				t.set.accept(!t.get.getAsBoolean());
				State.save();
				b.setMessage(label(t));
			}).bounds(x, y, w, h).build());
			y += h + gap;
		}
	}

	private static Component label(Toggle t) {
		return Component.literal(t.label + ": " + (t.get.getAsBoolean() ? "ON" : "OFF"));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		super.extractRenderState(g, mouseX, mouseY, a);
		g.centeredText(this.font, this.title, this.width / 2, 20, 0xFFFFFFFF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
