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

/** The mod's menu: five tabs, so nothing needs a command. */
public class IronScreen extends Screen {
	private enum Tab { PROGRESS("Progress"), CRAFT("Craft"), GEAR("Gear"), ITEMS("Items"), PETS("Pets/Drills");
		final String label;
		Tab(String label) { this.label = label; }
	}

	private static final int WHITE = 0xFFFFFFFF;
	private static final int GREY = 0xFFAAAAAA;
	private static final int GREEN = 0xFF55FF55;
	private static final int GOLD = 0xFFFFAA00;
	private static final int AQUA = 0xFF55FFFF;

	// Remembered while the game is running, so the menu reopens where you left it.
	private static Tab tab = Tab.PROGRESS;
	private static String selected = "MITHRIL_DRILL_1";
	private static String search = "";

	/** One thing in the craft list: a heading when {@code name} is null, otherwise a card. */
	private record Entry(String key, int depth, String heading, String name, String count, String status,
			int color, double fraction) {
		static Entry heading(String text, int color) {
			return new Entry(null, 0, text, null, "", "", color, 0);
		}

		int height() {
			return name == null ? 14 : 30;
		}
	}

	private static final Set<String> open = new HashSet<>();
	private static boolean shoppingList;

	private final List<Button> entryButtons = new ArrayList<>();
	private final List<Entry> shown = new ArrayList<>();
	private final List<Integer> shownY = new ArrayList<>();
	private List<Entry> entries = List.of();
	private int listWidth, craftScroll, partsReady, partsTotal;

	private final IronmineClient mod;
	private final List<Button> recipeButtons = new ArrayList<>();
	private int left, panelWidth, scroll, page;
	private boolean confirmReset;

	IronScreen(IronmineClient mod) {
		super(Component.literal("Ironmine"));
		this.mod = mod;
	}

	@Override
	protected void init() {
		panelWidth = Math.min(width - 16, 460);
		left = (width - panelWidth) / 2;
		recipeButtons.clear();
		entryButtons.clear();
		shown.clear();
		shownY.clear();
		listWidth = Math.min(140, panelWidth * 2 / 5);

		int tabWidth = panelWidth / Tab.values().length;
		for (Tab t : Tab.values()) {
			Button b = button(t.label, left + t.ordinal() * tabWidth, 18, tabWidth - 2, x -> {
				tab = t;
				search = "";
				scroll = page = 0;
				confirmReset = false;
				rebuildWidgets();
			});
			b.active = t != tab;
		}

		int bottom = height - 24;
		button("Done", left + panelWidth - 70, bottom, 70, b -> onClose());

		switch (tab) {
			case PROGRESS -> initProgress();
			case CRAFT -> initCraft();
			case ITEMS -> searchBox(left, 42, panelWidth);
			default -> { }
		}
	}

	private Button button(String label, int x, int y, int w, Consumer<Button> action) {
		return addRenderableWidget(Button.builder(Component.literal(label), action::accept).bounds(x, y, w, 20).build());
	}

	private void initProgress() {
		State s = mod.state;
		stepper(46, () -> s.hotmTier = Math.max(1, s.hotmTier - 1), () -> s.hotmTier = Math.min(10, s.hotmTier + 1));
		stepper(70, () -> s.goalTier = Math.max(1, s.goalTier - 1), () -> s.goalTier = Math.min(10, s.goalTier + 1));
		numberBox(94, s.hotmXp, value -> s.hotmXp = value);
		numberBox(118, s.xpPerDay, value -> s.xpPerDay = Math.max(1, value));
		button(confirmReset ? "Click again to clear" : "Clear scanned items", left + 96, height - 24, 130, b -> {
			if (confirmReset) mod.reset();
			confirmReset = !confirmReset;
			rebuildWidgets();
		});
	}

	private void stepper(int y, Runnable down, Runnable up) {
		button("-", left + 130, y, 20, b -> change(down));
		button("+", left + 190, y, 20, b -> change(up));
	}

	private void change(Runnable edit) {
		edit.run();
		mod.refresh();
	}

	private void numberBox(int y, long value, Consumer<Long> save) {
		EditBox box = new EditBox(font, left + 130, y, 80, 20, Component.literal("Number"));
		box.setMaxLength(9);
		box.setValue(Long.toString(value));
		box.setResponder(text -> {
			if (text.matches("\\d+")) change(() -> save.accept(Long.parseLong(text)));
		});
		addRenderableWidget(box);
	}

	private void searchBox(int x, int y, int w) {
		EditBox box = new EditBox(font, x, y, w, 18, Component.literal("Search"));
		box.setHint(Component.literal("Search..."));
		box.setValue(search);
		box.setResponder(text -> {
			search = text;
			scroll = page = 0;
			updateRecipeButtons();
		});
		addRenderableWidget(box);
	}

