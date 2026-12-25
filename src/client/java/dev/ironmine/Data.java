package dev.ironmine;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;

/** Recipes bundled with the mod. */
public record Data(List<String> targets, Map<String, Planner.Recipe> items, Map<String, Icon> icons) {
	public record Icon(String item, int damage, String model, String texture) {}

	public static Data load() {
		try (InputStream in = Data.class.getResourceAsStream("/ironmine/recipes.json");
				Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
			return new Gson().fromJson(reader, Data.class);
		} catch (IOException e) {
			throw new IllegalStateException("Cannot read recipes.json", e);
		}
	}

	public String name(String id) {
		Planner.Recipe item = items.get(id);
		return item == null ? id : item.name();
	}
}
