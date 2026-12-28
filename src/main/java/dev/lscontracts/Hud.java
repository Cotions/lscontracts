package dev.lscontracts;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Stack of small cards: Contracts, Pursuits, Bosses, Mined, Tool, plus a daily pill.
 * Each card has a coloured accent edge, item icons per row, thin progress bars and
 * fixed number columns so nothing shifts when digits change.
 */
public final class Hud {
	private Hud() {}

	// Palette
	private static final int CARD = 0xC0121418, CARD_HEAD = 0xD01A1D23, TRACK = 0xFF2A2E36,
			TEXT = 0xFFE8EAED, MUTED = 0xFF8A919C, GOOD = 0xFF4ADE80, WARN = 0xFFFACC15;
	private static final int ACC_CONTRACTS = 0xFF38BDF8, ACC_PURSUITS = 0xFFA78BFA, ACC_BOSSES = 0xFFF87171,
			ACC_MINED = 0xFF34D399, ACC_TOOL = 0xFFFBBF24, ACC_RELICS = 0xFF2DD4BF, ACC_MONEY = 0xFFF59E0B;

	private static final int ICON = 12, PAD = 4, ROW = 14, GAP = 3, MIN_W = 150;

	private record Row(ItemStack icon, String label, String value, String pct, int color, double bar, int dot) {
		static Row text(ItemStack icon, String label, String value, int color) {
			return new Row(icon, label, value, "", color, -1, 0);
		}
	}

	private record Card(String key, String title, String meta, int accent, ItemStack icon, List<Row> rows) {}

	private static int stickyWidth;
	private static String stickyKey = "";

	public static void render(GuiGraphicsExtractor g) {
		Minecraft mc = Minecraft.getInstance();
		State.Saved s = State.saved;
		if (mc.player == null || !LsContracts.onLightSkies()) return;
		Font font = mc.font;
		if (Daily.bannerVisible()) banner(g, font);
		if (!s.hudVisible && !editing) return;

		List<Card> cards = new ArrayList<>();
		if (s.showContracts) tasks(cards, "contracts", "Contracts", s.contracts, s.contractsSyncedAt, ACC_CONTRACTS, new ItemStack(Items.PAPER));
		if (s.showPursuits) tasks(cards, "pursuits", "Pursuits", s.pursuits, s.pursuitsSyncedAt, ACC_PURSUITS, new ItemStack(Items.GOLDEN_HELMET));
		if (s.showBosses) bosses(cards);
		if (s.showMoney) money(cards);
		if (s.showBlocks) mined(cards);
		if (s.showTool) tool(cards, mc);
		if (s.showMaterials) materials(cards);
		if (s.showShopTracker) shopTracker(cards, mc);
		if (s.relicFinder && s.showRelics) {
			if (Christmas.here(mc)) christmas(cards, mc);
			else relics(cards, mc);
		}
		String daily = s.dailyAlert ? Daily.status() : null;
		if (editing) {
			// Show every enabled card while moving, even ones with nothing to show yet.
			placeholder(cards, s.showContracts, "contracts", "Contracts", ACC_CONTRACTS, Items.PAPER);
			placeholder(cards, s.showPursuits, "pursuits", "Pursuits", ACC_PURSUITS, Items.GOLDEN_HELMET);
			placeholder(cards, s.showBosses, "bosses", "Bosses", ACC_BOSSES, Items.CLOCK);
			placeholder(cards, s.showMoney, "money", "Money", ACC_MONEY, Items.SUNFLOWER);
			placeholder(cards, s.showBlocks, "mined", "Mined", ACC_MINED, Items.DIAMOND_PICKAXE);
			placeholder(cards, s.showTool, "tool", "Tool", ACC_TOOL, Items.GOLD_INGOT);
			placeholder(cards, s.showMaterials, "materials", "Materials", 0xFFA78BFA, Items.CHEST);
			placeholder(cards, s.showShopTracker, "shop", "Shop Tracker", 0xFF38BDF8, Items.EMERALD);
			placeholder(cards, s.relicFinder && s.showRelics, "relics", "Relics", ACC_RELICS, Items.BRUSH);
			if (daily == null && s.dailyAlert) daily = "?";
		}
		placed.clear();
		if (cards.isEmpty() && daily == null) return;

		// Width: widest label + value + percent column; only grows while the same cards are shown.
		int labelW = 0, valueW = 0, pctW = 0;
		StringBuilder key = new StringBuilder();
		for (Card c : cards) {
			key.append(c.title).append('|');
			labelW = Math.max(labelW, font.width(c.title) + ICON + 4);
			for (Row r : c.rows) {
				labelW = Math.max(labelW, font.width(r.label) + ICON + 4);
				valueW = Math.max(valueW, font.width(r.value));
				pctW = Math.max(pctW, font.width(r.pct));
			}
		}
		int w = Math.max(MIN_W, labelW + 8 + valueW + (pctW > 0 ? 6 + font.width("100%") : 0));
		if (!key.toString().equals(stickyKey)) {
			stickyKey = key.toString();
			stickyWidth = w;
		}
		final int cw = stickyWidth = Math.max(stickyWidth, w);
		final int pctCol = pctW > 0 ? font.width("100%") : 0;

		// Cards without a saved spot stack under each other from the default corner.
		float autoScale = s.hudScale <= 0 ? 1f : s.hudScale;
		float autoY = s.hudY;
		for (Card c : cards) {
			int h = cardHeight(c);
			int[] pos = s.cardPos.get(c.key);
			if (pos != null) {
				float sc = pos[2] / 100f;
				draw(g, c.key, clampX(g, pos[0], (cw + PAD * 2) * sc), clampY(g, pos[1], h * sc), sc, cw + PAD * 2, h,
						() -> card(g, font, c, 0, cw, pctCol));
			} else {
				draw(g, c.key, s.hudX, autoY, autoScale, cw + PAD * 2, h, () -> card(g, font, c, 0, cw, pctCol));
				autoY += (h + GAP) * autoScale;
			}
		}
		if (daily != null) {
			String d = daily;
			int pw = pillWidth(font, d);
			int[] pos = s.cardPos.get("daily");
			if (pos != null) {
				float sc = pos[2] / 100f;
				draw(g, "daily", clampX(g, pos[0], pw * sc), clampY(g, pos[1], 12 * sc), sc, pw, 12, () -> pill(g, font, d, 0));
			} else {
				draw(g, "daily", s.hudX, autoY, autoScale, pw, 12, () -> pill(g, font, d, 0));
			}
		}
	}

