package dev.ironmine;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/** Works out what is still missing for an item. Plain Java, no Minecraft classes. */
public final class Planner {
	public record Recipe(String name, int hotm, int count, Map<String, Integer> inputs) {}

	private final Map<String, Recipe> recipes;

	public Planner(Map<String, Recipe> recipes) {
		this.recipes = recipes;
	}

	/** Missing base materials for one more {@code target}, after using what is owned. */
	public Map<String, Long> missing(String target, Map<String, Long> owned) {
		Map<String, Long> stock = new LinkedHashMap<>(owned);
		stock.remove(target); // asking for the target means making a new one
		Map<String, Long> missing = new LinkedHashMap<>();
		need(target, 1, stock, missing, new HashSet<>());
		return missing;
	}

	private void need(String id, long quantity, Map<String, Long> stock, Map<String, Long> missing, Set<String> path) {
		long used = Math.min(stock.getOrDefault(id, 0L), quantity);
		if (used > 0) stock.merge(id, -used, Long::sum);
		long left = quantity - used;
		if (left == 0) return;

		Recipe recipe = recipes.get(id);
		if (recipe == null || recipe.inputs() == null || !path.add(id)) {
			missing.merge(id, left, Long::sum);
			return;
		}
		long batches = (left + recipe.count() - 1) / recipe.count();
		recipe.inputs().forEach((input, n) -> need(input, n * batches, stock, missing, path));
		long spare = batches * recipe.count() - left;
		if (spare > 0) stock.merge(id, spare, Long::sum);
		path.remove(id);
	}
}
