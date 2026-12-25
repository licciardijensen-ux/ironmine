package dev.ironmine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The mod's menu. Vanilla buttons take the clicks and are painted over with a flat style. */
public class IronScreen extends Screen {
	private enum Tab {
		NEXT("Next", "DRILL_ENGINE"), PROGRESS("HotM", "MITHRIL_ORE"), COMMS("Comms", "DIVAN_PENDANT"), CRAFT("Craft", "MITHRIL_DRILL_1"), LIST("List", "REFINED_MITHRIL"),
		GEAR("Gear", "DIVAN_CHESTPLATE"), ITEMS("Items", "ENCHANTED_COAL"), PETS("Pets", "GOBLIN_OMELETTE");

		final String label, icon;

		Tab(String label, String icon) {
			this.label = label;
			this.icon = icon;
		}
	}

	/** A button and how to paint it. */
	private record Skin(Button button, String label, String icon, boolean selected) {}

	/** A card in a scrolling column, or a heading when {@code name} is null. {@code key} makes it clickable. */
	private record Entry(String key, int depth, String heading, String icon, String name, String count, String status,
			int color, double fraction) {
		static Entry heading(String text, int color) {
			return new Entry(null, 0, text, null, null, "", "", color, 0);
		}

		int height() {
			return name == null ? 14 : 30;
		}
	}

	private static final int TEXT = 0xFFEDEFF5;
	private static final int MUTED = 0xFF8C93A8;
	private static final int PANEL = 0xF510131A;
	private static final int CARD = 0xFF1B1F2A;
	private static final int HOVER = 0xFF2A3040;
	private static final int ACCENT = 0xFF4CC9F0;
	private static final int GREEN = 0xFF3DDC97;
	private static final int ORANGE = 0xFFFFB454;

	// Remembered while the game is running, so the menu reopens where you left it.
	private static Tab tab = Tab.NEXT;
	private static String selected = "MITHRIL_DRILL_1";
	private static String search = "";
	private static final Set<String> open = new HashSet<>();

	private final IronmineClient mod;
	private final List<Skin> skins = new ArrayList<>();
	private final List<Skin> pickSkins = new ArrayList<>();
	private final List<Skin> cardSkins = new ArrayList<>();
	private final List<Entry> shown = new ArrayList<>();
	private final List<Integer> shownY = new ArrayList<>();
	private List<Entry> entries = List.of();
	private int left, panelWidth, pickWidth, scroll, page, age;
	private boolean confirmReset;

	IronScreen(IronmineClient mod) {
		super(Component.literal("Ironmine"));
		this.mod = mod;
	}

	@Override
	protected void init() {
		panelWidth = Math.min(width - 16, 460);
		left = (width - panelWidth) / 2;
		pickWidth = Math.min(140, panelWidth * 2 / 5);
		skins.clear();
		pickSkins.clear();
		cardSkins.clear();
		shown.clear();
		shownY.clear();

		int tabWidth = panelWidth / Tab.values().length;
		for (Tab t : Tab.values()) {
			button(skins, t.label, t.icon, t == tab, left + t.ordinal() * tabWidth, 20, tabWidth - 2, 20, () -> {
				tab = t;
				search = "";
				scroll = page = 0;
				confirmReset = false;
				rebuildWidgets();
			});
		}
		flat("Close", left + panelWidth - 60, height - 24, 60, this::onClose);

		switch (tab) {
			case PROGRESS -> initProgress();
			case CRAFT -> {
				searchBox(left, 46, pickWidth);
				pagers();
				flat("+ Add to list", left + 52, height - 24, 90, () -> {
					mod.want(selected, 1);
					tab = Tab.LIST;
					search = "";
					scroll = page = 0;
					rebuildWidgets();
				});
				updatePicker();
			}
			case LIST -> {
				searchBox(left, 46, pickWidth);
				pagers();
				updatePicker();
			}
			case ITEMS -> searchBox(left, 46, panelWidth);
			case COMMS -> flat("Reset timer", left, height - 24, 90, () -> {
				mod.state.commissionTimes.clear();
				mod.refresh();
			});
			default -> { }
		}
		refreshEntries();
	}

