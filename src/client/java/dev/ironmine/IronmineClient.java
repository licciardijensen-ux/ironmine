package dev.ironmine;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;

public class IronmineClient implements ClientModInitializer {
	/** HotM XP needed in total to reach tiers 1 to 10. */
	private static final long[] TOTAL_XP = {0, 3000, 12000, 37000, 97000, 197000, 347000, 557000, 847000, 1247000};
	private static final Pattern STORAGE = Pattern.compile("^(Ender Chest \\(\\d+/\\d+\\)|.*Backpack.*\\(Slot #\\d+\\)|.* Sacks?|Pets.*|The Forge)$");
	private static final Pattern COMMISSION = Pattern.compile("^[\\w' ]+ Commission Complete! Visit the King to claim your rewards!$");
	/** Checklist: label, then the item IDs that count as having it. */
	private static final String[][] GEAR = {
			{"Golden Shovel", "GOLD_SPADE"},
			{"Glacite Armor", "GLACITE_HELMET", "GLACITE_CHESTPLATE", "GLACITE_LEGGINGS", "GLACITE_BOOTS"},
			{"Mithril Drill SX-R226 or better", "MITHRIL_DRILL_1", "MITHRIL_DRILL_2"},
			{"Titanium Drill", "TITANIUM_DRILL_1", "TITANIUM_DRILL_2", "TITANIUM_DRILL_3", "TITANIUM_DRILL_4", "DIVAN_DRILL"},
			{"Sorrow Armor", "SORROW_HELMET", "SORROW_CHESTPLATE", "SORROW_LEGGINGS", "SORROW_BOOTS"},
			{"Divan Armor", "DIVAN_HELMET", "DIVAN_CHESTPLATE", "DIVAN_LEGGINGS", "DIVAN_BOOTS"},
			{"Dwarven Handwarmers", "DWARVEN_HANDWARMERS"},
			{"Pendant of Divan", "DIVAN_PENDANT"}};

	Data data;
	private Planner planner;
	State state;
	private KeyMapping openKey;
	private Scanner scanner;
	Icons icons;
	private Alerts alerts;
	/** True while the tab list is showing the Forge, so it is being kept up to date. */
	boolean forgeLive;
	private Path file;
	private int ticks;