	/** Where each card was drawn last frame (screen GUI coords), for the move screen. */
	public record Placed(String key, float x, float y, float w, float h, float scale) {
		public boolean contains(double mx, double my) {
			return mx >= x && my >= y && mx < x + w && my < y + h;
		}
	}

	public static final List<Placed> placed = new ArrayList<>();
	/** True while the move screen is open. */
	public static boolean editing;

	private static void draw(GuiGraphicsExtractor g, String key, float x, float y, float sc, int w, int h, Runnable body) {
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		g.pose().scale(sc, sc);
		body.run();
		g.pose().popMatrix();
		placed.add(new Placed(key, x, y, w * sc, h * sc, sc));
	}

	private static float clampX(GuiGraphicsExtractor g, int x, float w) {
		return Math.max(0, Math.min(x, g.guiWidth() - w));
	}

	private static float clampY(GuiGraphicsExtractor g, int y, float h) {
		return Math.max(0, Math.min(y, g.guiHeight() - h));
	}

	private static int cardHeight(Card c) {
		return ROW + c.rows.size() * ROW + 2;
	}

	private static void placeholder(List<Card> cards, boolean on, String key, String title, int accent, net.minecraft.world.item.Item icon) {
		if (!on) return;
		for (Card c : cards) if (c.key.equals(key)) return;
		cards.add(new Card(key, title, "", accent, new ItemStack(icon), List.of(Row.text(ItemStack.EMPTY, "(nothing yet)", "", MUTED))));
	}

	// ---------- drawing ----------