	// ---- widgets ----

	private Button button(List<Skin> group, String label, String icon, boolean chosen, int x, int y, int w, int h,
			Runnable action) {
		Button button = addRenderableWidget(Button.builder(Component.empty(), pressed -> action.run()).bounds(x, y, w, h).build());
		group.add(new Skin(button, label, icon, chosen));
		return button;
	}

	private void flat(String label, int x, int y, int w, Runnable action) {
		button(skins, label, null, false, x, y, w, 18, action);
	}

	private void remove(List<Skin> group) {
		group.forEach(skin -> removeWidget(skin.button()));
		group.clear();
	}

	private void pagers() {
		flat("<", left, height - 24, 22, () -> turn(-1));
		flat(">", left + 26, height - 24, 22, () -> turn(1));
	}

	private void searchBox(int x, int y, int w) {
		EditBox box = new EditBox(font, x, y, w, 18, Component.literal("Search"));
		box.setHint(Component.literal("Search..."));
		box.setValue(search);
		box.setResponder(text -> {
			search = text;
			scroll = page = 0;
			if (tab == Tab.CRAFT || tab == Tab.LIST) updatePicker();
		});
		addRenderableWidget(box);
	}

	private void initProgress() {
		State s = mod.state;
		stepper(50, () -> s.hotmTier = Math.max(1, s.hotmTier - 1), () -> s.hotmTier = Math.min(10, s.hotmTier + 1));
		stepper(74, () -> s.goalTier = Math.max(1, s.goalTier - 1), () -> s.goalTier = Math.min(10, s.goalTier + 1));
		numberBox(98, s.hotmXp, value -> s.hotmXp = value);
		numberBox(122, s.xpPerDay, value -> s.xpPerDay = Math.max(1, value));
		flat(confirmReset ? "Click again to clear" : "Clear scanned items", left, height - 24, 130, () -> {
			if (confirmReset) mod.reset();
			confirmReset = !confirmReset;
			rebuildWidgets();
		});
	}

	private void stepper(int y, Runnable down, Runnable up) {
		flat("-", left + 130, y, 20, () -> change(down));
		flat("+", left + 190, y, 20, () -> change(up));
	}

	private void change(Runnable edit) {
		edit.run();
		mod.refresh();
	}

	private void numberBox(int y, long value, Consumer<Long> save) {
		EditBox box = new EditBox(font, left + 130, y, 80, 18, Component.literal("Number"));
		box.setMaxLength(9);
		box.setValue(Long.toString(value));
		box.setResponder(text -> {
			if (text.matches("\\d+")) change(() -> save.accept(Long.parseLong(text)));
		});
		addRenderableWidget(box);
	}

	// ---- item picker ----

	private int rows() {
		return Math.max(1, (height - 96) / 20);
	}

	private List<String> matches() {
		String typed = search.toLowerCase(Locale.ROOT);
		// Craft lists things to build; the shopping list can also take any material.
		var ids = tab == Tab.CRAFT ? mod.data.targets().stream()
				: mod.data.items().keySet().stream().filter(id -> !id.equals("SKYBLOCK_COIN"))
						.sorted((a, b) -> mod.data.name(a).compareToIgnoreCase(mod.data.name(b)));
		return ids.filter(id -> mod.data.name(id).toLowerCase(Locale.ROOT).contains(typed)).toList();
	}

	private void turn(int by) {
		int last = Math.max(0, (matches().size() - 1) / rows());
		page = Math.max(0, Math.min(last, page + by));
		updatePicker();
	}

