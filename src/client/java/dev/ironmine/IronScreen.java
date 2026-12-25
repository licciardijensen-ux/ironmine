package dev.ironmine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

	// Remembered while the game is running, so the menu reopens where you left it.
	private static Tab tab = Tab.PROGRESS;
	private static String selected = "MITHRIL_DRILL_1";
	private static String search = "";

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
		button("Overlay: " + (mod.state.hud ? "on" : "off"), left, bottom, 90, b -> {
			mod.state.hud = !mod.state.hud;
			mod.refresh();
			rebuildWidgets();
		});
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
		searchBox(left, 42, 150);
		int rows = rows();
		for (int i = 0; i < rows; i++) {
			int row = i;
			recipeButtons.add(button("", left, 64 + i * 21, 150, b -> {
				List<String> found = matches();
				int index = page * rows() + row;
				if (index < found.size()) {
					selected = found.get(index);
					scroll = 0;
				}
			}));
		}
		button("<", left + 96, height - 24, 20, b -> turn(-1));
		button(">", left + 120, height - 24, 20, b -> turn(1));
		button("Pin to screen", left + 160, height - 24, 80, b -> {
			mod.state.goalItem = selected;
			mod.state.hud = true;
			mod.refresh();
			rebuildWidgets();
		});
		button("Unpin", left + 244, height - 24, 44, b -> {
			mod.state.goalItem = "";
			mod.refresh();
		});
		updateRecipeButtons();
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

	private void updateRecipeButtons() {
		List<String> found = matches();
		for (int i = 0; i < recipeButtons.size(); i++) {
			int index = page * rows() + i;
			Button b = recipeButtons.get(i);
			b.visible = index < found.size();
			if (b.visible) b.setMessage(Component.literal(mod.data.name(found.get(index))));
		}
	}

	/** Lines of the scrollable area on the current tab. */
	private List<String> content() {
		return switch (tab) {
			case CRAFT -> mod.need(selected, Integer.MAX_VALUE);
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

		int x = tab == Tab.CRAFT ? left + 158 : left;
		int top = tab == Tab.CRAFT ? 44 : tab == Tab.ITEMS ? 66 : 46;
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
			graphics.text(font, line, x, top + i * 11, line.startsWith("[x]") ? GREEN : WHITE, true);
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
		if (tab == Tab.CRAFT && mouseX < left + 154) {
			turn(scrollY > 0 ? -1 : 1);
		} else {
			scroll = Math.max(0, scroll - (int) Math.signum(scrollY) * 3);
		}
		return true;
	}
}
