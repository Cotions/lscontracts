package dev.lscontracts;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * LightSkies pets are floating item displays with a name label ("Relic Pet [Tier 9]") riding them.
 * Yours is the one you last equipped ("You equipped Relic Pet!", remembered between restarts);
 * if several players have that pet out, the closest one to you.
 * Stops every pet from being drawn and shows yours as a potion-style icon.
 * Only changes what your client draws.
 */
public final class Pets {
	private static final Pattern PET_NAME = Pattern.compile("(?i)(\\bpet\\b|\\[tier\\s*\\d+\\])");
	private static final Pattern TIER = Pattern.compile("(?i)\\[tier\\s*(\\d+)\\]");
	private static final Pattern EQUIPPED = Pattern.compile("^\\[lightskies\\] • you equipped (.+?)!$");
	private static final Identifier BG = Identifier.withDefaultNamespace("hud/effect_background");
	/** Used only before the mod has seen you equip a pet: your pet follows you, so it stays within a few blocks. */
	private static final double OWN_RANGE_SQ = 8 * 8;
	/** Pets float right next to their owner. */
	private static final double NEAR_PLAYER_SQ = 3 * 3;

	private static final IntSet ALL = new IntOpenHashSet();
	private static int ownId = -1;
	private static ItemStack ownStack = ItemStack.EMPTY;
	private static String ownName = "";
	private static String tier = "";

	private Pets() {}

	public static void tick(Minecraft mc) {
		ALL.clear();
		ownId = -1;
		if (mc.level == null || mc.player == null) return;
		String want = State.saved.petName;
		Entity best = null;
		double bestD = want.isEmpty() ? OWN_RANGE_SQ : Double.MAX_VALUE;
		var players = mc.level.players();
		for (Entity e : mc.level.entitiesForRendering()) {
			if (!(e instanceof Display.ItemDisplay d) || !isPet(d, players)) continue;
			ALL.add(e.getId());
			if (!State.saved.petEquipped) continue;
			double mine = e.distanceToSqr(mc.player);
			if (mine >= bestD) continue;
			if (!want.isEmpty()) {
				if (baseName(d).equals(want)) { best = e; bestD = mine; }
				continue;
			}
			// Never seen you equip one yet: guess the pet nearest you.
			boolean closerToOther = false;
			for (Player p : players) {
				if (p != mc.player && e.distanceToSqr(p) < mine) { closerToOther = true; break; }
			}
			if (!closerToOther) { best = e; bestD = mine; }
		}
		logNearby(mc, best);
		if (best == null) return; // keep the last look while your pet is out of sight
		ownId = best.getId();
		ItemStack s = ((Display.ItemDisplay) best).getItemStack();
		if (!ItemStack.isSameItemSameComponents(s, ownStack)) {
			ownStack = s.copy();
			String name = displayName((Display.ItemDisplay) best);
			Matcher m = TIER.matcher(name);
			tier = m.find() ? m.group(1) : "";
			ownName = name.replaceAll("(?i)\\s*\\[tier\\s*\\d+\\]", "").trim();
		}
	}

	/** "Relic Pet [Tier 9]": the item name, or the label riding it if the item isn't named like a pet. */
	private static String displayName(Display.ItemDisplay d) {
		String name = strip(d.getItemStack().getHoverName().getString());
		if (!PET_NAME.matcher(name).find()) {
			String l = label(d);
			if (!l.isEmpty()) name = l;
		}
		return name;
	}

	/** "relic pet": lowercase, no tier, to compare with the equip message. */
	private static String baseName(Display.ItemDisplay d) {
		return displayName(d).replaceAll("(?i)\\s*\\[tier\\s*\\d+\\]", "").trim().toLowerCase(java.util.Locale.ROOT);
	}

	/**
	 * A pet: a floating item named "... Pet" / "[Tier N]",
	 * or a floating item with a text label riding it that floats right next to a player.
	 */
	private static boolean isPet(Display.ItemDisplay d, java.util.List<? extends Player> players) {
		ItemStack stack = d.getItemStack();
		if (stack.isEmpty()) return false;
		if (PET_NAME.matcher(strip(stack.getHoverName().getString())).find()) return true;
		if (label(d).isEmpty()) return false;
		for (Player p : players) if (p.distanceToSqr(d) < NEAR_PLAYER_SQ) return true;
		return false;
	}