	private static int card(GuiGraphicsExtractor g, Font font, Card c, int y, int w, int pctCol) {
		int inner = w + PAD * 2;
		int headH = ROW;
		int h = headH + c.rows.size() * ROW + 2;
		g.fill(0, y, inner, y + h, CARD);
		g.fill(0, y, inner, y + headH, CARD_HEAD);
		g.fill(0, y, 2, y + h, c.accent); // accent edge
		icon(g, c.icon, PAD, y + 1);
		g.text(font, c.title, PAD + ICON + 4, y + 3, c.accent, true);
		if (!c.meta.isEmpty()) g.text(font, c.meta, PAD + w - font.width(c.meta), y + 3, MUTED, true);

		int ry = y + headH + 1;
		for (Row r : c.rows) {
			int x = PAD;
			if (r.dot != 0) {
				g.fill(x + 3, ry + 4, x + 8, ry + 9, r.dot);
			} else {
				icon(g, r.icon, x, ry);
			}
			g.text(font, r.label, x + ICON + 4, ry + 2, r.color, true);
			int right = PAD + w;
			if (pctCol > 0 && !r.pct.isEmpty()) g.text(font, r.pct, right - font.width(r.pct), ry + 2, MUTED, true);
			int valueRight = pctCol > 0 && (r.bar >= 0 || !r.pct.isEmpty()) ? right - pctCol - 6 : right;
			g.text(font, r.value, valueRight - font.width(r.value), ry + 2, r.color, true);
			if (r.bar >= 0) {
				int bx = x + ICON + 4, bw = PAD + w - bx, by = ry + ROW - 2;
				g.fill(bx, by, bx + bw, by + 1, TRACK);
				g.fill(bx, by, bx + (int) (bw * Math.min(1, r.bar)), by + 1, r.bar >= 1 ? GOOD : c.accent);
			}
			ry += ROW;
		}
		return y + h;
	}

	private static void icon(GuiGraphicsExtractor g, ItemStack stack, int x, int y) {
		if (stack == null || stack.isEmpty()) return;
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		g.pose().scale(ICON / 16f, ICON / 16f);
		g.item(stack, 0, 0);
		g.pose().popMatrix();
	}

	private static String pillText(String status) {
		return "READY".equals(status) ? "Daily reward ready" : "Daily reward in " + status;
	}

	private static int pillWidth(Font font, String status) {
		return font.width(pillText(status)) + 10;
	}

	private static void pill(GuiGraphicsExtractor g, Font font, String status, int y) {
		boolean ready = "READY".equals(status);
		String text = pillText(status);
		int w = font.width(text) + 10;
		g.fill(0, y, w, y + 12, ready ? 0xD0144D2A : CARD);
		g.fill(0, y, 2, y + 12, ready ? GOOD : MUTED);
		g.text(font, text, 6, y + 2, ready ? GOOD : MUTED, true);
	}

	/** Big centred "claim your daily" text for a few seconds. */
	private static void banner(GuiGraphicsExtractor g, Font font) {
		String msg = "Daily reward ready - claim it!";
		int cx = g.guiWidth() / 2, y = g.guiHeight() / 4;
		g.pose().pushMatrix();
		g.pose().translate(cx, y);
		g.pose().scale(2f, 2f);
		int w = font.width(msg);
		g.fill(-w / 2 - 6, -5, w / 2 + 6, font.lineHeight + 4, 0xD0101418);
		g.fill(-w / 2 - 6, font.lineHeight + 3, w / 2 + 6, font.lineHeight + 4, GOOD);
		g.centeredText(font, msg, 0, 0, GOOD);
		g.pose().popMatrix();
	}

	// ---------- card contents ----------

	private static ItemStack typeIcon(TaskType t) {
		return new ItemStack(switch (t) {
			case BLOCKS -> Items.DIAMOND_PICKAXE;
			case MOBS -> Items.ROTTEN_FLESH;
			case KILLS -> Items.IRON_SWORD;
			case BOSSES -> Items.NETHER_STAR;
			case XP -> Items.EXPERIENCE_BOTTLE;
			default -> Items.PAPER;
		});
	}