	private void updatePicker() {
		remove(pickSkins);
		List<String> found = matches();
		for (int i = 0; i < rows() && page * rows() + i < found.size(); i++) {
			String id = found.get(page * rows() + i);
			boolean chosen = tab == Tab.CRAFT && id.equals(selected);
			button(pickSkins, mod.data.name(id), id, chosen, left, 68 + i * 20, pickWidth, 19, () -> {
				if (tab == Tab.LIST) {
					mod.want(id, 1);
				} else {
					selected = id;
					open.clear();
					updatePicker();
				}
				scroll = 0;
				refreshEntries();
			});
		}
	}

	// ---- cards ----

	private int columnLeft() {
		return tab == Tab.CRAFT || tab == Tab.LIST ? left + pickWidth + 8 : left;
	}

	private int columnTop() {
		return switch (tab) {
			case CRAFT -> 72;
			case LIST -> 60;
			case ITEMS -> 68;
			default -> 46;
		};
	}

	private void refreshEntries() {
		entries = switch (tab) {
			case NEXT -> nextEntries();
			case CRAFT -> craftEntries();
			case LIST -> listEntries();
			case GEAR -> gearEntries();
			case PETS -> petEntries();
			default -> List.of();
		};
		scroll = Math.max(0, Math.min(scroll, entries.size() - 1));
		placeCards();
	}

	private List<Entry> craftEntries() {
		List<Planner.Step> steps = mod.plan(selected);
		List<Entry> now = new ArrayList<>();
		List<Entry> needed = new ArrayList<>();
		List<Entry> done = new ArrayList<>();
		// Each top-level ingredient and its sub-steps go together into one section.
		for (int i = 0; i < steps.size(); ) {
			Planner.Step top = steps.get(i);
			List<Entry> section = top.have() >= top.needed() ? done
					: top.canMake() >= top.needed() - top.have() ? now : needed;
			int hiddenBelow = Integer.MAX_VALUE;
			String[] path = new String[16];
			do {
				Planner.Step step = steps.get(i);
				path[step.depth()] = (step.depth() == 0 ? selected : path[step.depth() - 1]) + "/" + step.id();
				if (step.depth() <= hiddenBelow) {
					boolean parent = i + 1 < steps.size() && steps.get(i + 1).depth() > step.depth();
					boolean expanded = open.contains(path[step.depth()]);
					hiddenBelow = parent && !expanded ? step.depth() : Integer.MAX_VALUE;
					section.add(stepCard(step, parent ? path[step.depth()] : null, expanded));
				}
				i++;
			} while (i < steps.size() && steps.get(i).depth() > 0);
		}
		List<Entry> all = new ArrayList<>();
		addSection(all, "YOU CAN MAKE THESE NOW", ACCENT, now);
		addSection(all, "STILL MISSING", ORANGE, needed);
		addSection(all, "DONE", GREEN, done);
		Map<String, Long> raw = mod.stillToCollect(selected);
		if (!raw.isEmpty()) {
			all.add(Entry.heading("GO AND COLLECT", ORANGE));
			raw.forEach((id, n) -> all.add(new Entry(null, 0, null, id, mod.data.name(id), IronmineClient.number(n),
					"needed", ORANGE, 0)));
		}
		return all;
	}

