package dev.lscontracts;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Shop recipe learner & HUD goal tracker.
 * - Learns any shop item with a "Price:" lore section automatically when you open an NPC shop.
 * - Middle-click any shop item to pin/unpin it to the HUD tracker.
 * - Recursively expands sub-items (e.g. North Star -> Music Box Stone) when you don't own them yet,
 *   and counts compressed materials across all tiers (Base -> Omega) in your inventory + PVs.
 */
public final class ShopTracker {
	private ShopTracker() {}

	private static final int MENU_W = 176;
	private static final Pattern COUNT_PREFIX = Pattern.compile("^([0-9][0-9,]*)x\\s+(.+)$");
	private static final Pattern CREDITS_LINE = Pattern.compile("^([0-9][0-9,.]*\\s*[kmb]?)☀$");
	/** Strips any trailing check/cross icons (Unicode marks or custom font sprite tags like [red_x@...]). */
	private static final Pattern TRAILING_MARK = Pattern.compile("(?:\\s*(?:\\[(?:check|red_x|green_check|cross|tick)[^\\]]*\\]|[✓✔☑✅✗✘✕✖❌×]))+\\s*$");

	static String cleanIngredient(String s) {
		if (s == null) return "";
		String out = s.replaceAll("§.", "").trim();
		out = TRAILING_MARK.matcher(out).replaceAll("").trim();
		// Also strip any stray trailing non-ASCII icon symbol (e.g. private-use glyphs or dingbats)
		while (!out.isEmpty()) {
			char last = out.charAt(out.length() - 1);
			if (Character.isLetterOrDigit(last) || last == ')' || last == ']' || last == '\'' || last == '!' || last == '+') break;
			out = out.substring(0, out.length() - 1).trim();
		}
		return out;
	}

	public static final class Cost {
		public int count;
		public String name;

		public Cost() {}

		public Cost(int count, String name) {
			this.count = count;
			this.name = name;
		}
	}

	public static final class Recipe {
		public String name;
		public String shop;
		public long credits;
		public List<Cost> items = new ArrayList<>();
	}

	/** Where the player's progress for an ingredient lives: NONE (gray), IN_PV (yellow), IN_INV (green). */
	public enum SourceState { NONE, IN_PV, IN_INV }

	public record Line(String label, String progress, double ratio, boolean done, SourceState state) {}

	public record Resolved(String key, String name, long credits, List<Line> lines, double overallRatio) {}

