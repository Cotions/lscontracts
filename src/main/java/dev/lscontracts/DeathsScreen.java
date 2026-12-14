package dev.lscontracts;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Your recent deaths, newest first: when, and what the server said. */
public class DeathsScreen extends LsScreen {
	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d HH:mm", Locale.ROOT);
	private final Screen parent;

	public DeathsScreen(Screen parent) {
		super(Component.literal("Recent deaths"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int y = this.height - 30;
		addRenderableWidget(Button.builder(Component.literal("Clear"), b -> {
			State.saved.deaths.clear();
			State.save();
		}).bounds(this.width / 2 - 155, y, 150, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(this.width / 2 + 5, y, 150, 20).build());
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		g.centeredText(this.font, this.title, this.width / 2, 14, 0xFFFFFFFF);
		List<State.Death> list = State.saved.deaths;
		int y = 34, max = this.height - 40, left = Math.max(10, this.width / 2 - 200);
		if (list.isEmpty()) {
			g.centeredText(this.font, Component.literal("No deaths saved."), this.width / 2, y, 0xFF9CA3AF);
			return;
		}
		for (int i = list.size() - 1; i >= 0 && y + 10 <= max; i--) {
			State.Death d = list.get(i);
			String when = LocalDateTime.ofInstant(Instant.ofEpochMilli(d.at), ZoneId.systemDefault()).format(WHEN);
			g.text(this.font, when, left, y, 0xFFF87171, true);
			String text = this.font.plainSubstrByWidth(d.text, this.width - left - 80 - 10);
			g.text(this.font, text, left + 80, y, 0xFFE5E7EB, true);
			y += 12;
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