	/** One thing to do now, and what comes after it, worked out from the shopping list. */
	private List<Entry> nextEntries() {
		List<Entry> all = new ArrayList<>();
		if (mod.state.shopping.isEmpty()) {
			all.add(Entry.heading("Your shopping list is empty.", TEXT));
			all.add(Entry.heading("Add something in the List tab.", MUTED));
			return all;
		}
		Map<String, Long> carried = mod.carried();
		Map<String, Long> forging = mod.forgeContents();

		// Take the first list item with something ready to start; otherwise the first that needs materials.
		String doing = null, gathering = null, waiting = null;
		for (var line : mod.state.shopping.entrySet()) {
			String id = line.getKey();
			long have = carried.getOrDefault(id, 0L);
			if (have >= line.getValue()) continue;
			if (have + forging.getOrDefault(id, 0L) >= line.getValue()) {
				if (waiting == null) waiting = id;
			} else if (!mod.next(id).isEmpty()) {
				doing = id;
				break;
			} else if (gathering == null) {
				gathering = id;
			}
		}

		String target = doing != null ? doing : gathering;
		if (target == null) {
			if (waiting != null) {
				all.add(Entry.heading("DO THIS NOW", ACCENT));
				all.add(nextCard(waiting, "Wait for your Forge", mod.data.name(waiting) + " is cooking", ORANGE));
			} else {
				all.add(Entry.heading("ALL DONE!", GREEN));
				all.add(Entry.heading("You have everything on your list.", MUTED));
			}
			return all;
		}

		all.add(Entry.heading("DO THIS NOW", ACCENT));
		if (doing != null) {
			List<Planner.Action> actions = mod.next(doing);
			all.add(actionCard(actions.get(0), ACCENT));
			if (actions.size() > 1) {
				all.add(Entry.heading("AFTER THAT", MUTED));
				all.add(actionCard(actions.get(1), MUTED));
			}
		} else {
			Planner.Recipe recipe = mod.data.items().get(target);
			// A plain material has no recipe: just say how many more to get.
			Map<String, Long> missing = recipe.inputs() == null
					? Map.of(target, mod.state.shopping.get(target) - carried.getOrDefault(target, 0L))
					: mod.stillToCollect(target);
			var get = missing.entrySet().stream().toList();
			for (int i = 0; i < Math.min(2, get.size()); i++) {
				if (i == 1) all.add(Entry.heading("AFTER THAT", MUTED));
				String id = get.get(i).getKey();
				all.add(nextCard(id, "Get " + IronmineClient.number(get.get(i).getValue()) + " x " + mod.data.name(id),
						"Go and collect it", i == 0 ? ORANGE : MUTED));
			}
		}
		all.add(Entry.heading("For: " + mod.data.name(target), MUTED));
		return all;
	}

	private Entry actionCard(Planner.Action action, int color) {
		boolean forge = action.seconds() > 0;
		String title = (forge ? "Forge " : "Craft ") + IronmineClient.number(action.count()) + " x " + mod.data.name(action.id());
		String status = forge ? "Put it in the Forge - " + IronmineClient.time(action.seconds()) + " each" : "Craft it now";
		return nextCard(action.id(), title, status, color);
	}

	private static Entry nextCard(String icon, String title, String status, int color) {
		return new Entry(null, 0, null, icon, title, "", status, color, 0);
	}

	private static void addSection(List<Entry> all, String title, int color, List<Entry> section) {
		if (section.isEmpty()) return;
		all.add(Entry.heading(title, color));
		all.addAll(section);
	}

	private Entry stepCard(Planner.Step step, String key, boolean expanded) {
		long missing = step.needed() - step.have();
		Planner.Recipe recipe = mod.data.items().get(step.id());
		boolean makeable = recipe != null && recipe.inputs() != null;
		boolean forge = makeable && recipe.seconds() > 0;
		String verb = forge ? "forge" : "craft";
		String time = forge ? " (" + IronmineClient.time(recipe.seconds()) + " each)" : "";

		String status;
		int color = ORANGE;
		if (missing == 0) {
			status = step.inForge() > 0 ? "In your Forge" : "You have it";
			color = GREEN;
		} else if (step.canMake() >= missing) {
			status = step.ready() ? "Ready to " + verb + time : "Make its parts, then " + verb + time;
			color = ACCENT;
		} else if (step.canMake() > 0) {
			status = "Can " + verb + " " + IronmineClient.number(step.canMake()) + " now" + time;
			color = ACCENT;
		} else if (makeable) {
			status = "Missing materials" + time;
		} else {
			status = "Collect " + IronmineClient.number(missing) + " more";
		}
		String arrow = key == null ? "" : expanded ? "\u25bc " : "\u25b6 ";
		return new Entry(key, step.depth(), null, step.id(), arrow + mod.data.name(step.id()),
				IronmineClient.number(step.have()) + " / " + IronmineClient.number(step.needed()), status, color,
				(double) step.have() / step.needed());
	}

