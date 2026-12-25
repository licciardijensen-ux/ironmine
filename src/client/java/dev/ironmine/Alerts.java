package dev.ironmine;

import java.util.ArrayDeque;
import java.util.Deque;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

/** The pop-up shown when something on the shopping list is complete. */
final class Alerts {
	private record Alert(String id, String title, String detail) {}

	private static final long SHOW_FOR = 5000;

	private final Data data;
	private final Icons icons;
	private final Deque<Alert> queue = new ArrayDeque<>();
	private long since;

	Alerts(Data data, Icons icons) {
		this.data = data;
		this.icons = icons;
	}

	void show(String id, String title, String detail) {
		queue.add(new Alert(id, title, detail));
	}

	void draw(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Alert alert = queue.peek();
		if (alert == null) return;
		Minecraft client = Minecraft.getInstance();
		long now = System.currentTimeMillis();
		if (since == 0) {
			since = now;
			if (client.player != null) client.player.playSound(SoundEvents.PLAYER_LEVELUP, 1.0f, 1.2f);
		}
		long age = now - since;
		if (age > SHOW_FOR) {
			queue.poll();
			since = 0;
			return;
		}

		int width = Math.max(client.font.width(alert.title()), client.font.width(alert.detail())) + 44;
		int x = (graphics.guiWidth() - width) / 2;
		// Slides down from the top edge.
		int y = (int) Math.min(12, age / 8 - 34);
		graphics.fill(x, y + 1, x + width, y + 33, 0xF0141821);
		graphics.fill(x + 1, y, x + width - 1, y + 34, 0xF0141821);
		graphics.fill(x + 1, y, x + width - 1, y + 2, 0xFF3DDC97);
		graphics.item(icons.get(alert.id()), x + 10, y + 9);
		graphics.text(client.font, alert.title(), x + 34, y + 8, 0xFF3DDC97, true);
		graphics.text(client.font, alert.detail(), x + 34, y + 20, 0xFFFFFFFF, true);
		graphics.fill(x + 1, y + 32, x + 1 + (int) ((width - 2) * (1 - (double) age / SHOW_FOR)), y + 34, 0xFF3DDC97);
	}
}
