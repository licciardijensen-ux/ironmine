package dev.ironmine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/** Everything that is saved between sessions. */
public final class State {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** The Forge menu's title, and the source name for what is forging. */
	public static final String FORGE = "The Forge";

	/** Source ("inventory", "Ender Chest (1/9)", ...) -> item ID -> amount. */
	public Map<String, Map<String, Long>> sources = new LinkedHashMap<>();
	/** Pet key -> readable description. */
	public Map<String, String> pets = new LinkedHashMap<>();
	/** Drill ID and source -> installed parts. */
	public Map<String, String> drills = new LinkedHashMap<>();
	/** Tabs switched off in Settings. The extras start off to keep the menu simple. */
	public Set<String> hiddenTabs = new LinkedHashSet<>(List.of("GEAR", "ITEMS", "PETS"));
	public boolean popups = true;
	public boolean popupSound = true;
	/** Item ID -> how many are wanted. */
	public Map<String, Integer> shopping = new LinkedHashMap<>();
	/** Shopping list lines already announced, so each pops up once. */
	public Set<String> announced = new LinkedHashSet<>();
	public int hotmTier = 1;
	public long hotmXp = 0;
	public int goalTier = 7;
	public long xpPerDay = 5200;
	public String commissionDay = "";
	public int commissionsToday = 0;

	public int commissionsTotal = 0;
	/** Most commissions finished in one day. */
	public int bestDay = 0;
	/** Shortest time between two commissions in milliseconds, or 0 if not known yet. */
	public long fastestCommission = 0;
	/** Item milestones already earned. */
	public Set<String> unlocked = new LinkedHashSet<>();
	/** Milestones already announced, so each pops up once. */
	public Set<String> celebrated = new LinkedHashSet<>();

	/** When each recent commission was finished, in milliseconds. */
	public List<Long> commissionTimes = new ArrayList<>();

	/** A longer gap than this counts as a break and is left out of the average. */
	private static final long BREAK = 10 * 60 * 1000;

	/** Call after adding to {@code commissionsToday}. */
	public void commissionDone(long now) {
		commissionsTotal++;
		bestDay = Math.max(bestDay, commissionsToday);
		if (!commissionTimes.isEmpty()) {
			long gap = now - commissionTimes.get(commissionTimes.size() - 1);
			// Two that finish together say nothing about speed.
			if (gap >= 5000 && gap <= BREAK && (fastestCommission == 0 || gap < fastestCommission)) fastestCommission = gap;
		}
		commissionTimes.add(now);
		if (commissionTimes.size() > 500) commissionTimes.remove(0);
	}

	/** Average milliseconds between commissions while mining, or 0 until there are two to compare. */
	public long averageCommissionTime() {
		long total = 0;
		int gaps = 0;
		for (int i = 1; i < commissionTimes.size(); i++) {
			long gap = commissionTimes.get(i) - commissionTimes.get(i - 1);
			if (gap <= BREAK) {
				total += gap;
				gaps++;
			}
		}
		return gaps == 0 ? 0 : total / gaps;
	}

	public Map<String, Long> totals() {
		Map<String, Long> all = new LinkedHashMap<>();
		sources.values().forEach(items -> items.forEach((id, n) -> all.merge(id, n, Long::sum)));
		return all;
	}

	public static State load(Path file) {
		if (!Files.exists(file)) return new State();
		try {
			State state = GSON.fromJson(Files.readString(file), State.class);
			return state == null ? new State() : state;
		} catch (IOException | RuntimeException e) {
			// Keep the unreadable file so nothing is lost when we next save.
			try {
				Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException ignored) {
			}
			return new State();
		}
	}

	public void save(Path file) {
		try {
			Files.writeString(file, GSON.toJson(this));
		} catch (IOException e) {
			System.err.println("[ironmine] could not save: " + e);
		}
	}
}
