package dev.ironmine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/** Reads SkyBlock data from items the client already has. Never clicks or sends anything. */
public final class Scanner {
	private static final Pattern STORED = Pattern.compile("Stored: ([\\d,]+)/");
	private static final Pattern PET_LEVEL = Pattern.compile("\\[Lvl (\\d+)]");

	private final State state;
	private final Data data;

	public Scanner(State state, Data data) {
		this.state = state;
		this.data = data;
	}

	/** Replaces what we knew about one storage place with what is in it now. */
	public void scan(String source, List<ItemStack> stacks) {
		Map<String, Long> items = new LinkedHashMap<>();
		if (source.equals(State.FORGE)) {
			scanForge(stacks);
			return;
		}
		boolean sack = source.endsWith("Sack") || source.endsWith("Sacks");
		state.drills.keySet().removeIf(key -> key.endsWith(" @ " + source));

		for (ItemStack stack : stacks) {
			if (stack.isEmpty()) continue;
			CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
			String id = tag.getStringOr("id", "");
			if (id.isEmpty()) continue;
			if (id.equals("PET")) {
				readPet(stack, tag);
				continue;
			}
			long amount = stack.getCount();
			if (sack) {
				Matcher stored = STORED.matcher(lore(stack));
				if (!stored.find()) continue; // a menu button, not a stored item
				amount = Long.parseLong(stored.group(1).replace(",", ""));
			}
			items.merge(id, amount, Long::sum);
			if (id.contains("_DRILL_") || id.equals("DIVAN_DRILL")) readDrill(source, id, stack);
		}
		state.sources.put(source, items);
	}

	/** Counts what is in the Forge slots. Those are the icons that show a time remaining. */
	private void scanForge(List<ItemStack> stacks) {
		Map<String, Long> items = new LinkedHashMap<>();
		for (ItemStack stack : stacks) {
			if (stack.isEmpty() || !lore(stack).contains("Time Remaining")) continue;
			String name = stack.getHoverName().getString().strip();
			data.items().forEach((id, item) -> {
				if (item.name().equalsIgnoreCase(name)) items.merge(id, (long) Math.max(1, item.count()), Long::sum);
			});
		}
		state.sources.put(State.FORGE, items);
	}

	private static String lore(ItemStack stack) {
		StringBuilder text = new StringBuilder();
		for (Component line : stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines()) {
			text.append(line.getString()).append('\n');
		}
		return text.toString();
	}

	/** Installed parts are listed by name in the drill's description. */
	private void readDrill(String source, String id, ItemStack stack) {
		if (id.endsWith("_ENGINE")) return; // a drill part, not a drill
		String text = lore(stack);
		List<String> parts = new ArrayList<>();
		data.items().forEach((partId, part) -> {
			boolean isPart = partId.endsWith("_DRILL_ENGINE") || partId.endsWith("_FUEL_TANK")
					|| partId.startsWith("GOBLIN_OMELETTE") || partId.equals("TUNGSTEN_KEYCHAIN")
					|| partId.equals("STARFALL_SEASONING");
			// Whole-line match, so "Goblin Omelette" does not match "Pesto Goblin Omelette".
			if (isPart && text.lines().map(String::strip)
					.anyMatch(line -> line.equals(part.name()) || line.equals(part.name() + " Module"))) {
				parts.add(part.name());
			}
		});
		state.drills.put(data.name(id) + " @ " + source, parts.isEmpty() ? "no parts found" : String.join(", ", parts));
	}

	private void readPet(ItemStack stack, CompoundTag tag) {
		try {
			JsonObject info = JsonParser.parseString(tag.getStringOr("petInfo", "{}")).getAsJsonObject();
			String type = info.get("type").getAsString();
			String tier = info.get("tier").getAsString();
			String key = info.has("uuid") ? info.get("uuid").getAsString() : type + ":" + tier;
			Matcher level = PET_LEVEL.matcher(stack.getHoverName().getString());
			state.pets.put(key, tier + " " + type.replace('_', ' ') + (level.find() ? " (level " + level.group(1) + ")" : ""));
		} catch (RuntimeException e) {
			// Menu icons can look like pets without full data; skip them.
		}
	}
}