	/** Text of the label riding this display ("" if none). */
	private static String label(Entity d) {
		for (Entity p : d.getPassengers()) {
			if (p instanceof Display.TextDisplay t) return strip(t.getText().getString()).replace('\n', ' ').trim();
		}
		return "";
	}

	private static String strip(String s) {
		return net.minecraft.util.StringUtil.stripColor(s);
	}

	private static int lastLogged = -1;
	private static long lastScanLog;

	/** Log line for troubleshooting: what floats near you, once when it changes (max every 30 s). */
	private static void logNearby(Minecraft mc, Entity own) {
		long now = System.currentTimeMillis();
		int sig = ALL.size() * 31 + (own == null ? 0 : 1);
		if (sig == lastLogged || now - lastScanLog < 30_000) return;
		lastLogged = sig;
		lastScanLog = now;
		StringBuilder b = new StringBuilder();
		for (Entity e : mc.level.entitiesForRendering()) {
			if (!(e instanceof Display) || e.distanceToSqr(mc.player) > 36) continue;
			String what = e instanceof Display.ItemDisplay d ? "item '" + d.getItemStack().getHoverName().getString() + "' label '" + label(d) + "'"
					: e instanceof Display.TextDisplay t ? "text '" + t.getText().getString().replace('\n', ' ') + "'" : "block";
			b.append("\n  ").append(what).append(" riders=").append(e.getPassengers().size())
					.append(e.getVehicle() != null ? " riding" : "");
		}
		LsContracts.LOG.info("[lscontracts] pets: {} nearby, yours: {}. Displays within 6 blocks:{}",
				ALL.size(), own == null ? "not found" : ((Display.ItemDisplay) own).getItemStack().getHoverName().getString(), b);
	}

	/** n is the normalized chat line. */
	public static void onChat(String n) {
		if (n.startsWith("[lightskies] • you unequipped your pet")) {
			State.saved.petEquipped = false;
			ownStack = ItemStack.EMPTY;
			State.save();
			return;
		}
		Matcher m = EQUIPPED.matcher(n);
		if (m.find() && PET_NAME.matcher(m.group(1)).find()) {
			PetReminder.onEquip(State.saved.petName, m.group(1));
			State.saved.petName = m.group(1).replaceAll("(?i)\\s*\\[tier\\s*\\d+\\]", "").trim();
			State.saved.petEquipped = true;
			ownStack = ItemStack.EMPTY; // pick up the new one's look on the next scan
			lastLogged = -1;
			lastScanLog = 0;
			State.save();
		}
	}

	public static void onJoin() {
		ALL.clear();
		ownId = -1;
	}

	/** Called from the render check for every entity. */
	public static boolean hide(Entity e) {
		if (!(e instanceof Display) || !State.saved.hidePets || ALL.isEmpty() || !LsContracts.onLightSkies()) return false;
		if (ALL.contains(e.getId())) return true;
		// Anything riding a pet (extra parts) goes with it.
		Entity v = e.getVehicle();
		return v != null && ALL.contains(v.getId());
	}

	/** Potion-style icon in the top-right, placed after your good effects. */
	public static void render(GuiGraphicsExtractor g) {
		Minecraft mc = Minecraft.getInstance();
		if (!State.saved.petBadge || !State.saved.petEquipped || ownStack.isEmpty() || mc.player == null) return;
		if (Ui.screen(mc) != null && Ui.screen(mc).showsActiveEffects()) return;
		int good = 0;
		for (MobEffectInstance i : mc.player.getActiveEffects()) {
			if (i.showIcon() && i.getEffect().value().isBeneficial()) good++;
		}
		int x = g.guiWidth() - 25 * (good + 1);
		int y = 1;
		Gfx.sprite(g, BG, x, y, 24, 24);
		g.item(ownStack, x + 4, y + 4);
		if (!tier.isEmpty()) {
			var font = mc.font;
			g.text(font, tier, x + 23 - font.width(tier), y + 15, 0xFFFFD866, true);
		}
	}

	public static String name() {
		return ownName;
	}
}