	private List<Entry> listEntries() {
		List<Entry> all = new ArrayList<>();
		for (Planner.Wanted w : mod.shoppingList()) {
			String status = w.have() >= w.quantity() ? "Collected" : w.ready() ? "Ready to make"
					: "Missing " + w.missingKinds() + (w.missingKinds() == 1 ? " material" : " materials");
			int color = w.have() >= w.quantity() ? GREEN : w.ready() ? ACCENT : ORANGE;
			all.add(new Entry("list:" + w.id(), 0, null, w.id(), mod.data.name(w.id()), "x" + w.quantity(), status, color,
					Math.min(1.0, (double) w.have() / w.quantity())));
		}
		if (all.isEmpty()) {
			all.add(Entry.heading("Your list is empty", MUTED));
			all.add(Entry.heading("Click items on the left", MUTED));
		}
		return all;
	}

	private List<Entry> gearEntries() {
		List<Entry> all = new ArrayList<>();
		for (String line : mod.gear()) {
			boolean have = line.startsWith("[x]");
			String name = line.substring(4);
			String icon = name.startsWith("Golden") ? "GOLD_SPADE" : name.startsWith("Glacite") ? "GLACITE_CHESTPLATE"
					: name.startsWith("Mithril") ? "MITHRIL_DRILL_1" : name.startsWith("Titanium") ? "TITANIUM_DRILL_1"
					: name.startsWith("Sorrow") ? "SORROW_CHESTPLATE" : name.startsWith("Divan") ? "DIVAN_CHESTPLATE"
					: name.startsWith("Dwarven") ? "DWARVEN_HANDWARMERS" : "DIVAN_PENDANT";
			all.add(new Entry(null, 0, null, icon, name, "", have ? "Owned" : "Not yet", have ? GREEN : MUTED, 0));
		}
		return all;
	}

	private List<Entry> petEntries() {
		List<Entry> all = new ArrayList<>();
		all.add(Entry.heading("DRILLS", ACCENT));
		mod.state.drills.forEach((drill, parts) -> {
			String name = drill.split(" @ ")[0];
			String icon = mod.data.items().entrySet().stream().filter(e -> e.getValue().name().equals(name))
					.map(Map.Entry::getKey).findFirst().orElse("MITHRIL_DRILL_1");
			all.add(new Entry(null, 0, null, icon, drill, "", parts, ACCENT, 0));
		});
		if (mod.state.drills.isEmpty()) all.add(Entry.heading("Carry a drill so it can be read", MUTED));
		all.add(Entry.heading("PETS", ACCENT));
		mod.state.pets.values().stream().sorted()
				.forEach(pet -> all.add(new Entry(null, 0, null, null, pet, "", "Pet", MUTED, 0)));
		if (mod.state.pets.isEmpty()) all.add(Entry.heading("Open your Pets menu once", MUTED));
		return all;
	}

	/** Works out which cards fit and adds the buttons that go with them. */
	private void placeCards() {
		remove(cardSkins);
		shown.clear();
		shownY.clear();
		int x = columnLeft();
		int right = left + panelWidth;
		int y = columnTop();
		for (int i = scroll; i < entries.size(); i++) {
			Entry e = entries.get(i);
			if (y + e.height() > height - 28) break;
			shown.add(e);
			shownY.add(y);
			if (e.key() != null && e.key().startsWith("list:")) {
				String id = e.icon();
				int quantity = mod.state.shopping.getOrDefault(id, 0);
				small("x", right - 18, y + 6, () -> mod.want(id, -quantity));
				small("+", right - 36, y + 6, () -> mod.want(id, 1));
				small("-", right - 54, y + 6, () -> mod.want(id, -1));
			} else if (e.key() != null) {
				button(cardSkins, null, null, false, x + e.depth() * 10, y, right - x - e.depth() * 10, 28, () -> {
					if (!open.remove(e.key())) open.add(e.key());
					refreshEntries();
				});
			}
			y += e.height();
		}
	}