	private static void tasks(List<Card> out, String key, String title, List<Entry> list, long syncedAt, int accent, ItemStack icon) {
		if (list.isEmpty() && syncedAt == 0) return;
		List<Row> rows = new ArrayList<>();
		if (list.isEmpty()) rows.add(Row.text(ItemStack.EMPTY, "none", "", MUTED));
		for (Entry e : list) {
			if (!e.known()) {
				rows.add(Row.text(typeIcon(e.type), e.type.label, "new", MUTED));
				continue;
			}
			long cur = e.estimate(State.counterFor(e));
			boolean est = cur != e.progress && !Boolean.TRUE.equals(State.exactSource.get(e.type));
			String label = e.type == TaskType.OTHER ? e.task : e.type.label;
			double ratio = (double) cur / e.goal;
			rows.add(new Row(typeIcon(e.type), label, (est ? "~" : "") + Text.fmt(cur) + " / " + Text.fmt(e.goal),
					(int) Math.floor(ratio * 100) + "%", cur >= e.goal ? GOOD : TEXT, ratio, 0));
		}
		out.add(new Card(key, title, syncedAt == 0 ? "" : ago(syncedAt), accent, icon, rows));
	}

	private static void bosses(List<Card> out) {
		List<Row> rows = new ArrayList<>();
		long now = System.currentTimeMillis();
		for (Bosses.Boss b : Bosses.BOSSES.values()) {
			if (!Bosses.areaShown(b.area) || !Bosses.showRow(b)) continue;
			String value;
			int color, dot;
			long age = (now - b.since) / 1000;
			long left = b.respawnSec - age;
			// Spawn/kill lines only show in the warp you're in, so old info goes stale once you leave.
			boolean stale = b.since == 0 || (b.alive && age > 20 * 60) || (!b.alive && left < (b.silentSpawn ? -180 : -60));
			if (stale) {
				value = "?";
				color = MUTED;
				dot = 0xFF4B5563;
			} else if (b.alive) {
				Float hp = Bosses.HP.get(b);
				value = "alive " + Bosses.mmss(age) + (hp != null && State.saved.showBossHp ? "  " + Math.round(hp * 100) + "%" : "");
				color = GOOD;
				dot = GOOD;
			} else if (b.silentSpawn && left <= 0) {
				value = "up now"; // no spawn message unless you're in Frozen: assume it spawned when the timer ended
				color = GOOD;
				dot = GOOD;
			} else {
				value = (b.nextUp ? "next " : "") + (left > 0 ? Bosses.mmss(left) : "soon");
				color = left <= 30 ? WARN : TEXT;
				dot = left <= 30 ? WARN : 0xFF6B7280;
			}
			rows.add(new Row(ItemStack.EMPTY, (stale || b.whichUnknown) && b.partner != null ? "Archangels" : b.name, value, "", color, -1, dot));
		}
		if (now - WorldTimers.nearbyAt < 2000) {
			long left = WorldTimers.nearbyLeft;
			rows.add(new Row(ItemStack.EMPTY, "Nearby spawn", Bosses.mmss(left), "", left <= 30 ? WARN : TEXT, -1, left <= 30 ? WARN : 0xFF6B7280));
		}
		if (!rows.isEmpty()) out.add(new Card("bosses", "Bosses", "", ACC_BOSSES, new ItemStack(Items.CLOCK), rows));
	}

	private static List<Row> moneyRows = List.of();
	private static long moneyAt;

	static String moneyPeriod(double sec) {
		return sec <= 0 ? "Since start" : sec == 60 ? "Last minute" : sec == 3600 ? "Last hour" : "Last " + Math.round(sec / 60) + " min";
	}

	private static void money(List<Card> out) {
		if (!Money.started()) return;
		long now = System.currentTimeMillis();
		if (now - moneyAt > 500) {
			moneyAt = now;
			State.Saved s = State.saved;
			Money.Window w = s.moneyPeriodSec <= 0 ? Money.session(now) : Money.last(s.moneyPeriodSec, now);
			List<Row> rows = new ArrayList<>();
			rows.add(Row.text(new ItemStack(Items.CLOCK), moneyPeriod(s.moneyPeriodSec), Money.fmt(w.credits()) + "☀", TEXT));
			rows.add(Row.text(new ItemStack(Items.SUNFLOWER), "Per hour", Money.fmt(w.creditsPerHour()) + "☀/h", GOOD));
			if (s.moneyBlocks) rows.add(Row.text(new ItemStack(Items.DIAMOND_PICKAXE), "Blocks", Math.round(w.blocksPerMinute()) + "/min", TEXT));
			if (s.moneyXp) rows.add(Row.text(new ItemStack(Items.EXPERIENCE_BOTTLE), "XP", Money.fmt(w.xpPerHour()) + "/h", TEXT));
			if (s.moneyLastBlock) rows.add(Row.text(new ItemStack(Items.STONE), "Last block", "+" + Money.fmt(Money.lastCredits) + "☀  +" + Money.fmt(Money.lastXp) + " XP", MUTED));
			Money.Source forge = s.moneyForge ? Money.earned.get(Money.FORGE) : null;
			if (forge != null) rows.add(Row.text(new ItemStack(Items.ANVIL), "Forge x" + forge.count, "+" + Money.fmt(forge.credits) + "☀", WARN));
			moneyRows = rows;
		}
		out.add(new Card("money", "Money", "", ACC_MONEY, new ItemStack(Items.SUNFLOWER), moneyRows));
	}

