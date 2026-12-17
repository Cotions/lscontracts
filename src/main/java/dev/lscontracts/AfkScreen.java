package dev.lscontracts;

import java.io.File;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** AFK log, newest first: hits while AFK (who was near, screenshots) and AFK session summaries. */
public class AfkScreen extends LsScreen {
	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d HH:mm", Locale.ROOT);
	private final Screen parent;
	private double scroll;
	private int contentH;

	public AfkScreen(Screen parent) {
		super(Component.literal("AFK log"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int y = this.height - 26, w = 100, x = this.width / 2 - (w * 3 + 8) / 2;
		addRenderableWidget(Button.builder(Component.literal("Screenshots"), b -> openFolder(AfkWatch.shotsDir()))
				.bounds(x, y, w, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Clear"), b -> {
			State.saved.afkLog.clear();
			State.save();
			scroll = 0;
		}).bounds(x + w + 4, y, w, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(x + 2 * (w + 4), y, w, 20).build());
	}

	private record Line(FormattedCharSequence text, int color, int indent) {}

	private List<Line> lines(int width) {
		List<Line> out = new ArrayList<>();
		List<String> now = AfkWatch.current();
		if (now != null) {
			for (String s : now) wrap(out, s, 0xFF7DD3FC, 0, width);
			out.add(null);
		}
		List<State.AfkEntry> list = State.saved.afkLog;
		for (int i = list.size() - 1; i >= 0; i--) {
			State.AfkEntry e = list.get(i);
			String when = LocalDateTime.ofInstant(Instant.ofEpochMilli(e.at), ZoneId.systemDefault()).format(WHEN);
			boolean hit = "hit".equals(e.kind);
			wrap(out, when + "  " + e.title, hit ? 0xFFF87171 : 0xFF7DD3FC, 0, width);
			for (String l : e.lines) wrap(out, l, 0xFFE5E7EB, 8, width);
			if (!e.shots.isEmpty()) {
				String first = e.shots.get(0), last = e.shots.get(e.shots.size() - 1);
				wrap(out, e.shots.size() + " screenshot" + (e.shots.size() == 1 ? "" : "s") + ": " + first
						+ (e.shots.size() > 1 ? " ... " + last : ""), 0xFFFBBF24, 8, width);
			}
			out.add(null);
		}
		return out;
	}

	private void wrap(List<Line> out, String s, int color, int indent, int width) {
		for (FormattedCharSequence f : this.font.split(Component.literal(s), width - indent)) out.add(new Line(f, color, indent));
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		g.centeredText(this.font, this.title, this.width / 2, 10, 0xFFFFFFFF);
		g.centeredText(this.font, Component.literal("Screenshots: " + AfkWatch.shotsDir().getPath()), this.width / 2, 22, 0xFF9CA3AF);
		int left = Math.max(8, this.width / 2 - 230), right = this.width - left, top = 36, bottom = this.height - 32;
		List<Line> list = lines(right - left);
		if (list.isEmpty()) {
			g.centeredText(this.font, Component.literal("Nothing yet. Hits while AFK and AFK sessions show up here."), this.width / 2, top + 4, 0xFF9CA3AF);
			return;
		}
		contentH = 0;
		for (Line l : list) contentH += l == null ? 6 : 10;
		scroll = Math.max(0, Math.min(scroll, Math.max(0, contentH - (bottom - top))));
		g.enableScissor(left, top, right, bottom);
		int y = top - (int) scroll;
		for (Line l : list) {
			if (l != null && y + 10 > top && y < bottom) g.text(this.font, l.text(), left + l.indent(), y, l.color(), true);
			y += l == null ? 6 : 10;
		}
		g.disableScissor();
	}

	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		scroll = Math.max(0, scroll - dy * 20);
		return true;
	}

	private static void openFolder(File dir) {
		try {
			dir.mkdirs();
			String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
			String[] cmd = os.contains("win") ? new String[] {"explorer", dir.getAbsolutePath()}
					: os.contains("mac") ? new String[] {"open", dir.getAbsolutePath()}
					: new String[] {"xdg-open", dir.getAbsolutePath()};
			new ProcessBuilder(cmd).start();
		} catch (Exception e) {
			LsContracts.LOG.warn("[lscontracts] couldn't open {}", dir, e);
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