	private void initCraft() {
		searchBox(left, 42, listWidth);
		button("<", left, height - 24, 20, b -> turn(-1));
		button(">", left + 24, height - 24, 20, b -> turn(1));
		int x = left + listWidth + 8;
		int half = (left + panelWidth - x) / 2;
		Button steps = button("How to make it", x, 62, half - 2, b -> showList(false));
		Button list = button("Shopping list", x + half, 62, half, b -> showList(true));
		steps.active = shoppingList;
		list.active = !shoppingList;
		updateRecipeButtons();
		updateEntries();
	}

	private int rows() {
		return Math.max(1, (height - 92) / 21);
	}

	private void turn(int by) {
		int last = Math.max(0, (matches().size() - 1) / rows());
		page = Math.max(0, Math.min(last, page + by));
		updateRecipeButtons();
	}

	private List<String> matches() {
		String typed = search.toLowerCase(Locale.ROOT);
		return mod.data.targets().stream().filter(id -> mod.data.name(id).toLowerCase(Locale.ROOT).contains(typed)).toList();
	}

	/** Replaces the list buttons with the current page of matches. */
	private void updateRecipeButtons() {
		recipeButtons.forEach(this::removeWidget);
		recipeButtons.clear();
		List<String> found = matches();
		int rows = rows();
		for (int i = 0; i < rows && page * rows + i < found.size(); i++) {
			String id = found.get(page * rows + i);
			recipeButtons.add(button(mod.data.name(id), left, 64 + i * 21, listWidth, b -> {
				selected = id;
				craftScroll = 0;
				open.clear();
				updateRecipeButtons();
				updateEntries();
			}));
			recipeButtons.get(recipeButtons.size() - 1).active = !id.equals(selected);
		}
	}

	private void showList(boolean list) {
		shoppingList = list;
		craftScroll = 0;
		rebuildWidgets();
	}

	/** Rebuilds the cards for the selected item. */
	private void updateEntries() {
		List<Planner.Step> steps = mod.plan(selected);
		List<Entry> now = new ArrayList<>();
		List<Entry> needed = new ArrayList<>();
		List<Entry> done = new ArrayList<>();
		partsReady = partsTotal = 0;

		// Each top-level ingredient and its sub-steps go together into one section.
		for (int i = 0; i < steps.size(); ) {
			Planner.Step top = steps.get(i);
			boolean have = top.have() >= top.needed();
			List<Entry> section = have ? done : top.canMake() >= top.needed() - top.have() ? now : needed;
			partsTotal++;
			if (have) partsReady++;
			int hiddenBelow = Integer.MAX_VALUE;
			String[] path = new String[16];
			do {
				Planner.Step step = steps.get(i);
				path[step.depth()] = (step.depth() == 0 ? selected : path[step.depth() - 1]) + "/" + step.id();
				if (step.depth() <= hiddenBelow) {
					boolean parent = i + 1 < steps.size() && steps.get(i + 1).depth() > step.depth();
					boolean expanded = open.contains(path[step.depth()]);
					hiddenBelow = parent && !expanded ? step.depth() : Integer.MAX_VALUE;
					section.add(card(step, parent ? path[step.depth()] : null, expanded));
				}
				i++;
			} while (i < steps.size() && steps.get(i).depth() > 0);
		}

		List<Entry> all = new ArrayList<>();
		if (shoppingList) {
			Map<String, Long> raw = mod.stillToCollect(selected);
			all.add(Entry.heading(raw.isEmpty() ? "Nothing left to collect!" : "GO AND COLLECT", raw.isEmpty() ? GREEN : GOLD));
			Map<String, Long> owned = mod.state.totals();
			raw.forEach((id, n) -> all.add(new Entry(null, 0, null, mod.data.name(id), IronmineClient.number(n),
					owned.getOrDefault(id, 0L) > 0 ? "more needed" : "needed", GOLD, 0)));
		} else {
			addSection(all, "YOU CAN MAKE THESE NOW", AQUA, now);
			addSection(all, "STILL MISSING", GOLD, needed);
			addSection(all, "DONE", GREEN, done);
		}
		entries = all;
		craftScroll = Math.max(0, Math.min(craftScroll, entries.size() - 1));
		placeEntries();
	}

	private static void addSection(List<Entry> all, String title, int color, List<Entry> section) {
		if (section.isEmpty()) return;
		all.add(Entry.heading(title, color));
		all.addAll(section);
	}