	/** Pre-seeds known Christmas shop chains and cleans any stale trailing marks in saved recipes. */
	public static void init() {
		// Clean any previously saved recipes that had trailing check/cross marks
		boolean cleaned = false;
		for (Recipe r : State.saved.shopRecipes.values()) {
			if (r == null || r.items == null) continue;
			for (Cost c : r.items) {
				if (c == null || c.name == null) continue;
				String clean = cleanIngredient(c.name);
				if (!clean.equals(c.name)) {
					c.name = clean;
					cleaned = true;
				}
			}
		}
		if (cleaned) State.save();

		seed("Holly Stone", "Bramble's Stables", 50_000, List.of(
				new Cost(8, "Super Compressed Gingerbread"), new Cost(4, "Super Compressed Jingle Bell")));
		seed("North Star", "Bramble's Stables", 10_000_000, List.of(
				new Cost(1, "Music Box Stone"), new Cost(4, "Mega Compressed Peppermint"),
				new Cost(4, "Mega Compressed Evergreen"), new Cost(4, "Mega Compressed Sugar Ice")));
		seed("North Star Charm", "Bramble's Stables", 15_000_000, List.of(
				new Cost(1, "Snow Globe Charm"), new Cost(4, "Mega Compressed Evergreen"),
				new Cost(6, "Mega Compressed Sugar Ice")));
		seed("[Red-Nosed] Tag Voucher", "Bramble's Stables", 0, List.of(
				new Cost(1, "Mega Compressed Gingerbread"), new Cost(1, "Mega Compressed Jingle Bell"),
				new Cost(1, "Mega Compressed Santa's Velvet")));
		seed("Rudolph's Charm", "Bramble's Stables", 500_000, List.of(
				new Cost(1, "Warm Milk Charm"), new Cost(1, "Mega Compressed Santa's Velvet"),
				new Cost(1, "Mega Compressed Peppermint")));
		seed("Warm Milk Charm", "Bramble's Stables", 250_000, List.of(
				new Cost(16, "Super Compressed Gingerbread"), new Cost(8, "Super Compressed Jingle Bell")));
		seed("Bag Of Coal", "Viktor's Trophies", 250_000, List.of(
				new Cost(48, "Super Compressed Gingerbread"), new Cost(48, "Super Compressed Jingle Bell"),
				new Cost(16, "Super Compressed Santa's Velvet")));
		seed("Krampus Charm", "Viktor's Trophies", 2_500_000, List.of(
				new Cost(8, "Krampus Essence"), new Cost(2, "Mega Compressed Santa's Velvet"),
				new Cost(2, "Mega Compressed Peppermint")));
		seed("Krampus Stone", "Viktor's Trophies", 3_000_000, List.of(
				new Cost(10, "Krampus Essence"), new Cost(1, "Elf's Stone"),
				new Cost(1, "Mega Compressed Peppermint")));
		seed("[Naughty] Tag Voucher", "Viktor's Trophies", 0, List.of(
				new Cost(5, "Krampus Essence"), new Cost(1, "Mega Compressed Santa's Velvet")));
		seed("[Nice] Tag Voucher", "Viktor's Trophies", 0, List.of(
				new Cost(5, "Krampus Essence"), new Cost(1, "Mega Compressed Sugar Ice")));
		seed("Elf's Stone", "Pip's Toy Shop", 2_000_000, List.of(
				new Cost(2, "Mega Compressed Santa's Velvet"), new Cost(2, "Mega Compressed Peppermint"),
				new Cost(2, "Mega Compressed Evergreen")));
		seed("[Santa's Helper] Tag Voucher", "Pip's Toy Shop", 0, List.of(
				new Cost(1, "Mega Compressed Peppermint"), new Cost(1, "Mega Compressed Evergreen"),
				new Cost(1, "Mega Compressed Sugar Ice")));
		seed("Music Box Stone", "Pip's Toy Shop", 500_000, List.of(
				new Cost(1, "Mega Compressed Jingle Bell"), new Cost(1, "Mega Compressed Santa's Velvet")));
		seed("Santa's Cookie", "Pip's Toy Shop", 0, List.of(
				new Cost(4, "Super Compressed Gingerbread"), new Cost(4, "Super Compressed Peppermint")));
		seed("Nutcracker Stone", "Pip's Toy Shop", 750_000, List.of(
				new Cost(24, "Super Compressed Gingerbread"), new Cost(16, "Super Compressed Jingle Bell")));
		seed("Snow Globe Charm", "Pip's Toy Shop", 2_500_000, List.of(
				new Cost(1, "Rudolph's Charm"), new Cost(2, "Mega Compressed Peppermint"),
				new Cost(2, "Mega Compressed Evergreen")));
	}

	private static void seed(String name, String shop, long credits, List<Cost> items) {
		String key = Text.norm(name);
		if (State.saved.shopRecipes.containsKey(key)) return;
		Recipe r = new Recipe();
		r.name = name;
		r.shop = shop;
		r.credits = credits;
		r.items = new ArrayList<>(items);
		State.saved.shopRecipes.put(key, r);
	}

	// ---------- screen hooks (middle-click to track) ----------

