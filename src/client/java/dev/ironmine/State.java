package dev.ironmine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