	private static void mined(List<Card> out) {
		if (State.sessionBlockTotal == 0) return;
		double hours = (System.currentTimeMillis() - State.sessionStart) / 3_600_000.0;
		String meta = hours > 0.02 ? Text.fmt(Math.round(State.sessionBlockTotal / hours)) + "/h" : "";
		List<Row> rows = new ArrayList<>();
		rows.add(Row.text(new ItemStack(Items.DIAMOND_PICKAXE), "Total", Text.fmt(State.sessionBlockTotal), TEXT));
		long[] rate = MiningRate.perHour();
		if (rate != null) rows.add(Row.text(new ItemStack(Items.CLOCK), "Last 5 min", Text.fmt(rate[0]) + "/h  " + Text.fmt(rate[1]) + " XP/h", TEXT));
		State.sessionBlocks.entrySet().stream()
				.sorted((a, b) -> a.getValue().equals(b.getValue()) ? a.getKey().compareTo(b.getKey()) : Long.compare(b.getValue(), a.getValue()))
				.limit(Math.max(0, State.saved.blockTypesShown))
				.forEach(e -> rows.add(Row.text(State.sessionBlockIcons.getOrDefault(e.getKey(), ItemStack.EMPTY), e.getKey(),
						Text.fmt(e.getValue()), MUTED)));
		out.add(new Card("mined", "Mined", meta, ACC_MINED, new ItemStack(Items.DIAMOND_PICKAXE), rows));
	}

	private static void tool(List<Card> out, Minecraft mc) {
		if (State.toolLabel == null || State.toolGoal <= 0) return;
		long cur = State.toolNow();
		boolean est = State.toolLocal > 0 || State.toolBase >= 0;
		double ratio = (double) cur / State.toolGoal;
		List<Row> rows = List.of(new Row(mc.player.getMainHandItem(), Text.fmt(State.toolGoal - cur) + " left",
				(est ? "~" : "") + Text.fmt(cur) + " / " + Text.fmt(State.toolGoal), (int) Math.floor(ratio * 100) + "%", TEXT, ratio, 0));
		out.add(new Card("tool", State.toolLabel, "", ACC_TOOL, new ItemStack(Items.GOLD_INGOT), rows));
	}

	private static void relics(List<Card> out, Minecraft mc) {
		String area = Relics.area();
		if (area == null) return;
		List<Row> rows = new ArrayList<>();
		int total = Relics.in(area).size();
		if (total == 0) {
			rows.add(Row.text(ItemStack.EMPTY, "No relic list for this area yet", "", MUTED));
		} else {
			int found = Relics.foundCount(area);
			double ratio = (double) found / total;
			rows.add(new Row(new ItemStack(Items.BRUSH), "Found", found + " / " + total, (int) Math.floor(ratio * 100) + "%",
					found >= total ? GOOD : TEXT, ratio, 0));
			List<Relics.Relic> near = Relics.nearest();
			for (int i = 0; i < Math.min(3, near.size()); i++) {
				Relics.Relic r = near.get(i);
				int dy = (int) Math.round(r.center().y - mc.player.getEyeY());
				String height = Math.abs(dy) < 3 ? "" : (dy > 0 ? "  up " : "  down ") + Math.abs(dy);
				rows.add(Row.text(ItemStack.EMPTY, "Relic " + r.number(), Relics.distance(mc, r) + "m " + Relics.arrow(mc, r) + height, i == 0 ? WARN : MUTED));
			}
		}
		out.add(new Card("relics", "Relics", area, ACC_RELICS, new ItemStack(Items.BRUSH), rows));
	}