	public static void afterInit(Minecraft mc, Screen screen, int width, int height) {
		if (!LsContracts.onLightSkies() || !(screen instanceof AbstractContainerScreen<?> cs)) return;
		String title = Text.norm(cs.getTitle().getString());
		if (Vaults.isVaultTitle(title) || TrashPanel.isTrashScreen(title) || title.contains("contract") || title.contains("pursuit")) return;

		long containerSlots = cs.getMenu().slots.stream().filter(s -> !(s.container instanceof Inventory)).count();
		if (containerSlots < 9 || containerSlots % 9 != 0) return;
		int rows = (int) (containerSlots / 9);
		int menuX = (width - MENU_W) / 2;
		int menuY = (height - (114 + rows * 18)) / 2;

		ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> {
			if (event.button() != InputConstants.MOUSE_BUTTON_MIDDLE) return true;
			Slot hit = slotAt(cs, menuX, menuY, event.x(), event.y());
			if (hit == null || hit.container instanceof Inventory) return true;
			Recipe r = parseSlot(hit.getItem(), cs.getTitle().getString());
			if (r == null) return true;
			String key = Text.norm(r.name);
			State.saved.shopRecipes.put(key, r);
			boolean nowTracked = toggleTrack(key);
			mc.getSoundManager().play(Gfx.uiSound(SoundEvents.UI_BUTTON_CLICK, nowTracked ? 1.2f : 0.8f));
			if (mc.player != null) {
				mc.player.sendOverlayMessage(Component.literal((nowTracked ? "Tracking " : "Untracked ") + r.name));
			}
			return false;
		});