	private void small(String label, int x, int y, Runnable action) {
		button(cardSkins, label, null, false, x, y, 16, 16, () -> {
			action.run();
			refreshEntries();
		});
	}

	/** Keeps the numbers live while the menu is open. */
	@Override
	public void tick() {
		if (++age % 40 == 0) refreshEntries();
	}

	// ---- drawing ----

	private String fit(String text, int space) {
		if (font.width(text) <= space) return text;
		return font.plainSubstrByWidth(text, Math.max(0, space - font.width(".."))) + "..";
	}

	private static void rounded(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2, int color) {
		graphics.fill(x1 + 1, y1, x2 - 1, y2, color);
		graphics.fill(x1, y1 + 1, x1 + 1, y2 - 1, color);
		graphics.fill(x2 - 1, y1 + 1, x2, y2 - 1, color);
	}

	private void paint(GuiGraphicsExtractor graphics, Skin skin, int mouseX, int mouseY) {
		if (skin.label() == null) return; // a whole card: painted as a card
		Button b = skin.button();
		int x = b.getX(), y = b.getY(), w = b.getWidth(), h = b.getHeight();
		boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
		rounded(graphics, x, y, x + w, y + h, skin.selected() ? HOVER : hover ? 0xFF343C50 : CARD);
		if (skin.selected()) graphics.fill(x + 1, y + h - 2, x + w - 1, y + h, ACCENT);
		int color = skin.selected() || hover ? TEXT : MUTED;
		if (skin.icon() == null) {
			graphics.text(font, skin.label(), x + (w - font.width(skin.label())) / 2, y + (h - 8) / 2, color, true);
			return;
		}
		graphics.item(mod.icons.get(skin.icon()), x + 2, y + (h - 16) / 2);
		if (w > 40) graphics.text(font, fit(skin.label(), w - 23), x + 21, y + (h - 8) / 2, color, true);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		rounded(graphics, left - 6, 2, left + panelWidth + 6, height - 2, PANEL);
		super.extractRenderState(graphics, mouseX, mouseY, delta);

		graphics.text(font, "IRONMINE", left, 8, ACCENT, true);
		String forge = mod.forgeLive ? "Forge: live" : mod.state.sources.containsKey(State.FORGE) ? "Forge: last seen"
				: "Forge: not seen";
		graphics.text(font, forge, left + panelWidth - font.width(forge), 8, mod.forgeLive ? GREEN : MUTED, true);

		List<Skin> all = new ArrayList<>(skins);
		all.addAll(pickSkins);
		all.forEach(skin -> paint(graphics, skin, mouseX, mouseY));

		if (tab == Tab.PROGRESS) {
			drawProgress(graphics);
			return;
		}
		if (tab == Tab.COMMS) {
			drawCommissions(graphics);
			return;
		}
		if (tab == Tab.ITEMS) {
			drawItems(graphics, mouseX, mouseY);
			return;
		}

		int x = columnLeft();
		int right = left + panelWidth;
		if (tab == Tab.CRAFT) {
			graphics.item(mod.icons.get(selected), x, 46);
			Planner.Recipe recipe = mod.data.items().get(selected);
			graphics.text(font, fit(mod.data.name(selected), right - x - 22), x + 22, 46, TEXT, true);
			graphics.text(font, recipe.hotm() > 0 ? "Needs HotM " + recipe.hotm() : "No HotM needed", x + 22, 57, MUTED, true);
		} else if (tab == Tab.LIST) {
			graphics.text(font, "SHOPPING LIST", x, 47, TEXT, true);
		}
		for (int i = 0; i < shown.size(); i++) drawCard(graphics, shown.get(i), x, shownY.get(i), right, mouseX, mouseY);
		if (shown.size() < entries.size()) graphics.text(font, "scroll for more", right - 150, height - 18, MUTED, true);
		cardSkins.forEach(skin -> paint(graphics, skin, mouseX, mouseY));
	}

