package dev.ironmine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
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

	// Remembered while the game is running, so the menu reopens where you left it.
	private static Tab tab = Tab.PROGRESS;
	private static String selected = "MITHRIL_DRILL_1";
	private static String search = "";

	/** One row of the Craft tab. {@code key} is set when clicking it opens or closes something. */
	private record Entry(String key, int depth, String label, ChatFormatting color, String note) {}

	private static final Set<String> open = new HashSet<>();

	private final List<Button> entryButtons = new ArrayList<>();
	private final List<Entry> shown = new ArrayList<>();
	private final List<Integer> shownY = new ArrayList<>();
	private List<Entry> entries = List.of();
	private int listWidth, craftScroll;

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
		panelWidth = Math.min(width - 16, 420);
		left = (width - panelWidth) / 2;
		recipeButtons.clear();
		entryButtons.clear();
		shown.clear();
		shownY.clear();
		listWidth = Math.min(150, panelWidth * 2 / 5);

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
		button("Close all", left + 50, height - 24, 70, b -> {
			open.clear();
			craftScroll = 0;
			updateEntries();
		});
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
				updateEntries();
			}));
		}
	}

	/** Rebuilds the organised list for the selected item. */
	private void updateEntries() {
		List<Planner.Step> steps = mod.plan(selected);
		List<Entry> ready = new ArrayList<>();
		List<Entry> needed = new ArrayList<>();
		List<Entry> done = new ArrayList<>();

		// Each top-level ingredient and its sub-steps go together into one section.
		for (int i = 0; i < steps.size(); ) {
			Planner.Step top = steps.get(i);
			List<Entry> section = top.have() >= top.needed() ? done : top.canMake() >= top.needed() - top.have() ? ready : needed;
			int hiddenBelow = Integer.MAX_VALUE;
			String[] path = new String[16];
			do {
				Planner.Step step = steps.get(i);
				path[step.depth()] = (step.depth() == 0 ? selected : path[step.depth() - 1]) + "/" + step.id();
				if (step.depth() <= hiddenBelow) {
					boolean parent = i + 1 < steps.size() && steps.get(i + 1).depth() > step.depth();
					boolean expanded = open.contains(path[step.depth()]);
					hiddenBelow = parent && !expanded ? step.depth() : Integer.MAX_VALUE;
					section.add(entry(step, parent ? path[step.depth()] : null, expanded));
				}
				i++;
			} while (i < steps.size() && steps.get(i).depth() > 0);
		}

		List<Entry> all = new ArrayList<>();
		addSection(all, "Ready to make", ChatFormatting.AQUA, ready);
		addSection(all, "Still needed", ChatFormatting.GOLD, needed);
		addSection(all, "Got it", ChatFormatting.GREEN, done);

		Map<String, Long> raw = mod.stillToCollect(selected);
		if (!raw.isEmpty()) {
			boolean expanded = open.contains("raw");
			all.add(new Entry("raw", 0, (expanded ? "[-] " : "[+] ") + "Raw materials to collect (" + raw.size() + ")",
					ChatFormatting.YELLOW, ""));
			if (expanded) {
				raw.forEach((id, n) -> all.add(new Entry(null, 1,
						IronmineClient.number(n) + " x " + mod.data.name(id), ChatFormatting.WHITE, "")));
			}
		}
		entries = all;
		craftScroll = Math.max(0, Math.min(craftScroll, entries.size() - 1));
		placeEntries();
	}

	private static void addSection(List<Entry> all, String title, ChatFormatting color, List<Entry> section) {
		if (section.isEmpty()) return;
		all.add(new Entry(null, -1, title, color, ""));
		all.addAll(section);
	}

	private Entry entry(Planner.Step step, String key, boolean expanded) {
		String arrow = key == null ? "" : expanded ? "[-] " : "[+] ";
		String label = arrow + mod.data.name(step.id()) + "  " + IronmineClient.number(step.have()) + "/"
				+ IronmineClient.number(step.needed());
		ChatFormatting color = step.have() >= step.needed() ? ChatFormatting.GREEN : ChatFormatting.WHITE;
		return new Entry(key, step.depth(), label, color, note(step));
	}

	/** What the owned materials are worth as this item, and how long it takes. */
	private String note(Planner.Step step) {
		String forging = step.inForge() > 0 ? IronmineClient.number(step.inForge()) + " in Forge" : "";
		if (step.have() >= step.needed()) return forging;
		Planner.Recipe recipe = mod.data.items().get(step.id());
		if (recipe == null || recipe.inputs() == null) return forging;

		String time = recipe.seconds() > 0 ? "forge " + IronmineClient.time(recipe.seconds()) + " each" : "";
		String text;
		if (step.canMake() > 0) {
			String verb = !step.ready() ? "Mats for " : recipe.seconds() > 0 ? "Can forge " : "Can craft ";
			text = verb + IronmineClient.number(step.canMake()) + (time.isEmpty() ? "" : ", " + time);
		} else {
			text = time.isEmpty() ? "" : "F" + time.substring(1);
		}
		return forging.isEmpty() ? text : forging + (text.isEmpty() ? "" : ", " + text);
	}

	/** Puts buttons on the rows that are on screen. */
	private void placeEntries() {
		entryButtons.forEach(this::removeWidget);
		entryButtons.clear();
		shown.clear();
		shownY.clear();
		int x = left + listWidth + 8;
		int y = 56;
		for (int i = craftScroll; i < entries.size(); i++) {
			Entry e = entries.get(i);
			int rowHeight = e.note().isEmpty() ? 15 : 26;
			if (y + rowHeight > height - 27) break;
			shown.add(e);
			shownY.add(y);
			if (e.key() != null) {
				int indent = Math.max(0, e.depth()) * 8;
				Button b = Button.builder(Component.literal(e.label()).withStyle(e.color()), pressed -> {
					if (!open.remove(e.key())) open.add(e.key());
					updateEntries();
				}).bounds(x + indent, y, left + panelWidth - x - indent, 14).build();
				entryButtons.add(addRenderableWidget(b));
			}
			y += rowHeight;
		}
	}

	private void drawCraft(GuiGraphicsExtractor graphics) {
		int x = left + listWidth + 8;
		Planner.Recipe recipe = mod.data.items().get(selected);
		String title = mod.data.name(selected) + (recipe.hotm() > 0 ? " (HotM " + recipe.hotm() + ")" : "");
		graphics.text(font, title, x, 40, GOLD, true);
		for (int i = 0; i < shown.size(); i++) {
			Entry e = shown.get(i);
			int indent = Math.max(0, e.depth()) * 8;
			int y = shownY.get(i);
			if (e.key() == null) {
				graphics.text(font, Component.literal(e.label()).withStyle(e.color()), x + indent, y + 3, WHITE, true);
			}
			if (!e.note().isEmpty()) graphics.text(font, e.note(), x + indent + 4, y + 16, GREY, true);
		}
		if (!mod.state.sources.containsKey(State.FORGE)) {
			graphics.text(font, "Forge not checked yet", left + 126, height - 18, GREY, true);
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
		graphics.fill(left - 6, 2, left + panelWidth + 6, height - 1, 0xC0101010);
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		graphics.text(font, "Ironmine - mining tracker", left, 7, GOLD, true);

		if (tab == Tab.PROGRESS) {
			drawProgress(graphics);
			return;
		}

		if (tab == Tab.CRAFT) {
			drawCraft(graphics);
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