	/** Turns a crafting step into a card with a plain-English status. */
	private Entry card(Planner.Step step, String key, boolean expanded) {
		long left = step.needed() - step.have();
		Planner.Recipe recipe = mod.data.items().get(step.id());
		boolean makeable = recipe != null && recipe.inputs() != null;
		boolean forge = makeable && recipe.seconds() > 0;
		String verb = forge ? "forge" : "craft";
		String time = forge ? " (" + IronmineClient.time(recipe.seconds()) + " each)" : "";

		String status;
		int color = GOLD;
		if (left == 0) {
			status = step.inForge() > 0 ? "In your Forge" : "You have it";
			color = GREEN;
		} else if (step.canMake() >= left) {
			status = step.ready() ? "Ready to " + verb + time : "Make its parts, then " + verb + time;
			color = AQUA;
		} else if (step.canMake() > 0) {
			status = "Can " + verb + " " + IronmineClient.number(step.canMake()) + " now" + time;
			color = AQUA;
		} else if (makeable) {
			status = "Missing materials" + time;
		} else {
			status = "Collect " + IronmineClient.number(left) + " more";
		}

		String arrow = key == null ? "" : expanded ? "\u25bc " : "\u25b6 ";
		return new Entry(key, step.depth(), null, arrow + mod.data.name(step.id()),
				IronmineClient.number(step.have()) + " / " + IronmineClient.number(step.needed()), status, color,
				(double) step.have() / step.needed());
	}

	/** Works out which cards fit on screen and puts an invisible click target under the openable ones. */
	private void placeEntries() {
		entryButtons.forEach(this::removeWidget);
		entryButtons.clear();
		shown.clear();
		shownY.clear();
		int x = left + listWidth + 8;
		int y = 86;
		for (int i = craftScroll; i < entries.size(); i++) {
			Entry e = entries.get(i);
			if (y + e.height() > height - 27) break;
			shown.add(e);
			shownY.add(y);
			if (e.key() != null) {
				int indent = e.depth() * 10;
				Button b = Button.builder(Component.literal(e.name()), pressed -> {
					if (!open.remove(e.key())) open.add(e.key());
					updateEntries();
				}).bounds(x + indent, y, left + panelWidth - x - indent, e.height() - 2).build();
				entryButtons.add(addRenderableWidget(b));
			}
			y += e.height();
		}
	}

	private String fit(String text, int space) {
		return font.width(text) <= space ? text : font.plainSubstrByWidth(text, space - font.width("..")) + "..";
	}

	private void drawCraft(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		int x = left + listWidth + 8;
		int right = left + panelWidth;
		Planner.Recipe recipe = mod.data.items().get(selected);
		graphics.text(font, fit(mod.data.name(selected), right - x), x, 40, GOLD, true);
		String summary = partsReady + " of " + partsTotal + " parts done";
		if (recipe.hotm() > 0) summary += "  -  needs HotM " + recipe.hotm();
		graphics.text(font, fit(summary, right - x), x, 50, GREY, true);
		graphics.fill(x, 59, right, 61, 0xFF333333);
		if (partsTotal > 0) graphics.fill(x, 59, x + (right - x) * partsReady / partsTotal, 61, GREEN);

		for (int i = 0; i < shown.size(); i++) {
			Entry e = shown.get(i);
			int y = shownY.get(i);
			if (e.name() == null) {
				graphics.text(font, e.heading(), x, y + 3, e.color(), true);
				continue;
			}
			int cardLeft = x + e.depth() * 10;
			int bottom = y + e.height() - 2;
			boolean hover = e.key() != null && mouseX >= cardLeft && mouseX < right && mouseY >= y && mouseY < bottom;
			// Drawn over the button, so the card is what you see and the whole card is clickable.
			graphics.fill(cardLeft, y, right, bottom, hover ? 0xFF3A3A48 : 0xFF23232C);
			graphics.fill(cardLeft, y, cardLeft + 3, bottom, e.color());
			int countWidth = font.width(e.count());
			graphics.text(font, fit(e.name(), right - cardLeft - countWidth - 16), cardLeft + 8, y + 4, WHITE, true);
			graphics.text(font, e.count(), right - countWidth - 5, y + 4, e.color(), true);
			graphics.text(font, fit(e.status(), right - cardLeft - 12), cardLeft + 8, y + 15, e.color(), true);
			if (e.fraction() > 0) {
				graphics.fill(cardLeft + 3, bottom - 2, cardLeft + 3 + (int) ((right - cardLeft - 3) * e.fraction()), bottom, e.color());
			}
		}
		if (shown.size() < entries.size()) graphics.text(font, "scroll for more", right - 80, 7, GREY, true);
		if (!mod.state.sources.containsKey(State.FORGE)) {
			graphics.text(font, fit("Open The Forge once", panelWidth - 130), left + 50, height - 18, GREY, true);
		}
	}