	private void drawCard(GuiGraphicsExtractor graphics, Entry e, int x, int y, int right, int mouseX, int mouseY) {
		if (e.name() == null) {
			graphics.text(font, e.heading(), x, y + 3, e.color(), true);
			return;
		}
		int cardLeft = x + e.depth() * 10;
		int bottom = y + 28;
		boolean list = e.key() != null && e.key().startsWith("list:");
		boolean hover = e.key() != null && !list && mouseX >= cardLeft && mouseX < right && mouseY >= y && mouseY < bottom;
		rounded(graphics, cardLeft, y, right, bottom, hover ? HOVER : CARD);
		graphics.fill(cardLeft, y + 2, cardLeft + 2, bottom - 2, e.color());
		int textLeft = cardLeft + 8;
		if (e.icon() != null) {
			graphics.item(mod.icons.get(e.icon()), cardLeft + 6, y + 6);
			textLeft = cardLeft + 27;
		}
		int end = right - (list ? 58 : 5);
		int countWidth = font.width(e.count());
		graphics.text(font, fit(e.name(), end - textLeft - countWidth - 5), textLeft, y + 5, TEXT, true);
		graphics.text(font, e.count(), end - countWidth, y + 5, e.color(), true);
		graphics.text(font, fit(e.status(), end - textLeft), textLeft, y + 16, e.color(), true);
		if (e.fraction() > 0) {
			graphics.fill(cardLeft + 2, bottom - 2, cardLeft + 2 + (int) ((right - cardLeft - 4) * e.fraction()), bottom, e.color());
		}
	}

	private void drawCommissions(GuiGraphicsExtractor graphics) {
		State s = mod.state;
		long average = s.averageCommissionTime();
		String perHour = average == 0 ? "-" : String.format(Locale.ROOT, "%.1f", 3_600_000.0 / average);
		String each = average == 0 ? "-" : duration(average);
		int timed = s.commissionTimes.size();
		String since = timed == 0 ? "-" : duration(System.currentTimeMillis() - s.commissionTimes.get(timed - 1)) + " ago";

		int half = (panelWidth - 6) / 2;
		stat(graphics, left, 48, half, "COMMISSIONS AN HOUR", perHour, ACCENT);
		stat(graphics, left + half + 6, 48, half, "AVERAGE TIME EACH", each, GREEN);
		stat(graphics, left, 94, half, "DONE TODAY", Integer.toString(s.commissionsToday), ORANGE);
		stat(graphics, left + half + 6, 94, half, "LAST ONE", since, TEXT);
		graphics.text(font, fit(average == 0 ? "Finish two commissions to see your rate."
				: "Breaks over 10 minutes are not counted.", panelWidth), left, 142, MUTED, true);
	}

	private void stat(GuiGraphicsExtractor graphics, int x, int y, int w, String title, String value, int color) {
		rounded(graphics, x, y, x + w, y + 40, CARD);
		graphics.fill(x, y + 2, x + 2, y + 38, color);
		graphics.text(font, fit(title, w - 12), x + 8, y + 7, MUTED, true);
		graphics.text(font, value, x + 8, y + 23, color, true);
	}

	private static String duration(long millis) {
		long seconds = millis / 1000;
		if (seconds < 60) return seconds + "s";
		if (seconds < 3600) return seconds / 60 + "m " + seconds % 60 + "s";
		return seconds / 3600 + "h " + seconds % 3600 / 60 + "m";
	}