		Gfx.afterExtract(screen, g -> {
			boolean anyShop = false;
			for (Slot slot : cs.getMenu().slots) {
				if (slot.container instanceof Inventory) continue;
				ItemStack st = slot.getItem();
				if (st.isEmpty()) continue;
				if (!hasPriceLore(st)) continue;
				anyShop = true;
				String key = Text.norm(st.getHoverName().getString());
				if (isTracked(key)) {
					int sx = menuX + slot.x;
					int sy = menuY + slot.y;
					g.outline(sx - 1, sy - 1, 18, 18, 0xFF38BDF8);
				}
			}
			if (anyShop) {
				g.centeredText(mc.font, "Middle-click an item to track", width / 2, Math.max(2, menuY - 11), 0xFF9CA3AF);
			}
		});
	}

	private static Slot slotAt(AbstractContainerScreen<?> cs, int menuX, int menuY, double mx, double my) {
		for (Slot slot : cs.getMenu().slots) {
			int sx = menuX + slot.x;
			int sy = menuY + slot.y;
			if (mx >= sx - 1 && mx < sx + 17 && my >= sy - 1 && my < sy + 17) return slot;
		}
		return null;
	}

	// ---------- learning from open shops ----------

	/** Called from MenuReader while a container screen is open. */
	public static void learnFromMenu(AbstractContainerScreen<?> cs) {
		String shopName = cs.getTitle().getString().replaceAll("§.", "").trim();
		boolean changed = false;
		for (Slot slot : cs.getMenu().slots) {
			if (slot.container instanceof Inventory) continue;
			Recipe r = parseSlot(slot.getItem(), shopName);
			if (r == null) continue;
			String key = Text.norm(r.name);
			Recipe old = State.saved.shopRecipes.get(key);
			if (old == null || !sameRecipe(old, r)) {
				State.saved.shopRecipes.put(key, r);
				changed = true;
			}
		}
		if (changed) State.save();
	}

	private static boolean sameRecipe(Recipe a, Recipe b) {
		if (a.credits != b.credits || a.items.size() != b.items.size()) return false;
		for (int i = 0; i < a.items.size(); i++) {
			if (a.items.get(i).count != b.items.get(i).count || !a.items.get(i).name.equals(b.items.get(i).name)) return false;
		}
		return true;
	}

	private static boolean hasPriceLore(ItemStack st) {
		for (String raw : MenuReader.lore(st)) {
			if (Text.norm(raw).equals("price:")) return true;
		}
		return false;
	}

	static Recipe parseSlot(ItemStack st, String shopTitle) {
		if (st.isEmpty()) return null;
		List<String> lines = MenuReader.lore(st);
		int priceIdx = -1;
		for (int i = 0; i < lines.size(); i++) {
			if (Text.norm(lines.get(i)).equals("price:")) {
				priceIdx = i;
				break;
			}
		}
		if (priceIdx < 0) return null;

		String itemName = st.getHoverName().getString().replaceAll("§.", "").trim();
		if (itemName.isEmpty()) return null;

		Recipe r = new Recipe();
		r.name = itemName;
		r.shop = shopTitle == null ? "" : shopTitle.replaceAll("§.", "").trim();

		for (int i = priceIdx + 1; i < lines.size(); i++) {
			String clean = lines.get(i).replaceAll("§.", "").trim();
			String n = Text.norm(clean);
			if (n.isEmpty() || n.startsWith("missing ingredients") || n.startsWith("click to")) break;
			if (!clean.startsWith("•") && !clean.startsWith("-") && !clean.startsWith("·")) break;
			String body = TRAILING_MARK.matcher(clean.substring(1).trim()).replaceAll("").trim();
			if (body.isEmpty()) continue;

			String normBody = Text.norm(body);
			Matcher cm = CREDITS_LINE.matcher(normBody);
			if (cm.matches()) {
				long val = Text.num(cm.group(1));
				if (val > 0) r.credits += val;
				continue;
			}
			// Fallback: "10M☀ ✗" where ✗ wasn't in TRAILING_MARK
			int sun = normBody.indexOf('☀');
			if (sun > 0) {
				long val = Text.num(normBody.substring(0, sun).trim());
				if (val > 0) {
					r.credits += val;
					continue;
				}
			}

			body = cleanIngredient(body);
			int count = 1;
			String ingName = body;
			Matcher pm = COUNT_PREFIX.matcher(body);
			if (pm.matches()) {
				long parsed = Text.num(pm.group(1));
				if (parsed > 0) count = (int) parsed;
				ingName = cleanIngredient(pm.group(2));
			}
			if (!ingName.isEmpty()) r.items.add(new Cost(count, ingName));
		}
		return (r.credits > 0 || !r.items.isEmpty()) ? r : null;
	}

	// ---------- tracking state ----------

	public static boolean isTracked(String key) {
		return State.saved.trackedShopItems.contains(key);
	}

	public static boolean toggleTrack(String key) {
		boolean added;
		if (State.saved.trackedShopItems.contains(key)) {
			State.saved.trackedShopItems.remove(key);
			added = false;
		} else {
			State.saved.trackedShopItems.add(key);
			added = true;
		}
		State.save();
		return added;
	}

	public static void clearTracked() {
		if (!State.saved.trackedShopItems.isEmpty()) {
			State.saved.trackedShopItems.clear();
			State.save();
		}
	}

	// ---------- recursive resolution for HUD ----------

	public static List<Resolved> resolved(Minecraft mc) {
		if (State.saved.trackedShopItems.isEmpty()) return List.of();
		Map<String, Long> invBase = Materials.inventoryBaseUnits(mc);
		Map<String, Long> pvBase = Materials.vaultBaseUnits();
		Map<String, Long> totalBase = new LinkedHashMap<>(invBase);
		pvBase.forEach((k, v) -> totalBase.merge(k, v, Long::sum));

		List<Resolved> out = new ArrayList<>();
		for (String key : State.saved.trackedShopItems) {
			Recipe r = State.saved.shopRecipes.get(key);
			if (r == null) continue;
			out.add(resolveOne(mc, key, r, invBase, pvBase, totalBase));
		}
		return out;
	}

	private static SourceState classify(long invHave, long pvHave, long need) {
		long total = invHave + pvHave;
		if (total <= 0) return SourceState.NONE;
		if (invHave >= need) return SourceState.IN_INV;
		if (pvHave > 0) return SourceState.IN_PV;
		return SourceState.IN_INV;
	}

	private static Resolved resolveOne(
			Minecraft mc,
			String key,
			Recipe root,
			Map<String, Long> invBase,
			Map<String, Long> pvBase,
			Map<String, Long> totalBase) {
		long[] credits = {0};
		// Compressed materials aggregated by baseKey -> {baseUnitsNeeded, highestTier, displayBase}
		Map<String, Long> compNeed = new LinkedHashMap<>();
		Map<String, Integer> compTier = new LinkedHashMap<>();
		Map<String, String> compDisplay = new LinkedHashMap<>();
		// Non-compressed items (or already-owned sub-items) aggregated by normName -> {count, display}
		Map<String, Integer> exactNeed = new LinkedHashMap<>();
		Map<String, String> exactDisplay = new LinkedHashMap<>();

		expand(mc, key, root, 1, new HashSet<>(), credits, compNeed, compTier, compDisplay, exactNeed, exactDisplay);

		List<Line> lines = new ArrayList<>();
		double ratioSum = 0;
		int ratioCount = 0;

		for (var e : exactNeed.entrySet()) {
			String k = e.getKey();
			int need = e.getValue();
			int invHave = Materials.exactCountInv(mc, k);
			int pvHave = Materials.exactCountVault(k);
			int have = invHave + pvHave;
			boolean done = have >= need;
			double ratio = Math.min(1.0, (double) have / need);
			ratioSum += ratio;
			ratioCount++;
			lines.add(new Line(exactDisplay.get(k), Math.min(have, need) + " / " + need, ratio, done, classify(invHave, pvHave, need)));
		}

		for (var e : compNeed.entrySet()) {
			String bk = e.getKey();
			long needBase = e.getValue();
			int tier = compTier.getOrDefault(bk, 0);
			long unit = Materials.TIER_MULT[tier];
			int needAtTier = (int) Math.max(1, Math.round((double) needBase / unit));
			long invHave = invBase.getOrDefault(bk, 0L);
			long pvHave = pvBase.getOrDefault(bk, 0L);
			long haveBase = totalBase.getOrDefault(bk, 0L);
			boolean done = haveBase >= needBase;
			double ratio = Math.min(1.0, (double) haveBase / needBase);
			ratioSum += ratio;
			ratioCount++;
			String label = (tier > 0 ? tierPrefix(tier) + " " : "") + compDisplay.get(bk);
			lines.add(new Line(label, Materials.formatProgress(haveBase, needAtTier, tier), ratio, done, classify(invHave, pvHave, needBase)));
		}

		double overall = ratioCount > 0 ? ratioSum / ratioCount : 1.0;
		return new Resolved(key, root.name, credits[0], lines, overall);
	}

	private static void expand(
			Minecraft mc,
			String key,
			Recipe recipe,
			int mult,
			Set<String> visiting,
			long[] credits,
			Map<String, Long> compNeed,
			Map<String, Integer> compTier,
			Map<String, String> compDisplay,
			Map<String, Integer> exactNeed,
			Map<String, String> exactDisplay) {
		if (!visiting.add(key)) return;
		credits[0] += recipe.credits * mult;
		for (Cost c : recipe.items) {
			int need = c.count * mult;
			String ingKey = Text.norm(c.name);
			Recipe sub = State.saved.shopRecipes.get(ingKey);
			if (sub != null) {
				int owned = Materials.exactCount(mc, ingKey);
				if (owned >= need) {
					exactNeed.merge(ingKey, need, Integer::sum);
					exactDisplay.putIfAbsent(ingKey, c.name);
				} else {
					if (owned > 0) {
						exactNeed.merge(ingKey, owned, Integer::sum);
						exactDisplay.putIfAbsent(ingKey, c.name);
					}
					expand(mc, ingKey, sub, need - owned, visiting, credits, compNeed, compTier, compDisplay, exactNeed, exactDisplay);
				}
				continue;
			}
			Materials.Parsed p = Materials.parse(c.name);
			if (p.tier() >= 1) {
				compNeed.merge(p.baseKey(), (long) need * p.mult(), Long::sum);
				compTier.merge(p.baseKey(), p.tier(), Math::max);
				compDisplay.putIfAbsent(p.baseKey(), p.displayBase());
			} else {
				exactNeed.merge(ingKey, need, Integer::sum);
				exactDisplay.putIfAbsent(ingKey, c.name);
			}
		}
		visiting.remove(key);
	}

	private static String tierPrefix(int tier) {
		return switch (tier) {
			case 1 -> "Comp";
			case 2 -> "Super";
			case 3 -> "Mega";
			case 4 -> "Ultra";
			case 5 -> "Omega";
			default -> "";
		};
	}
}