	/** Lines of the scrollable area on the current tab. */
	private List<String> content() {
		return switch (tab) {
			case CRAFT -> List.of();
			case GEAR -> mod.gear();
			case ITEMS -> mod.state.totals().entrySet().stream()
					.filter(e -> mod.data.name(e.getKey()).toLowerCase(Locale.ROOT).replace('_', ' ')
							.contains(search.toLowerCase(Locale.ROOT)))
					.sorted((a, b) -> mod.data.name(a.getKey()).compareToIgnoreCase(mod.data.name(b.getKey())))
					.map(e -> String.format(Locale.ROOT, "%,d x %s", e.getValue(), mod.data.name(e.getKey())))
					.toList();
			case PETS -> petsAndDrills();
			case PROGRESS -> List.of();
		};
	}

	private List<String> petsAndDrills() {
		List<String> lines = new ArrayList<>();
		lines.add("Drills and their parts");
		mod.state.drills.forEach((drill, parts) -> {
			lines.add("  " + drill);
			lines.add("    " + parts);
		});
		if (mod.state.drills.isEmpty()) lines.add("  Carry a drill so it can be read.");
		lines.add("");
		lines.add("Pets");
		mod.state.pets.values().stream().sorted().forEach(pet -> lines.add("  " + pet));
		if (mod.state.pets.isEmpty()) lines.add("  Open your Pets menu so they can be read.");
		return lines;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		graphics.fill(left - 6, 2, left + panelWidth + 6, height - 1, 0xF0121218);
		graphics.fill(left - 6, 2, left + panelWidth + 6, 4, GOLD);
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.text(font, "Ironmine - mining tracker", left, 7, GOLD, true);

		if (tab == Tab.PROGRESS) {
			drawProgress(graphics);
			return;
		}

		if (tab == Tab.CRAFT) {
			drawCraft(graphics, mouseX, mouseY);
			return;
		}

		int x = left;
		int top = tab == Tab.ITEMS ? 66 : 46;
		List<String> lines = new ArrayList<>();
		// Wrap long lines by characters so nothing runs off the panel.
		int chars = Math.max(20, (left + panelWidth - x) / 6);
		for (String line : content()) {
			while (line.length() > chars) {
				lines.add(line.substring(0, chars));
				line = "    " + line.substring(chars);
			}
			lines.add(line);
		}
		if (lines.isEmpty()) lines.add("Nothing yet. Open your inventory, Ender Chest and backpacks.");

		int visible = Math.max(1, (height - 30 - top) / 11);
		scroll = Math.max(0, Math.min(scroll, lines.size() - visible));
		for (int i = 0; i < visible && scroll + i < lines.size(); i++) {
			String line = lines.get(scroll + i);
			if ((scroll + i) % 2 == 0) graphics.fill(x - 2, top + i * 11 - 1, left + panelWidth, top + i * 11 + 10, 0xFF1C1C24);
			graphics.text(font, line, x, top + i * 11, line.startsWith("[x]") || line.endsWith("\u2714") ? GREEN : WHITE, true);
		}
		if (lines.size() > visible) {
			graphics.text(font, "scroll", left + panelWidth - 32, 7, GREY, true);
		}
	}

	private void drawProgress(GuiGraphicsExtractor graphics) {
		State s = mod.state;
		graphics.text(font, "Your HotM tier", left, 52, WHITE, true);
		graphics.text(font, Integer.toString(s.hotmTier), left + 167, 52, GOLD, true);
		graphics.text(font, "Goal tier", left, 76, WHITE, true);
		graphics.text(font, Integer.toString(s.goalTier), left + 167, 76, GOLD, true);
		graphics.text(font, "XP into this tier", left, 100, WHITE, true);
		graphics.text(font, "XP you earn a day", left, 124, WHITE, true);

		graphics.fill(left, 144, left + panelWidth, 154, 0xFF333333);
		graphics.fill(left, 144, left + (int) (panelWidth * mod.fraction()), 154, 0xFF33AA33);
		graphics.text(font, mod.progress(), left, 160, WHITE, true);
		graphics.text(font, "Commissions today: " + s.commissionsToday, left, 174, GREY, true);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (tab == Tab.CRAFT && mouseX < left + listWidth + 4) {
			turn(scrollY > 0 ? -1 : 1);
		} else if (tab == Tab.CRAFT) {
			int next = Math.max(0, Math.min(entries.size() - 1, craftScroll - (int) Math.signum(scrollY)));
			if (next != craftScroll) {
				craftScroll = next;
				placeEntries();
			}
		} else {
			scroll = Math.max(0, scroll - (int) Math.signum(scrollY) * 3);
		}
		return true;
	}
}