	private void drawItems(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		String typed = search.toLowerCase(Locale.ROOT);
		List<Map.Entry<String, Long>> items = mod.state.totals().entrySet().stream()
				.filter(e -> e.getValue() > 0 && mod.data.name(e.getKey()).toLowerCase(Locale.ROOT).replace('_', ' ').contains(typed))
				.sorted((a, b) -> mod.data.name(a.getKey()).compareToIgnoreCase(mod.data.name(b.getKey())))
				.toList();
		if (items.isEmpty()) {
			graphics.text(font, "Nothing yet. Open your backpacks and sacks.", left, 72, MUTED, true);
			return;
		}
		int columns = Math.max(1, panelWidth / 40);
		int lines = Math.max(1, (height - 96) / 34);
		int lastRow = Math.max(0, (items.size() - 1) / columns - lines + 1);
		scroll = Math.max(0, Math.min(scroll, lastRow));
		String tooltip = null;
		for (int i = scroll * columns; i < items.size() && i < (scroll + lines) * columns; i++) {
			int x = left + (i % columns) * 40;
			int y = 70 + (i / columns - scroll) * 34;
			boolean hover = mouseX >= x && mouseX < x + 38 && mouseY >= y && mouseY < y + 32;
			rounded(graphics, x, y, x + 38, y + 32, hover ? HOVER : CARD);
			graphics.item(mod.icons.get(items.get(i).getKey()), x + 11, y + 3);
			String count = shortNumber(items.get(i).getValue());
			graphics.text(font, count, x + 19 - font.width(count) / 2, y + 21, TEXT, true);
			if (hover) tooltip = mod.data.name(items.get(i).getKey()) + "  x" + IronmineClient.number(items.get(i).getValue());
		}
		if (lastRow > 0) graphics.text(font, "scroll for more", left, height - 18, MUTED, true);
		if (tooltip != null) {
			int w = font.width(tooltip) + 8;
			int x = Math.max(left, Math.min(mouseX + 8, left + panelWidth - w));
			rounded(graphics, x, mouseY - 16, x + w, mouseY - 2, 0xFF000000);
			graphics.text(font, tooltip, x + 4, mouseY - 13, TEXT, true);
		}
	}

	private static String shortNumber(long n) {
		if (n >= 1_000_000) return String.format(Locale.ROOT, "%.1fm", n / 1_000_000.0);
		if (n >= 10_000) return n / 1000 + "k";
		return Long.toString(n);
	}

	private void drawProgress(GuiGraphicsExtractor graphics) {
		State s = mod.state;
		graphics.text(font, "Your HotM tier", left, 55, TEXT, true);
		graphics.text(font, Integer.toString(s.hotmTier), left + 167, 55, ACCENT, true);
		graphics.text(font, "Goal tier", left, 79, TEXT, true);
		graphics.text(font, Integer.toString(s.goalTier), left + 167, 79, ACCENT, true);
		graphics.text(font, "XP into this tier", left, 103, TEXT, true);
		graphics.text(font, "XP you earn a day", left, 127, TEXT, true);
		rounded(graphics, left, 150, left + panelWidth, 160, CARD);
		rounded(graphics, left, 150, left + Math.max(2, (int) (panelWidth * mod.fraction())), 160, GREEN);
		graphics.text(font, mod.progress(), left, 167, TEXT, true);
		graphics.text(font, "Commissions today: " + s.commissionsToday, left, 181, MUTED, true);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		int step = (int) Math.signum(scrollY);
		if ((tab == Tab.CRAFT || tab == Tab.LIST) && mouseX < left + pickWidth + 4) {
			turn(-step);
		} else if (tab == Tab.ITEMS) {
			scroll = Math.max(0, scroll - step);
		} else {
			int next = Math.max(0, Math.min(entries.size() - 1, scroll - step));
			if (next != scroll) {
				scroll = next;
				placeCards();
			}
		}
		return true;
	}
}
