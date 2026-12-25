package dev.ironmine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/** Works out what is still missing for an item. Plain Java, no Minecraft classes. */
public final class Planner {
	public record Recipe(String name, int hotm, int count, Map<String, Integer> inputs, int seconds) {}

	/**
	 * One step of the crafting tree: {@code have} of {@code needed} are already owned. {@code canMake} more can be
	 * made from owned materials, and {@code ready} means their direct ingredients are all on hand.
	 */
	public record Step(int depth, String id, long needed, long have, long inForge, long canMake, boolean ready) {}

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

	/**
	 * What is still to get for one {@code target}, counted in enchanted and refined items rather than the raw
	 * materials inside them.
	 */
	public Map<String, Long> collect(String target, Map<String, Long> owned) {
		Map<String, Long> stock = new LinkedHashMap<>(owned);
		stock.remove(target);
		Map<String, Long> result = new LinkedHashMap<>();
		Recipe recipe = recipes.get(target);
		if (recipe == null || recipe.inputs() == null) {
			result.put(target, 1L);
			return result;
		}
		recipe.inputs().forEach((input, n) -> gather(input, n, stock, result, new HashSet<>()));
		return result;
	}

	private void gather(String id, long quantity, Map<String, Long> stock, Map<String, Long> result, Set<String> path) {
		long used = Math.min(stock.getOrDefault(id, 0L), quantity);
		if (used > 0) stock.merge(id, -used, Long::sum);
		long left = quantity - used;
		if (left == 0) return;

		Recipe recipe = recipes.get(id);
		if (recipe == null || recipe.inputs() == null) {
			result.merge(id, left, Long::sum);
		} else if (id.startsWith("ENCHANTED_") || id.startsWith("REFINED_")) {
			// Count what owned materials already cover, and use those materials up.
			long covered = canMake(id, left, stock, path);
			if (covered > 0) need(id, covered, stock, new LinkedHashMap<>(), new HashSet<>(path));
			if (left > covered) result.merge(id, left - covered, Long::sum);
		} else if (path.add(id)) {
			long batches = (left + recipe.count() - 1) / recipe.count();
			recipe.inputs().forEach((input, n) -> gather(input, n * batches, stock, result, path));
			long spare = batches * recipe.count() - left;
			if (spare > 0) stock.merge(id, spare, Long::sum);
			path.remove(id);
		}
	}

	/** Something that can be made right now. {@code seconds} is above zero for Forge recipes. */
	public record Action(String id, long count, int seconds) {}

	/**
	 * What can be started right now towards {@code target}: Forge jobs first, longest first so they run while you
	 * mine, then things to craft. Empty if nothing has all its ingredients yet.
	 */
	public List<Action> next(String target, Map<String, Long> owned, Map<String, Long> forge) {
		List<Step> steps = tree(target, owned, forge);
		List<Action> actions = new ArrayList<>();
		Recipe goal = recipes.get(target);
		if (goal == null || goal.inputs() == null) return actions;
		if (steps.stream().filter(s -> s.depth() == 0).allMatch(s -> s.have() >= s.needed())) {
			actions.add(new Action(target, 1, goal.seconds()));
			return actions;
		}
		Map<String, Long> found = new LinkedHashMap<>();
		for (Step step : steps) {
			if (step.ready() && step.have() < step.needed()) {
				found.merge(step.id(), Math.min(step.canMake(), step.needed() - step.have()), Long::sum);
			}
		}
		found.forEach((id, n) -> actions.add(new Action(id, n, recipes.get(id).seconds())));
		actions.sort((a, b) -> Integer.compare(b.seconds(), a.seconds()));
		return actions;
	}

	/** How one shopping list line is doing. {@code ready} means the materials for it are all on hand. */
	public record Wanted(String id, int quantity, long have, boolean ready, int missingKinds) {
		public boolean done() {
			return have >= quantity || ready;
		}
	}

	/** Checks a whole list in order, so two lines never count the same material twice. */
	public List<Wanted> check(Map<String, Integer> list, Map<String, Long> owned) {
		Map<String, Long> stock = new LinkedHashMap<>(owned);
		List<Wanted> result = new ArrayList<>();
		list.forEach((id, quantity) -> {
			long have = owned.getOrDefault(id, 0L);
			Map<String, Long> missing = new LinkedHashMap<>();
			need(id, quantity, stock, missing, new HashSet<>());
			result.add(new Wanted(id, quantity, have, missing.isEmpty(), missing.size()));
		});
		return result;
	}

	/** Every form needed on the way to one {@code target}, parents before their ingredients. */
	public List<Step> tree(String target, Map<String, Long> owned, Map<String, Long> forge) {
		Map<String, Long> stock = new LinkedHashMap<>(owned);
		Map<String, Long> forging = new LinkedHashMap<>(forge);
		forge.forEach((id, n) -> stock.merge(id, n, Long::sum));
		List<Step> steps = new ArrayList<>();
		Recipe recipe = recipes.get(target);
		if (recipe == null || recipe.inputs() == null) return steps;
		recipe.inputs().forEach((input, n) -> step(input, n, 0, stock, forging, steps, new HashSet<>()));
		return steps;
	}

	private void step(String id, long quantity, int depth, Map<String, Long> stock, Map<String, Long> forging,
			List<Step> steps, Set<String> path) {
		long used = Math.min(stock.getOrDefault(id, 0L), quantity);
		if (used > 0) stock.merge(id, -used, Long::sum);
		long fromForge = Math.min(forging.getOrDefault(id, 0L), used);
		if (fromForge > 0) forging.merge(id, -fromForge, Long::sum);
		long left = quantity - used;
		Recipe recipe = recipes.get(id);
		long canMake = canMake(id, left, stock, path);
		boolean ready = false;
		if (canMake > 0) {
			long batches = (canMake + recipe.count() - 1) / recipe.count();
			ready = recipe.inputs().entrySet().stream()
					.allMatch(e -> stock.getOrDefault(e.getKey(), 0L) >= e.getValue() * batches);
		}
		steps.add(new Step(depth, id, quantity, used, fromForge, canMake, ready));

		if (left == 0 || recipe == null || recipe.inputs() == null || !path.add(id)) return;
		long batches = (left + recipe.count() - 1) / recipe.count();
		recipe.inputs().forEach((input, n) -> step(input, n * batches, depth + 1, stock, forging, steps, path));
		long spare = batches * recipe.count() - left;
		if (spare > 0) stock.merge(id, spare, Long::sum);
		path.remove(id);
	}

	/** The most of {@code id}, up to {@code max}, that can be made from what is in stock. */
	private long canMake(String id, long max, Map<String, Long> stock, Set<String> path) {
		Recipe recipe = recipes.get(id);
		if (max == 0 || recipe == null || recipe.inputs() == null) return 0;
		long low = 0, high = max;
		while (low < high) {
			long middle = (low + high + 1) / 2;
			Map<String, Long> copy = new LinkedHashMap<>(stock);
			copy.remove(id);
			Map<String, Long> missing = new LinkedHashMap<>();
			need(id, middle, copy, missing, new HashSet<>(path));
			if (missing.isEmpty()) low = middle;
			else high = middle - 1;
		}
		return low;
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