	@Override
	public void onInitializeClient() {
		data = Data.load();
		planner = new Planner(data.items());
		file = FabricLoader.getInstance().getConfigDir().resolve("ironmine.json");
		state = State.load(file);
		scanner = new Scanner(state, data);

		openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.ironmine.open", InputConstants.KEY_I,
				KeyMapping.Category.register(Identifier.fromNamespaceAndPath("ironmine", "main"))));
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> watch(screen));
		ClientReceiveMessageEvents.GAME.register(this::chat);
		icons = new Icons(data);
		alerts = new Alerts(state, icons);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("ironmine", "alerts"), alerts::draw);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(literal("im")
				.executes(c -> say(c.getSource(), this::summary))
				.then(literal("need").then(item().executes(c -> say(c.getSource(),
						() -> need(StringArgumentType.getString(c, "item"))))))
				.then(literal("gear").executes(c -> say(c.getSource(), this::gear)))
				.then(literal("parts").executes(c -> say(c.getSource(), () -> list(state.drills, "Open your inventory with a drill in it."))))
				.then(literal("pets").executes(c -> say(c.getSource(), () -> list(state.pets, "Open /pets so I can read them."))))
				.then(literal("sources").executes(c -> say(c.getSource(), () -> state.sources.isEmpty()
						? List.of("Nothing scanned yet.") : List.copyOf(state.sources.keySet()))))
				.then(literal("hotm").then(argument("tier", IntegerArgumentType.integer(1, 10))
						.then(argument("xpIntoTier", LongArgumentType.longArg(0)).executes(c -> say(c.getSource(), () -> {
							state.hotmTier = IntegerArgumentType.getInteger(c, "tier");
							state.hotmXp = LongArgumentType.getLong(c, "xpIntoTier");
							return summary();
						})))))
				.then(literal("target").then(argument("tier", IntegerArgumentType.integer(1, 10)).executes(c -> say(c.getSource(), () -> {
					state.goalTier = IntegerArgumentType.getInteger(c, "tier");
					return summary();
				}))))
				.then(literal("rate").then(argument("xpPerDay", LongArgumentType.longArg(1)).executes(c -> say(c.getSource(), () -> {
					state.xpPerDay = LongArgumentType.getLong(c, "xpPerDay");
					return summary();
				}))))
				.then(literal("reset").then(literal("confirm").executes(c -> say(c.getSource(), () -> {
					reset();
					return List.of("Cleared scanned items, pets and drills.");
				}))))));
	}

	private RequiredArgumentBuilder<FabricClientCommandSource, String> item() {
		return argument("item", StringArgumentType.word()).suggests((context, builder) -> {
			String typed = builder.getRemaining().toUpperCase(Locale.ROOT);
			data.targets().stream().filter(id -> id.contains(typed)).forEach(builder::suggest);
			return builder.buildFuture();
		});
	}

	private int say(FabricClientCommandSource source, Supplier<List<String>> lines) {
		lines.get().forEach(line -> source.sendFeedback(Component.literal(line)));
		refresh();
		return 1;
	}

	private void tick(Minecraft client) {
		while (openKey.consumeClick()) {
			scanTabList(client);
			scanInventory(client); // so the menu opens with what you are carrying right now
			resetDay();
			client.gui.setScreen(new IronScreen(this));
		}
		if (++ticks % 40 == 0) {
			scanTabList(client);
			scanInventory(client);
		}
	}

	private void scanTabList(Minecraft client) {
		if (client.getConnection() == null) return;
		List<String> lines = new ArrayList<>();
		for (PlayerInfo entry : client.getConnection().getOnlinePlayers()) {
			Component name = entry.getTabListDisplayName();
			if (name != null) lines.add(name.getString());
		}
		forgeLive = scanner.tabList(lines);
		if (forgeLive) refresh();
	}

	private void scanInventory(Minecraft client) {
		if (client.player == null) return;
		Inventory inventory = client.player.getInventory();
		List<ItemStack> stacks = new ArrayList<>();
		boolean onSkyBlock = false;
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			stacks.add(stack);
			// Slot 8 holds the SkyBlock Menu star, so other game modes do not wipe the inventory.
			if (i == 8 && stack.getHoverName().getString().contains("SkyBlock Menu")) onSkyBlock = true;
		}
		if (onSkyBlock) {
			scanner.scan("inventory", stacks);
			refresh();
		}
	}

	/** Re-reads a storage menu while it is open, because contents arrive after it does. */
	private void watch(Screen screen) {
		if (!(screen instanceof AbstractContainerScreen<?> container)) return;
		String title = screen.getTitle().getString();
		if (!STORAGE.matcher(title).matches()) return;
		int[] age = {0};
		ScreenEvents.afterTick(screen).register(current -> {
			if (++age[0] % 10 != 0) return;
			List<ItemStack> stacks = new ArrayList<>();
			for (Slot slot : container.getMenu().slots) {
				if (!(slot.container instanceof Inventory)) stacks.add(slot.getItem());
			}
			// An all-empty menu is usually still loading.
			if (stacks.stream().allMatch(ItemStack::isEmpty)) return;
			scanner.scan(title, stacks);
			refresh();
		});
	}

	/** Collects the text shown when hovering any part of a message. */
	private static void hovers(Component part, Set<String> found) {
		if (part.getStyle().getHoverEvent() instanceof HoverEvent.ShowText shownText) found.add(shownText.value().getString());
		part.getSiblings().forEach(child -> hovers(child, found));
	}

	private void chat(Component message, boolean overlay) {
		if (!overlay && message.getString().startsWith("[Sacks]")) {
			Set<String> found = new LinkedHashSet<>();
			hovers(message, found);
			found.forEach(scanner::sackChange);
			refresh();
			return;
		}
		if (overlay || !COMMISSION.matcher(message.getString().replaceAll("\u00a7.", "").strip()).matches()) return;
		resetDay();
		state.commissionsToday++;
		state.commissionDone(System.currentTimeMillis());
		refresh();
	}

	private void resetDay() {
		String today = LocalDate.now(ZoneOffset.UTC).toString();
		if (!today.equals(state.commissionDay)) {
			state.commissionDay = today;
			state.commissionsToday = 0;
		}
	}

	void reset() {
		state.sources.clear();
		state.pets.clear();
		state.drills.clear();
		refresh();
	}

	/** How far along the goal is, from 0 to 1. */
	double fraction() {
		long goal = TOTAL_XP[state.goalTier - 1];
		return goal == 0 ? 1 : Math.min(1.0, (double) (TOTAL_XP[state.hotmTier - 1] + state.hotmXp) / goal);
	}

	List<Planner.Wanted> shoppingList() {
		return planner.check(state.shopping, state.totals());
	}

	/** Adds to (or with a negative number, takes from) a shopping list line. */
	void want(String id, int change) {
		int quantity = Math.min(9999, state.shopping.getOrDefault(id, 0) + change);
		if (quantity <= 0) state.shopping.remove(id);
		else state.shopping.put(id, quantity);
		state.announced.remove(id);
		// Do not pop up for something that was already complete when it was added.
		shoppingList().stream().filter(w -> w.id().equals(id) && w.done()).forEach(w -> state.announced.add(id));
		refresh();
	}

	private void announce() {
		if (!state.popups) return;
		List<Planner.Wanted> list = shoppingList();
		boolean fresh = false;
		for (Planner.Wanted wanted : list) {
			if (wanted.done() && state.announced.add(wanted.id())) {
				fresh = true;
				alerts.show(wanted.id(), wanted.have() >= wanted.quantity() ? "Collected!" : "Ready to make!",
						wanted.quantity() + " x " + data.name(wanted.id()));
			}
		}
		if (fresh && list.size() > 1 && list.stream().allMatch(Planner.Wanted::done)) {
			alerts.show(list.get(0).id(), "Shopping list complete!", "Everything on it is ready");
		}
	}

	List<Milestones.Milestone> milestones() {
		return Milestones.all(state, carried());
	}

	private void celebrate() {
		List<Milestones.Milestone> fresh = milestones().stream()
				.filter(m -> m.done() && state.celebrated.add(m.id())).toList();
		if (!state.popups || fresh.isEmpty()) return;
		// Several at once (such as on first use) share one pop-up.
		if (fresh.size() > 2) {
			alerts.show(fresh.get(0).icon(), fresh.size() + " milestones unlocked!", "See the Milestones tab");
		} else {
			fresh.forEach(m -> alerts.show(m.icon(), "Milestone unlocked!", m.title()));
		}
	}

	void refresh() {
		announce();
		resetDay();
		celebrate();
		state.save(file);
	}

	String progress() {
		long total = TOTAL_XP[state.hotmTier - 1] + state.hotmXp;
		long left = Math.max(0, TOTAL_XP[state.goalTier - 1] - total);
		long days = (left + state.xpPerDay - 1) / state.xpPerDay;
		return "HotM " + state.hotmTier + " -> " + state.goalTier + ": " + number(left) + " XP, about " + days + " days";
	}

	private List<String> summary() {
		resetDay();
		return List.of(progress(), "Commissions today: " + state.commissionsToday,
				"Commands: need, gear, parts, pets, sources, hotm, target, rate, reset");
	}

	Map<String, Long> forgeContents() {
		return state.sources.getOrDefault(State.FORGE, Map.of());
	}

	/** Everything owned outside the Forge. */
	Map<String, Long> carried() {
		Map<String, Long> owned = state.totals();
		forgeContents().forEach((item, n) -> owned.merge(item, -n, Long::sum));
		return owned;
	}

	List<Planner.Step> plan(String id) {
		return planner.tree(id, carried(), forgeContents());
	}

	List<Planner.Action> next(String id) {
		return planner.next(id, carried(), forgeContents());
	}

	Map<String, Long> stillToCollect(String id) {
		return planner.collect(id, state.totals());
	}

	static String time(long seconds) {
		if (seconds < 60) return seconds + "s";
		long hours = seconds / 3600, minutes = seconds % 3600 / 60;
		if (hours == 0) return minutes + "m";
		return hours + "h" + (minutes > 0 ? " " + minutes + "m" : "");
	}

	/** Every form needed for an item, then the raw materials left to collect. */
	List<String> need(String raw) {
		String id = raw.toUpperCase(Locale.ROOT);
		Planner.Recipe recipe = data.items().get(id);
		if (recipe == null || recipe.inputs() == null) return List.of("No recipe for " + raw + ". Press Tab for item IDs.");

		Map<String, Long> owned = state.totals();
		Map<String, Long> forge = state.sources.getOrDefault(State.FORGE, Map.of());
		forge.forEach((item, n) -> owned.merge(item, -n, Long::sum)); // totals() includes the Forge

		List<String> lines = new ArrayList<>();
		lines.add(recipe.name() + (recipe.hotm() > 0 ? " (HotM " + recipe.hotm() + ")" : ""));
		if (owned.getOrDefault(id, 0L) > 0) lines.add("You already own one. \u2714");
		if (forge.getOrDefault(id, 0L) > 0) lines.add("One is in your Forge. \u2714");
		if (!state.sources.containsKey(State.FORGE)) lines.add("Forge not checked yet: open it once.");
		lines.add("");
		lines.add("Have / need, every form:");
		for (Planner.Step step : planner.tree(id, owned, forge)) {
			lines.add("  ".repeat(step.depth()) + data.name(step.id()) + "  " + number(step.have()) + "/" + number(step.needed())
					+ (step.inForge() > 0 ? " (" + number(step.inForge()) + " in Forge)" : "")
					+ (step.have() >= step.needed() ? " \u2714" : ""));
		}

		Map<String, Long> missing = planner.collect(id, state.totals());
		lines.add("");
		lines.add(missing.isEmpty() ? "You have all the materials. \u2714" : "Still to collect:");
		missing.forEach((item, n) -> lines.add("  " + number(n) + " x " + data.name(item)));
		return lines;
	}

	List<String> gear() {
		Map<String, Long> owned = state.totals();
		List<String> lines = new ArrayList<>();
		for (String[] row : GEAR) {
			// Armor needs all four pieces; drill rows accept any one of the IDs.
			boolean armor = row[0].endsWith("Armor");
			long have = java.util.Arrays.stream(row, 1, row.length).filter(id -> owned.getOrDefault(id, 0L) > 0).count();
			boolean done = armor ? have == row.length - 1 : have > 0;
			lines.add((done ? "[x] " : "[ ] ") + row[0] + (armor && !done && have > 0 ? " (" + have + "/4)" : ""));
		}
		return lines;
	}

	private static List<String> list(Map<String, String> entries, String empty) {
		if (entries.isEmpty()) return List.of(empty);
		return entries.entrySet().stream()
				.map(e -> e.getKey().contains(" @ ") ? e.getKey() + ": " + e.getValue() : e.getValue()).toList();
	}

	static String number(long n) {
		return String.format(Locale.ROOT, "%,d", n);
	}
}