	private static void christmas(List<Card> out, Minecraft mc) {
		List<Row> rows = new ArrayList<>();
		for (String cat : Christmas.categories()) {
			if (!Christmas.visible(cat)) continue;
			int total = Christmas.in(cat).size();
			if (total == 0) continue;
			int found = Christmas.foundCount(cat);
			double ratio = (double) found / total;
			rows.add(new Row(ItemStack.EMPTY, cat, found + " / " + total, (int) Math.floor(ratio * 100) + "%",
					found >= total ? GOOD : Christmas.color(cat), ratio, 0));
		}
		List<Christmas.Spot> near = Christmas.nearest();
		for (int i = 0; i < Math.min(3, near.size()); i++) {
			Christmas.Spot s = near.get(i);
			int dy = (int) Math.round(s.center().y - mc.player.getEyeY());
			String height = Math.abs(dy) < 3 ? "" : (dy > 0 ? "  up " : "  down ") + Math.abs(dy);
			rows.add(Row.text(ItemStack.EMPTY, Christmas.shortLabel(s.category()) + " " + s.number(),
					Christmas.distance(mc, s) + "m " + Christmas.arrow(mc, s) + height, i == 0 ? Christmas.color(s.category()) : MUTED));
		}
		if (rows.isEmpty()) rows.add(Row.text(ItemStack.EMPTY, "No active quest (/quests)", "", MUTED));
		out.add(new Card("relics", "Christmas", "Quests", 0xFFF87171, new ItemStack(Items.SPRUCE_SAPLING), rows));
	}

	private static void materials(List<Card> out) {
		List<Materials.Row> top = Materials.top(5);
		if (top.isEmpty()) return;
		List<Row> rows = new ArrayList<>();
		for (Materials.Row r : top) {
			String val = "+" + Materials.formatCompact(r.sessionUnits());
			if (r.perHour() >= 1) val += " (" + Materials.formatRateCompact(r.perHour()) + ")";
			rows.add(new Row(ItemStack.EMPTY, r.name(), val, "", TEXT, -1, 0));
		}
		out.add(new Card("materials", "Materials", "Session", 0xFFA78BFA, new ItemStack(Items.CHEST), rows));
	}

	private static void shopTracker(List<Card> out, Minecraft mc) {
		List<ShopTracker.Resolved> items = ShopTracker.resolved(mc);
		if (items.isEmpty()) return;
		List<Row> rows = new ArrayList<>();
		for (ShopTracker.Resolved res : items) {
			String hdrVal = res.credits() > 0 ? Money.fmt(res.credits()) + "☀" : "";
			String hdrPct = (int) Math.floor(res.overallRatio() * 100) + "%";
			rows.add(new Row(new ItemStack(Items.EMERALD), res.name(), hdrVal, hdrPct,
					res.overallRatio() >= 1.0 ? GOOD : 0xFF38BDF8, res.overallRatio(), 0));
			for (ShopTracker.Line l : res.lines()) {
				int color = switch (l.state()) {
					case IN_INV -> GOOD;
					case IN_PV -> WARN;
					case NONE -> MUTED;
				};
				String pct = l.done()
						? (l.state() == ShopTracker.SourceState.IN_PV ? "PV" : "✓")
						: (int) Math.floor(l.ratio() * 100) + "%";
				rows.add(new Row(ItemStack.EMPTY, "  " + l.label(), l.progress(), pct, color, l.done() ? -1 : l.ratio(), 0));
			}
		}
		out.add(new Card("shop", "Shop Tracker", items.size() + " goal" + (items.size() == 1 ? "" : "s"), 0xFF38BDF8, new ItemStack(Items.EMERALD), rows));
	}

	private static String ago(long t) {
		long min = (System.currentTimeMillis() - t) / 60000;
		if (min < 1) return "now";
		if (min < 60) return min + "m ago";
		long hrs = min / 60;
		return hrs < 48 ? hrs + "h ago" : hrs / 24 + "d ago";
	}
}
