package dev.lscontracts;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Per boss: the "spawning soon" flash, the HUD timer and auto warp, each on or off. */
public class BossesScreen extends LsScreen {
	private final Screen parent;
	private static final int NAME_W = 140, W = 74, RW = 44, H = 20, GAP = 4;
	private static final int[] RESPAWN_CHOICES = {120, 180, 300, 600, 900, 1200, 1800};
	private int top;
	private final List<String> names = new ArrayList<>();

	public BossesScreen(Screen parent) {
		super(Component.literal("Boss alerts, timers & auto warp"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		names.clear();
		// One line per area (the two Heaven archangels share one).
		Map<String, List<String>> byArea = new LinkedHashMap<>();
		for (Bosses.Boss b : Bosses.BOSSES.values()) byArea.computeIfAbsent(b.area, a -> new ArrayList<>()).add(b.name);
		int rowW = NAME_W + W * 3 + RW + GAP * 4;
		int x = this.width / 2 - rowW / 2;
		top = Math.max(40, this.height / 2 - (byArea.size() * (H + GAP)) / 2 - 10);
		int y = top;
		for (Map.Entry<String, List<String>> e : byArea.entrySet()) {
			String area = e.getKey();
			names.add(e.getValue().size() > 1 ? "Archangels (" + area + ")" : e.getValue().get(0) + " (" + area + ")");
			addRenderableWidget(Button.builder(alertLabel(area), b -> {
				Bosses.toggleAlert(area);
				b.setMessage(alertLabel(area));
			}).bounds(x + NAME_W + GAP, y, W, H).build());
			addRenderableWidget(Button.builder(timerLabel(area), b -> {
				Bosses.toggleArea(area);
				b.setMessage(timerLabel(area));
			}).bounds(x + NAME_W + GAP + W + GAP, y, W, H).build());
			addRenderableWidget(Button.builder(warpLabel(area), b -> {
				AutoWarp.toggle(area);
				b.setMessage(warpLabel(area));
			}).bounds(x + NAME_W + (W + GAP) * 2 + GAP, y, W, H).build());
			addRenderableWidget(Button.builder(respawnLabel(area), b -> {
				int cur = Bosses.areaRespawnSec(area);
				int next = RESPAWN_CHOICES[0];
				for (int c : RESPAWN_CHOICES) {
					if (c > cur) {
						next = c;
						break;
					}
				}
				Bosses.setAreaRespawnSec(area, next);
				b.setMessage(respawnLabel(area));
			}).bounds(x + NAME_W + (W + GAP) * 3 + GAP, y, RW, H).build());
			y += H + GAP;
		}
		addRenderableWidget(Button.builder(leadLabel(), b -> {
			int[] leads = {0, 5, 10, 15, 30};
			int i = 0;
			while (i < leads.length && leads[i] != State.saved.autoWarpLeadSec) i++;
			State.saved.autoWarpLeadSec = leads[(i + 1) % leads.length];
			State.save();
			b.setMessage(leadLabel());
		}).bounds(this.width / 2 - 100, y + 6, 200, H).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(this.width / 2 - 100, y + 10 + H, 200, H).build());
	}

	private static Component alertLabel(String area) {
		return Component.literal("Alert: " + (Bosses.alertOn(area) ? "ON" : "OFF"));
	}

	private static Component warpLabel(String area) {
		return Component.literal("Auto warp: " + (AutoWarp.on(area) ? "ON" : "OFF"));
	}

	private static Component leadLabel() {
		int s = State.saved.autoWarpLeadSec;
		return Component.literal(s <= 0 ? "Auto warp when it spawns" : "Auto warp " + s + "s before spawn");
	}

	private static Component timerLabel(String area) {
		return Component.literal("Timer: " + (Bosses.areaShown(area) ? "ON" : "OFF"));
	}

	private static Component respawnLabel(String area) {
		int s = Bosses.areaRespawnSec(area);
		return Component.literal(s % 60 == 0 ? (s / 60) + "m" : s + "s");
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		g.centeredText(this.font, this.title, this.width / 2, top - 26, 0xFFFFFFFF);
		g.centeredText(this.font, Component.literal("Timer off also stops its alert. Click the right button (5m, 10m...) to change respawn time."), this.width / 2, top - 14, 0xFF9CA3AF);
		int rowW = NAME_W + W * 3 + RW + GAP * 4;
		int x = this.width / 2 - rowW / 2;
		for (int i = 0; i < names.size(); i++) {
			g.text(this.font, names.get(i), x, top + i * (H + GAP) + 6, 0xFFE8EAED, true);
		}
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
