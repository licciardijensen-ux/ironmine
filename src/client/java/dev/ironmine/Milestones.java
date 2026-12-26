package dev.ironmine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Milestones worked out from what the mod has seen. */
final class Milestones {
	record Milestone(String id, String title, String goalText, String icon, long have, long goal, boolean done) {
		double fraction() {
			return done ? 1 : Math.min(1.0, (double) have / goal);
		}
	}

	private Milestones() {}

	/** {@code owned} is everything you have outside the Forge. */
	static List<Milestone> all(State state, Map<String, Long> owned) {
		List<Milestone> list = new ArrayList<>();
		item(list, state, owned, "Golden Start", "Own a Golden Shovel", "GOLD_SPADE", 1, "GOLD_SPADE");
		item(list, state, owned, "First Refined", "Own a Refined Mithril", "REFINED_MITHRIL", 1, "REFINED_MITHRIL");
		item(list, state, owned, "Mithril Hoard", "Hold 160 Enchanted Mithril", "ENCHANTED_MITHRIL", 160, "ENCHANTED_MITHRIL");
		item(list, state, owned, "Drill Sergeant", "Own your first drill", "MITHRIL_DRILL_1", 1,
				"MITHRIL_DRILL_1", "MITHRIL_DRILL_2", "GEMSTONE_DRILL_1", "GEMSTONE_DRILL_2", "GEMSTONE_DRILL_3",
				"GEMSTONE_DRILL_4", "TITANIUM_DRILL_1", "TITANIUM_DRILL_2", "TITANIUM_DRILL_3", "TITANIUM_DRILL_4", "DIVAN_DRILL");
		item(list, state, owned, "Titan", "Own a Titanium Drill", "TITANIUM_DRILL_1", 1,
				"TITANIUM_DRILL_1", "TITANIUM_DRILL_2", "TITANIUM_DRILL_3", "TITANIUM_DRILL_4");
		item(list, state, owned, "Divine Drill", "Own Divan's Drill", "DIVAN_DRILL", 1, "DIVAN_DRILL");
		set(list, state, owned, "Glacite Suit", "Glacite Armor", "GLACITE");
		set(list, state, owned, "Sorrow Suit", "Sorrow Armor", "SORROW");
		set(list, state, owned, "Divan Suit", "Divan Armor", "DIVAN");
		item(list, state, owned, "Warm Hands", "Own Dwarven Handwarmers", "DWARVEN_HANDWARMERS", 1, "DWARVEN_HANDWARMERS");
		item(list, state, owned, "Pendant Power", "Own a Pendant of Divan", "DIVAN_PENDANT", 1, "DIVAN_PENDANT");

		for (int tier : new int[] {3, 5, 7, 10}) {
			list.add(count("hotm" + tier, "Mountain Tier " + tier, "Reach HotM " + tier, "MITHRIL_ORE", state.hotmTier, tier));
		}
		int[] commissions = {1, 50, 250, 1000};
		String[] names = {"First Orders", "Busy Miner", "Royal Favourite", "King's Champion"};
		for (int i = 0; i < commissions.length; i++) {
			list.add(count("comms" + commissions[i], names[i], "Finish " + commissions[i] + " commissions", "DIVAN_PENDANT",
					state.commissionsTotal, commissions[i]));
		}
		list.add(count("day20", "Marathon", "20 commissions in one day", "FUEL_TANK", state.bestDay, 20));
		long fastest = state.fastestCommission;
		list.add(new Milestone("fast", "Speed Miner", "A commission in under 2 minutes", "DRILL_ENGINE",
				fastest > 0 && fastest < 120_000 ? 1 : 0, 1, fastest > 0 && fastest < 120_000));
		return list;
	}

	private static Milestone count(String id, String title, String text, String icon, long have, long goal) {
		return new Milestone(id, title, text, icon, Math.min(have, goal), goal, have >= goal);
	}

	/** Items can be used up or upgraded, so once earned these stay earned. */
	private static Milestone kept(State state, String title, String text, String icon, long have, long goal) {
		if (have >= goal) state.unlocked.add(title);
		boolean done = state.unlocked.contains(title);
		return new Milestone(title, title, text, icon, done ? goal : have, goal, done);
	}

	private static void item(List<Milestone> list, State state, Map<String, Long> owned, String title, String text,
			String icon, long goal, String... ids) {
		long have = Arrays.stream(ids).mapToLong(id -> owned.getOrDefault(id, 0L)).sum();
		list.add(kept(state, title, text, icon, Math.min(have, goal), goal));
	}

	private static void set(List<Milestone> list, State state, Map<String, Long> owned, String title, String text,
			String prefix) {
		long have = Arrays.stream(new String[] {"_HELMET", "_CHESTPLATE", "_LEGGINGS", "_BOOTS"})
				.filter(piece -> owned.getOrDefault(prefix + piece, 0L) > 0).count();
		list.add(kept(state, title, "Own all of " + text, prefix + "_CHESTPLATE", have, 4));
	}
}
