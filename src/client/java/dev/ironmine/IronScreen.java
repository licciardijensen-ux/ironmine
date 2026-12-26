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

/** The mod's menu. Vanilla buttons and boxes take the input and are painted over in the mod's own style. */
public class IronScreen extends Screen {
	private enum Tab {
		NEXT("Next", "DRILL_ENGINE"), CRAFT("Craft", "MITHRIL_DRILL_1"), LIST("List", "REFINED_MITHRIL"),
		PROGRESS("HotM", "MITHRIL_ORE"), COMMS("Comms", "DIVAN_PENDANT"), GEAR("Gear", "DIVAN_CHESTPLATE"),
		ITEMS("Items", "ENCHANTED_COAL"), PETS("Pets", "GOBLIN_OMELETTE"),
		AWARDS("Milestones", "DIVAN_HELMET"), SETTINGS("Settings", "FUEL_TANK");

		final String label, icon;

		Tab(String label, String icon) {
			this.label = label;
			this.icon = icon;
		}
	}

	private enum Style { BUTTON, NAV, SWITCH }

	/** A button and how to paint it. */
	private record Skin(Button button, String label, String icon, boolean selected, Style style) {}

	/** A card in a scrolling column, or a heading when {@code name} is null. {@code key} makes it clickable. */
	private record Entry(String key, int depth, String heading, String icon, String name, String count, String status,
			int color, double fraction) {
		static Entry heading(String text, int color) {
			return new Entry(null, 0, text, null, null, "", "", color, 0);
		}

		int height() {
			return name == null ? 14 : "hero".equals(key) ? 50 : 30;
		}
	}

	private static final int TEXT = 0xFFF4F1E8;
	private static final int MUTED = 0xFF8E8A99;
	private static final int CARD = 0xFF1C1C26;
	private static final int CARD_TOP = 0xFF242430;
	private static final int HOVER = 0xFF302E3B;
	private static final int GOLD = 0xFFE8C26A;
	private static final int GOLD_DIM = 0xFF6E5830;
	private static final int ACCENT = 0xFF6CC4E8;
	private static final int GREEN = 0xFF5FD39B;
	private static final int ORANGE = 0xFFF0A35E;

	// Remembered while the game is running, so the menu reopens where you left it.
	private static Tab tab = Tab.NEXT;
	private static String selected = "MITHRIL_DRILL_1";
	private static String search = "";
	private static final Set<String> open = new HashSet<>();

	private final IronmineClient mod;
	private final List<Skin> skins = new ArrayList<>();
	private final List<Skin> pickSkins = new ArrayList<>();
	private final List<Skin> cardSkins = new ArrayList<>();
	private final List<EditBox> boxes = new ArrayList<>();
	private final List<Entry> shown = new ArrayList<>();
	private final List<Integer> shownY = new ArrayList<>();
	private List<Entry> entries = List.of();
	/** Panel position and size, sidebar width, then the content area inside it. */
	private int px, py, pw, ph, side, left, panelWidth, y0, bottom, pickWidth, scroll, page, age;
	private long changedAt = System.currentTimeMillis();
	private float markerY = -1;
	private double shownFraction;
	private boolean confirmReset;

	IronScreen(IronmineClient mod) {
		super(Component.literal("Ironmine"));
		this.mod = mod;
	}

	private boolean visible(Tab t) {
		return t == Tab.NEXT || t == Tab.SETTINGS || !mod.state.hiddenTabs.contains(t.name());
	}

