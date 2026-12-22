package dev.lscontracts;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Money tracker details: speeds on top, then where the credits came from and everything that went off. */
public class MoneyScreen extends LsScreen {
	private static final int HEAD = 0xFFFBBF24, TEXT = 0xFFE5E7EB, MUTED = 0xFF9CA3AF;
	private final Screen parent;
	private int scroll;

	public MoneyScreen(Screen parent) {
		super(Component.literal("Money tracker"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int y = this.height - 28;
		addRenderableWidget(Button.builder(Component.literal("Start over"), b -> {
			Money.reset();
			scroll = 0;
		}).bounds(this.width / 2 - 155, y, 150, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(this.width / 2 + 5, y, 150, 20).build());
	}

	/** Four columns; the first is left-aligned, the rest right-aligned. */
	private record Line(int color, String... cells) {}

	private static List<Line> lines() {
		long now = System.currentTimeMillis();
		List<Line> out = new ArrayList<>();
		out.add(new Line(HEAD, "Speed", "Credits/h", "XP/h", "Blocks/min"));
		speed(out, "Last minute", Money.last(60, now));
		speed(out, "Last 10 minutes", Money.last(600, now));
		speed(out, "Last hour", Money.last(3600, now));
		Money.Window all = Money.session(now);
		speed(out, "Since start (" + AfkWatch.duration((long) (all.seconds() * 1000)) + ")", all);
		out.add(new Line(TEXT));
		sources(out, "Earned", Money.earned, all.credits());
		if (!Money.extra.isEmpty()) {
			double total = Money.extra.values().stream().mapToDouble(s -> s.credits).sum();
			out.add(new Line(TEXT));
			sources(out, "Extra (not in the speeds)", Money.extra, total);
		}
		out.add(new Line(TEXT));
		out.add(new Line(HEAD, "Went off", "Times", "", ""));
		if (Money.triggers.isEmpty()) out.add(new Line(MUTED, "nothing yet", "", "", ""));
		Money.triggers.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
				.forEach(e -> out.add(new Line(TEXT, e.getKey(), Text.fmt(e.getValue()), "", "")));
		return out;
	}

	private static void speed(List<Line> out, String name, Money.Window w) {
		out.add(new Line(TEXT, name, Money.fmt(w.creditsPerHour()), Money.fmt(w.xpPerHour()), Text.fmt(Math.round(w.blocksPerMinute()))));
	}

	private static void sources(List<Line> out, String title, java.util.Map<String, Money.Source> map, double total) {
		out.add(new Line(HEAD, title, "Credits", "Times", "Share"));
		if (map.isEmpty()) out.add(new Line(MUTED, "nothing yet", "", "", ""));
		map.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue().credits, a.getValue().credits))
				.forEach(e -> out.add(new Line(TEXT, e.getKey(), Money.fmt(e.getValue().credits), Text.fmt(e.getValue().count),
						total > 0 ? Math.round(100 * e.getValue().credits / total) + "%" : "")));
		if (map.size() > 1) out.add(new Line(MUTED, "Total", Money.fmt(total), "", ""));
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		g.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFFFF);
		List<Line> list = lines();
		int top = 30, rows = Math.max(1, (this.height - 36 - top) / 11);
		scroll = Math.max(0, Math.min(scroll, list.size() - rows));
		int w = Math.min(380, this.width - 20), left = (this.width - w) / 2, col = w / 5;
		for (int i = 0; i < rows && i + scroll < list.size(); i++) {
			Line l = list.get(i + scroll);
			int y = top + i * 11;
			for (int c = 0; c < l.cells.length; c++) {
				String s = l.cells[c];
				int x = c == 0 ? left : left + w - (3 - c) * col - this.font.width(s);
				g.text(this.font, s, x, y, l.color, true);
			}
		}
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		scroll -= (int) Math.signum(scrollY) * 3;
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
