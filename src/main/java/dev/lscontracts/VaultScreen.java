package dev.lscontracts;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * A button for each of your PVs, a search through them (from what you've opened before),
 * and part-full stacks you could merge. Enter opens the PV number you typed, or the first result.
 */
public class VaultScreen extends LsScreen {
	private static final int ROW = 18;
	private EditBox search;
	private final List<Line> lines = new ArrayList<>();
	private int scroll;
	/** Rows of PV buttons above the list. */
	private int pvRows;

	private record Line(ItemStack icon, String left, String right, int color, int vault) {}

	public VaultScreen() {
		super(Component.literal("Player vaults"));
		VaultSwitch.status = "";
	}

	@Override
	protected void init() {
		int w = Math.min(320, this.width - 20);
		String typed = search == null ? "" : search.getValue();
		search = new EditBox(this.font, this.width / 2 - w / 2, 28, w, 18, Component.literal("Search"));
		search.setHint(Component.literal("Search your vaults, or type a PV number + Enter"));
		search.setMaxLength(64);
		search.setValue(typed);
		search.setResponder(t -> rebuild());
		addRenderableWidget(search);
		setInitialFocus(search);
		int perRow = Math.max(1, (w + 2) / 22), count = Vaults.count();
		pvRows = Math.min((count + perRow - 1) / perRow, Math.max(1, (this.height - 130) / 18));
		for (int i = 0; i < Math.min(count, pvRows * perRow); i++) {
			int n = i + 1;
			Button b = Button.builder(Component.literal(String.valueOf(n)), btn -> VaultSwitch.open(n))
					.bounds(this.width / 2 - w / 2 + i % perRow * 22, 50 + i / perRow * 18, 20, 16).build();
			b.active = !VaultSwitch.finding();
			addRenderableWidget(b);
		}
		Button find = Button.builder(Component.literal("Find my PVs"), b -> VaultSwitch.find()).bounds(this.width / 2 - 103, this.height - 26, 100, 20)
				.tooltip(Tooltip.create(Component.literal("Finds out how many PVs your rank has. Takes about 8 seconds. Use it again if your rank changes."))).build();
		find.active = !VaultSwitch.finding();
		addRenderableWidget(find);
		addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose()).bounds(this.width / 2 + 3, this.height - 26, 100, 20).build());
		rebuild();
	}

	/** The number of PVs changed, or finding them started or stopped. */
	void refresh() {
		clearWidgets();
		init();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (search.isFocused() && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
			String q = search.getValue().trim();
			if (q.matches("[1-9]\\d?")) {
				VaultSwitch.open(Integer.parseInt(q));
				return true;
			}
			for (Line l : lines) {
				if (l.vault() <= 0 || q.isEmpty()) continue;
				VaultSwitch.open(l.vault());
				return true;
			}
		}
		return super.keyPressed(event);
	}

	private static ItemStack icon(State.VaultItem v) {
		Identifier id = Identifier.tryParse(v.id);
		return id == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.getValue(id));
	}

	private void rebuild() {
		lines.clear();
		scroll = 0;
		String q = search == null ? "" : search.getValue();
		if (!q.isBlank()) {
			for (Vaults.Hit h : Vaults.search(q)) {
				String right = "x" + Text.fmt(h.total()) + (h.stacks() > 1 ? "  (" + h.stacks() + " stacks)" : "");
				lines.add(new Line(icon(h.item()), "PV " + h.vault() + "   " + h.item().name, right, 0xFFE8EAED, h.vault()));
			}
			if (lines.isEmpty()) lines.add(new Line(ItemStack.EMPTY, "Nothing found", "", 0xFF8A919C, -1));
			return;
		}
		List<Vaults.Merge> merges = Vaults.merges();
		lines.add(new Line(ItemStack.EMPTY, merges.isEmpty() ? "No part-full stacks to merge" : "Could merge (part-full stacks):", "", 0xFF38BDF8, -1));
		for (Vaults.Merge m : merges) {
			StringBuilder where = new StringBuilder();
			for (var e : m.perVault().entrySet()) {
				if (where.length() > 0) where.append(", ");
				where.append("PV ").append(e.getKey()).append(": ").append(e.getValue());
			}
			int firstVault = m.perVault().keySet().iterator().next();
			lines.add(new Line(icon(m.item()), m.item().name + "   " + where, "frees " + m.freed() + (m.freed() == 1 ? " slot" : " slots"), 0xFFE8EAED, firstVault));
		}
		int seen = State.saved.vaults.size();
		lines.add(new Line(ItemStack.EMPTY, seen == 0 ? "No vaults saved yet: open /pv 1, /pv 2... once each." : "Vaults saved: " + State.saved.vaults.keySet(), "", 0xFF8A919C, -1));
	}

	private int listTop() {
		return 54 + pvRows * 18;
	}

	private int visibleRows() {
		return Math.max(1, (this.height - 34 - listTop()) / ROW);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sx, double sy) {
		scroll = Math.max(0, Math.min(Math.max(0, lines.size() - visibleRows()), scroll - (int) Math.signum(sy)));
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		int i = (int) ((event.y() - listTop()) / ROW) + scroll;
		if (event.y() < listTop() || i < 0 || i >= lines.size()) return false;
		Line l = lines.get(i);
		if (l.vault() <= 0) return false;
		VaultSwitch.open(l.vault());
		return true;
	}

	@Override
	protected void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		boolean note = !VaultSwitch.status.isEmpty();
		g.centeredText(this.font, note ? VaultSwitch.status : this.title.getString(), this.width / 2, 12, note ? 0xFFFFD866 : 0xFFFFFFFF);
		int w = Math.min(320, this.width - 20), x = this.width / 2 - w / 2;
		int rows = visibleRows();
		for (int r = 0; r < rows && r + scroll < lines.size(); r++) {
			Line l = lines.get(r + scroll);
			int y = listTop() + r * ROW;
			boolean hover = l.vault() > 0 && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + ROW;
			g.fill(x, y, x + w, y + ROW - 2, hover ? 0xC02A2E36 : 0xA0121418);
			if (!l.icon().isEmpty()) g.item(l.icon(), x + 2, y);
			int tx = x + (l.icon().isEmpty() ? 6 : 22);
			int rw = this.font.width(l.right());
			String left = l.left();
			int maxLeft = w - (tx - x) - rw - 10;
			while (this.font.width(left) > maxLeft && left.length() > 3) left = left.substring(0, left.length() - 4) + "...";
			g.text(this.font, left, tx, y + 4, l.color(), true);
			if (rw > 0) g.text(this.font, l.right(), x + w - rw - 4, y + 4, 0xFF8A919C, true);
		}
		if (lines.size() > rows) g.centeredText(this.font, "scroll for more", this.width / 2, listTop() + rows * ROW, 0xFF8A919C);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