	@Override
	protected void init() {
		pw = Math.min(width - 12, 500);
		ph = Math.min(height - 8, 300);
		px = (width - pw) / 2;
		py = (height - ph) / 2;
		side = pw >= 390 ? 86 : 28;
		left = px + side + 8;
		panelWidth = px + pw - 8 - left;
		y0 = py - 12;
		bottom = py + ph - 4;
		pickWidth = Math.min(140, panelWidth * 2 / 5);
		if (!visible(tab)) tab = Tab.NEXT;
		skins.clear();
		pickSkins.clear();
		cardSkins.clear();
		boxes.clear();
		shown.clear();
		shownY.clear();

		int row = 0;
		// Tabs squeeze together on small screens so they all fit.
		int spacing = Math.min(21, (ph - 32) / (int) java.util.Arrays.stream(Tab.values()).filter(this::visible).count());
		for (Tab t : Tab.values()) {
			if (!visible(t)) continue;
			button(skins, t.label, t.icon, t == tab, Style.NAV, px + 4, py + 30 + row++ * spacing, side - 8, spacing - 1, () -> {
				tab = t;
				search = "";
				scroll = page = 0;
				confirmReset = false;
				changedAt = System.currentTimeMillis();
				rebuildWidgets();
			});
		}
		flat("x", px + pw - 22, py + 5, 16, this::onClose);

		switch (tab) {
			case PROGRESS -> initProgress();
			case CRAFT -> {
				searchBox(left, y0 + 46, pickWidth);
				pagers();
				flat("+ Add to list", left + 52, bottom - 20, Math.min(90, panelWidth - 52), () -> {
					mod.want(selected, 1);
					tab = Tab.LIST;
					mod.state.hiddenTabs.remove(Tab.LIST.name());
					search = "";
					scroll = page = 0;
					rebuildWidgets();
				});
				updatePicker();
			}
			case LIST -> {
				searchBox(left, y0 + 46, pickWidth);
				pagers();
				updatePicker();
			}
			case ITEMS -> searchBox(left, y0 + 46, panelWidth);
			case COMMS -> flat("Reset timer", left, bottom - 20, 90, () -> {
				mod.state.commissionTimes.clear();
				mod.refresh();
			});
			case SETTINGS -> initSettings();
			default -> { }
		}
		refreshEntries();
	}

	// ---- widgets ----

	private Button button(List<Skin> group, String label, String icon, boolean chosen, Style style, int x, int y, int w,
			int h, Runnable action) {
		Button button = addRenderableWidget(Button.builder(Component.empty(), pressed -> action.run()).bounds(x, y, w, h).build());
		group.add(new Skin(button, label, icon, chosen, style));
		return button;
	}

	private Button button(List<Skin> group, String label, String icon, boolean chosen, int x, int y, int w, int h,
			Runnable action) {
		return button(group, label, icon, chosen, Style.BUTTON, x, y, w, h, action);
	}

	private void flat(String label, int x, int y, int w, Runnable action) {
		button(skins, label, null, false, x, y, w, 18, action);
	}

	private void remove(List<Skin> group) {
		group.forEach(skin -> removeWidget(skin.button()));
		group.clear();
	}

	private void pagers() {
		flat("<", left, bottom - 20, 22, () -> turn(-1));
		flat(">", left + 26, bottom - 20, 22, () -> turn(1));
	}

	/** A borderless text box; its frame is painted by the screen. */
	private EditBox box(int x, int y, int w, String name) {
		EditBox box = new EditBox(font, x + 6, y + 5, w - 12, 10, Component.literal(name));
		box.setBordered(false);
		boxes.add(box);
		return box;
	}

	private void searchBox(int x, int y, int w) {
		EditBox box = box(x, y, w, "Search");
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
		stepper(y0 + 50, () -> s.hotmTier = Math.max(1, s.hotmTier - 1), () -> s.hotmTier = Math.min(10, s.hotmTier + 1));
		stepper(y0 + 74, () -> s.goalTier = Math.max(1, s.goalTier - 1), () -> s.goalTier = Math.min(10, s.goalTier + 1));
		numberBox(y0 + 98, s.hotmXp, value -> s.hotmXp = value);
		numberBox(y0 + 122, s.xpPerDay, value -> s.xpPerDay = Math.max(1, value));
	}

	private void stepper(int y, Runnable down, Runnable up) {
		flat("-", left + 110, y, 20, () -> change(down));
		flat("+", left + 160, y, 20, () -> change(up));
	}

	private void change(Runnable edit) {
		edit.run();
		mod.refresh();
	}

	private void numberBox(int y, long value, Consumer<Long> save) {
		EditBox box = box(left + 110, y, 70, "Number");
		box.setMaxLength(9);
		box.setValue(Long.toString(value));
		box.setResponder(text -> {
			if (text.matches("\\d+")) change(() -> save.accept(Long.parseLong(text)));
		});
		addRenderableWidget(box);
	}

	private void initSettings() {
		State s = mod.state;
		int w = (panelWidth - 6) / 2;
		int i = 0;
		for (Tab t : Tab.values()) {
			if (t == Tab.NEXT || t == Tab.SETTINGS) continue;
			toggle(t.label + " tab", visible(t), i++, w, () -> {
				if (!s.hiddenTabs.remove(t.name())) s.hiddenTabs.add(t.name());
			});
		}
		toggle("Pop-ups", s.popups, i++, w, () -> s.popups = !s.popups);
		toggle("Pop-up sound", s.popupSound, i, w, () -> s.popupSound = !s.popupSound);
		flat(confirmReset ? "Click again to clear" : "Clear scanned items", left, bottom - 20, 130, () -> {
			if (confirmReset) mod.reset();
			confirmReset = !confirmReset;
			rebuildWidgets();
		});
	}

	private void toggle(String label, boolean on, int index, int w, Runnable flip) {
		button(skins, label, null, on, Style.SWITCH, left + (index % 2) * (w + 6), y0 + 60 + (index / 2) * 24, w, 21, () -> {
			flip.run();
			mod.refresh();
			rebuildWidgets();
		});
	}

	// ---- item picker ----

	private int rows() {
		return Math.max(1, (bottom - 22 - (y0 + 68)) / 20);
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
			button(pickSkins, mod.data.name(id), id, chosen, left, y0 + 68 + i * 20, pickWidth, 19, () -> {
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
			case CRAFT -> y0 + 72;
			case LIST -> y0 + 60;
			case ITEMS -> y0 + 68;
			default -> y0 + 46;
		};
	}

	private void refreshEntries() {
		entries = switch (tab) {
			case NEXT -> nextEntries();
			case CRAFT -> craftEntries();
			case LIST -> listEntries();
			case GEAR -> gearEntries();
			case PETS -> petEntries();
			case AWARDS -> awardEntries();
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
				all.add(hero(nextCard(waiting, "Wait for your Forge", mod.data.name(waiting) + " is cooking", ORANGE)));
			} else {
				all.add(Entry.heading("ALL DONE!", GREEN));
				all.add(Entry.heading("You have everything on your list.", MUTED));
			}
			return all;
		}

		all.add(Entry.heading("DO THIS NOW", ACCENT));
		if (doing != null) {
			List<Planner.Action> actions = mod.next(doing);
			all.add(hero(actionCard(actions.get(0), ACCENT)));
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
				Entry card = nextCard(id, "Get " + IronmineClient.number(get.get(i).getValue()) + " x " + mod.data.name(id),
						"Go and collect it", i == 0 ? ORANGE : MUTED);
				all.add(i == 0 ? hero(card) : card);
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

	private static Entry hero(Entry e) {
		return new Entry("hero", 0, null, e.icon(), e.name(), "", e.status(), e.color(), 0);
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

	private List<Entry> awardEntries() {
		List<Milestones.Milestone> list = mod.milestones();
		List<Milestones.Milestone> earned = list.stream().filter(Milestones.Milestone::done).toList();
		List<Entry> all = new ArrayList<>();
		all.add(Entry.heading(earned.size() + " OF " + list.size() + " UNLOCKED", GOLD));
		// Closest to finished first.
		List<Milestones.Milestone> locked = list.stream().filter(m -> !m.done())
				.sorted((a, b) -> Double.compare(b.fraction(), a.fraction())).toList();
		if (!locked.isEmpty()) all.add(Entry.heading("UP NEXT", ACCENT));
		for (Milestones.Milestone m : locked) {
			all.add(new Entry(null, 0, null, m.icon(), m.title(),
					IronmineClient.number(m.have()) + "/" + IronmineClient.number(m.goal()), m.goalText(),
					m.have() > 0 ? GOLD : MUTED, m.fraction()));
		}
		if (!earned.isEmpty()) all.add(Entry.heading("UNLOCKED", GREEN));
		for (Milestones.Milestone m : earned) {
			all.add(new Entry(null, 0, null, m.icon(), m.title(), "Done", m.goalText(), GREEN, 0));
		}
		State s = mod.state;
		all.add(Entry.heading("YOUR RECORDS", ACCENT));
		all.add(record("DIVAN_PENDANT", "Commissions finished", IronmineClient.number(s.commissionsTotal)));
		all.add(record("FUEL_TANK", "Most in one day", IronmineClient.number(s.bestDay)));
		all.add(record("DRILL_ENGINE", "Fastest commission", s.fastestCommission == 0 ? "-"
				: IronmineClient.time(s.fastestCommission / 1000)));
		return all;
	}

	private static Entry record(String icon, String name, String value) {
		return new Entry(null, 0, null, icon, name, value, "Since installing Ironmine", TEXT, 0);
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
			if (y + e.height() > bottom - 20) break;
			shown.add(e);
			shownY.add(y);
			if (e.key() != null && e.key().startsWith("list:")) {
				String id = e.icon();
				int quantity = mod.state.shopping.getOrDefault(id, 0);
				small("x", right - 18, y + 6, () -> mod.want(id, -quantity));
				small("+", right - 36, y + 6, () -> mod.want(id, 1));
				small("-", right - 54, y + 6, () -> mod.want(id, -1));
			} else if (e.key() != null && !e.key().equals("hero")) {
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

	/** A raised surface: soft shadow, gentle gradient and a light top edge. */
	private static void surface(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2, boolean hover) {
		rounded(graphics, x1 + 1, y1 + 2, x2 + 1, y2 + 1, 0x60000000);
		rounded(graphics, x1, y1, x2, y2, hover ? HOVER : CARD);
		graphics.fillGradient(x1 + 1, y1 + 1, x2 - 1, y2 - 1, hover ? 0xFF3A3746 : CARD_TOP, hover ? HOVER : CARD);
		graphics.fill(x1 + 2, y1, x2 - 2, y1 + 1, 0x30FFFFFF);
	}

	private void paint(GuiGraphicsExtractor graphics, Skin skin, int mouseX, int mouseY) {
		if (skin.label() == null) return; // a whole card: painted as a card
		Button b = skin.button();
		int x = b.getX(), y = b.getY(), w = b.getWidth(), h = b.getHeight();
		boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
		int color = skin.selected() ? GOLD : hover ? TEXT : MUTED;
		switch (skin.style()) {
			case NAV -> {
				// Covers the vanilla button underneath before drawing the flat entry.
				graphics.fill(x, y, x + w, y + h, 0xFF121218);
				if (skin.selected()) graphics.fillGradient(x, y, x + w, y + h, 0xFF2E2819, 0xFF1F1B14);
				else if (hover) rounded(graphics, x, y, x + w, y + h, 0xFF22222C);
				graphics.item(mod.icons.get(skin.icon()), x + (w > 30 ? 4 : 2), y + 2);
				if (w > 30) graphics.text(font, fit(skin.label(), w - 25), x + 24, y + 6, color, true);
			}
			case SWITCH -> {
				surface(graphics, x, y, x + w, y + h, hover);
				graphics.text(font, fit(skin.label(), w - 36), x + 7, y + (h - 8) / 2, skin.selected() ? TEXT : MUTED, true);
				int sx = x + w - 27, sy = y + (h - 10) / 2;
				rounded(graphics, sx, sy, sx + 21, sy + 10, skin.selected() ? GOLD : 0xFF3A3845);
				int knob = skin.selected() ? sx + 12 : sx + 1;
				rounded(graphics, knob, sy + 1, knob + 8, sy + 9, 0xFFFFFFFF);
			}
			case BUTTON -> {
				surface(graphics, x, y, x + w, y + h, hover);
				if (hover) graphics.fill(x + 2, y + h - 1, x + w - 2, y + h, GOLD);
				if (skin.icon() == null) {
					graphics.text(font, skin.label(), x + (w - font.width(skin.label())) / 2, y + (h - 8) / 2,
							hover ? GOLD : TEXT, true);
				} else {
					if (skin.selected()) graphics.fill(x, y + 2, x + 2, y + h - 2, GOLD);
					graphics.item(mod.icons.get(skin.icon()), x + 3, y + (h - 16) / 2);
					if (w > 40) graphics.text(font, fit(skin.label(), w - 24), x + 22, y + (h - 8) / 2, color, true);
				}
			}
		}
	}

	private void drawFrame(GuiGraphicsExtractor graphics) {
		graphics.fill(0, 0, width, height, 0x70000000);
		for (int i = 4; i > 0; i--) rounded(graphics, px - i, py - i + 2, px + pw + i, py + ph + i + 2, 0x18000000);
		rounded(graphics, px - 1, py - 1, px + pw + 1, py + ph + 1, GOLD_DIM);
		graphics.fillGradient(px, py, px + pw, py + ph, 0xFF191921, 0xFF0D0D12);
		graphics.fillGradient(px, py, px + pw, py + 27, 0xFF2A2418, 0xFF17151A);
		graphics.fill(px, py + 27, px + pw, py + 28, GOLD_DIM);
		graphics.fill(px + 2, py + 28, px + side - 2, py + ph - 2, 0xFF121218);
		graphics.fill(px + side, py + 28, px + side + 1, py + ph, 0xFF2A2833);
		for (EditBox box : boxes) {
			int x = box.getX() - 6, y = box.getY() - 5;
			rounded(graphics, x - 1, y - 1, x + box.getWidth() + 13, y + 19, box.isFocused() ? GOLD : 0xFF34323F);
			rounded(graphics, x, y, x + box.getWidth() + 12, y + 18, 0xFF101016);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		drawFrame(graphics);
		super.extractRenderState(graphics, mouseX, mouseY, delta);

		graphics.item(mod.icons.get("MITHRIL_DRILL_1"), px + 7, py + 6);
		graphics.text(font, "IRONMINE", px + 28, py + 10, GOLD, true);
		if (pw >= 390) graphics.text(font, "/  " + tab.label, px + 34 + font.width("IRONMINE"), py + 10, MUTED, true);
		String forge = mod.forgeLive ? "Forge live" : mod.state.sources.containsKey(State.FORGE) ? "Forge saved"
				: "Forge unseen";
		int pill = font.width(forge) + 18;
		int pillX = px + pw - 28 - pill;
		rounded(graphics, pillX, py + 7, pillX + pill, py + 21, 0xFF101016);
		rounded(graphics, pillX + 5, py + 12, pillX + 9, py + 16, mod.forgeLive ? GREEN : ORANGE);
		graphics.text(font, forge, pillX + 13, py + 10, TEXT, true);

		List<Skin> all = new ArrayList<>(skins);
		all.addAll(pickSkins);
		all.forEach(skin -> paint(graphics, skin, mouseX, mouseY));
		drawMarker(graphics);
		drawContent(graphics, mouseX, mouseY);

		// New tabs fade in.
		long since = System.currentTimeMillis() - changedAt;
		if (since < 180) {
			int alpha = (int) (255 * (1 - since / 180.0));
			graphics.fill(left - 4, py + 29, px + pw - 1, py + ph - 1, alpha << 24 | 0x121218);
		}
	}

	/** The gold bar that glides to the chosen tab. */
	private void drawMarker(GuiGraphicsExtractor graphics) {
		for (Skin skin : skins) {
			if (skin.style() != Style.NAV || !skin.selected()) continue;
			int target = skin.button().getY();
			markerY = markerY < 0 ? lastMarker < 0 ? target : lastMarker : markerY;
			markerY += (target - markerY) * 0.25f;
			lastMarker = markerY;
			graphics.fill(px + 2, Math.round(markerY) + 2, px + 4, Math.round(markerY) + 18, GOLD);
		}
	}

	private static float lastMarker = -1;

	private void drawContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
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
		if (tab == Tab.SETTINGS) {
			graphics.text(font, "Choose what shows in the menu", left, y0 + 47, TEXT, true);
			return;
		}

		int x = columnLeft();
		int right = left + panelWidth;
		if (tab == Tab.CRAFT) {
			graphics.item(mod.icons.get(selected), x, y0 + 46);
			Planner.Recipe recipe = mod.data.items().get(selected);
			graphics.text(font, fit(mod.data.name(selected), right - x - 22), x + 22, y0 + 46, GOLD, true);
			graphics.text(font, recipe.hotm() > 0 ? "Needs HotM " + recipe.hotm() : "No HotM needed", x + 22, y0 + 57, MUTED, true);
		} else if (tab == Tab.LIST) {
			graphics.text(font, "SHOPPING LIST", x, y0 + 47, GOLD, true);
		}
		for (int i = 0; i < shown.size(); i++) drawCard(graphics, shown.get(i), x, shownY.get(i), right, mouseX, mouseY);
		if (shown.size() < entries.size()) {
			graphics.text(font, "scroll for more", right - font.width("scroll for more"), bottom - 13, MUTED, true);
		}
		cardSkins.forEach(skin -> paint(graphics, skin, mouseX, mouseY));
	}

	private void drawCard(GuiGraphicsExtractor graphics, Entry e, int x, int y, int right, int mouseX, int mouseY) {
		if (e.name() == null) {
			graphics.text(font, e.heading(), x, y + 3, e.color(), true);
			int after = x + font.width(e.heading()) + 6;
			if (after < right) graphics.fill(after, y + 7, right, y + 8, 0xFF2A2833);
			return;
		}
		if ("hero".equals(e.key())) {
			drawHero(graphics, e, x, y, right);
			return;
		}
		int cardLeft = x + e.depth() * 10;
		int cardBottom = y + 28;
		boolean list = e.key() != null && e.key().startsWith("list:");
		boolean hover = e.key() != null && !list && mouseX >= cardLeft && mouseX < right && mouseY >= y && mouseY < cardBottom;
		surface(graphics, cardLeft, y, right, cardBottom, hover);
		graphics.fill(cardLeft, y + 2, cardLeft + 2, cardBottom - 2, e.color());
		int textLeft = cardLeft + 8;
		if (e.icon() != null) {
			rounded(graphics, cardLeft + 5, y + 5, cardLeft + 23, y + 23, 0xFF101016);
			graphics.item(mod.icons.get(e.icon()), cardLeft + 6, y + 6);
			textLeft = cardLeft + 28;
		}
		int end = right - (list ? 58 : 5);
		int countWidth = font.width(e.count());
		graphics.text(font, fit(e.name(), end - textLeft - countWidth - 5), textLeft, y + 5, TEXT, true);
		graphics.text(font, e.count(), end - countWidth, y + 5, e.color(), true);
		graphics.text(font, fit(e.status(), end - textLeft), textLeft, y + 16, e.color(), true);
		if (e.fraction() > 0) {
			graphics.fill(cardLeft + 2, cardBottom - 2, cardLeft + 2 + (int) ((right - cardLeft - 4) * e.fraction()), cardBottom, e.color());
		}
	}

	/** The one big instruction on the Next tab, with a double-size item. */
	private void drawHero(GuiGraphicsExtractor graphics, Entry e, int x, int y, int right) {
		rounded(graphics, x - 1, y - 1, right + 1, y + 47, GOLD_DIM);
		surface(graphics, x, y, right, y + 46, false);
		rounded(graphics, x + 5, y + 5, x + 41, y + 41, 0xFF101016);
		graphics.pose().pushMatrix();
		graphics.pose().translate(x + 7, y + 7);
		graphics.pose().scale(2, 2);
		graphics.item(mod.icons.get(e.icon()), 0, 0);
		graphics.pose().popMatrix();
		// The instruction wraps onto a second line rather than being cut off.
		int space = right - x - 52;
		String first = e.name();
		String second = "";
		if (font.width(first) > space) {
			String cut = font.plainSubstrByWidth(first, space);
			int gap = cut.lastIndexOf(' ');
			if (gap > 0) cut = cut.substring(0, gap);
			second = fit(first.substring(cut.length()).strip(), space);
			first = cut;
		}
		graphics.text(font, first, x + 48, y + (second.isEmpty() ? 11 : 6), TEXT, true);
		if (!second.isEmpty()) graphics.text(font, second, x + 48, y + 17, TEXT, true);
		graphics.text(font, fit(e.status(), space), x + 48, y + (second.isEmpty() ? 27 : 31), e.color(), true);
	}

	private void drawCommissions(GuiGraphicsExtractor graphics) {
		State s = mod.state;
		long average = s.averageCommissionTime();
		String perHour = average == 0 ? "-" : String.format(Locale.ROOT, "%.1f", 3_600_000.0 / average);
		String each = average == 0 ? "-" : duration(average);
		int timed = s.commissionTimes.size();
		String since = timed == 0 ? "-" : duration(System.currentTimeMillis() - s.commissionTimes.get(timed - 1)) + " ago";

		int half = (panelWidth - 6) / 2;
		stat(graphics, left, y0 + 48, half, "COMMISSIONS AN HOUR", perHour, ACCENT);
		stat(graphics, left + half + 6, y0 + 48, half, "AVERAGE TIME EACH", each, GREEN);
		stat(graphics, left, y0 + 94, half, "DONE TODAY", Integer.toString(s.commissionsToday), ORANGE);
		stat(graphics, left + half + 6, y0 + 94, half, "LAST ONE", since, TEXT);
		graphics.text(font, fit(average == 0 ? "Finish two commissions to see your rate."
				: "Breaks over 10 minutes are not counted.", panelWidth), left, y0 + 142, MUTED, true);
	}

	private void stat(GuiGraphicsExtractor graphics, int x, int y, int w, String title, String value, int color) {
		surface(graphics, x, y, x + w, y + 40, false);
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
			graphics.text(font, "Nothing yet. Open your backpacks and sacks.", left, y0 + 72, MUTED, true);
			return;
		}
		int columns = Math.max(1, panelWidth / 40);
		int lines = Math.max(1, (bottom - 22 - (y0 + 70)) / 34);
		int lastRow = Math.max(0, (items.size() - 1) / columns - lines + 1);
		scroll = Math.max(0, Math.min(scroll, lastRow));
		String tooltip = null;
		for (int i = scroll * columns; i < items.size() && i < (scroll + lines) * columns; i++) {
			int x = left + (i % columns) * 40;
			int y = y0 + 70 + (i / columns - scroll) * 34;
			boolean hover = mouseX >= x && mouseX < x + 38 && mouseY >= y && mouseY < y + 32;
			rounded(graphics, x, y, x + 38, y + 32, hover ? HOVER : CARD);
			graphics.item(mod.icons.get(items.get(i).getKey()), x + 11, y + 3);
			String count = shortNumber(items.get(i).getValue());
			graphics.text(font, count, x + 19 - font.width(count) / 2, y + 21, TEXT, true);
			if (hover) tooltip = mod.data.name(items.get(i).getKey()) + "  x" + IronmineClient.number(items.get(i).getValue());
		}
		if (lastRow > 0) graphics.text(font, "scroll for more", left, bottom - 13, MUTED, true);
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
		graphics.text(font, "Your HotM tier", left, y0 + 55, TEXT, true);
		graphics.text(font, Integer.toString(s.hotmTier), left + 145 - font.width(Integer.toString(s.hotmTier)) / 2, y0 + 55, GOLD, true);
		graphics.text(font, "Goal tier", left, y0 + 79, TEXT, true);
		graphics.text(font, Integer.toString(s.goalTier), left + 145 - font.width(Integer.toString(s.goalTier)) / 2, y0 + 79, GOLD, true);
		graphics.text(font, "XP into this tier", left, y0 + 103, TEXT, true);
		graphics.text(font, "XP you earn a day", left, y0 + 127, TEXT, true);
		shownFraction += (mod.fraction() - shownFraction) * 0.12;
		rounded(graphics, left, y0 + 150, left + panelWidth, y0 + 160, 0xFF101016);
		int fill = left + Math.max(3, (int) (panelWidth * shownFraction));
		graphics.fillGradient(left + 1, y0 + 151, fill, y0 + 159, 0xFFF6D98E, 0xFFB98D3A);
		graphics.text(font, fit(mod.progress(), panelWidth), left, y0 + 167, TEXT, true);
		graphics.text(font, "Commissions today: " + s.commissionsToday, left, y0 + 181, MUTED, true);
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
