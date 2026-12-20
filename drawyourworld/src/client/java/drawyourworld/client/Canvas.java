package drawyourworld.client;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import drawyourworld.PaintStore;

/** The pictures being drawn, with the tools and undo. Has no Minecraft code, so it can be tested alone. */
public final class Canvas {
	private static final int SIZE = PaintStore.SIZE;
	private static final int MAX_UNDO = 40;

	private record Change(String texture, int[] before) { }

	private final Map<String, int[]> pictures = new LinkedHashMap<>();
	private final Map<String, Boolean> seeThrough = new LinkedHashMap<>();
	private final Deque<Change> undo = new ArrayDeque<>();
	private final Set<String> changed = new LinkedHashSet<>();

	public void add(String texture, int[] pixels, boolean canBeSeeThrough) {
		pictures.put(texture, pixels.clone());
		seeThrough.put(texture, canBeSeeThrough);
	}

	public int[] get(String texture) {
		return pictures.get(texture);
	}

	public Set<String> textures() {
		return pictures.keySet();
	}

	public Set<String> changed() {
		return changed;
	}

	/** Call once at the start of each stroke, so one undo removes the whole stroke. */
	public void beginStroke(String texture) {
		undo.push(new Change(texture, pictures.get(texture).clone()));
		if (undo.size() > MAX_UNDO) undo.removeLast();
		changed.add(texture);
	}

	public void undo() {
		if (!undo.isEmpty()) {
			Change change = undo.pop();
			pictures.put(change.texture, change.before);
			changed.add(change.texture);
		}
	}

	public void dab(String texture, int x, int y, int brush, int color) {
		int[] picture = pictures.get(texture);
		int start = -(brush - 1) / 2;
		for (int dy = start; dy < start + brush; dy++) {
			for (int dx = start; dx < start + brush; dx++) {
				int px = x + dx, py = y + dy;
				if (px >= 0 && py >= 0 && px < SIZE && py < SIZE) picture[py * SIZE + px] = color;
			}
		}
	}

	public void line(String texture, int x0, int y0, int x1, int y1, int brush, int color) {
		int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
		for (int i = 0; i <= steps; i++) {
			float t = steps == 0 ? 0 : (float) i / steps;
			dab(texture, Math.round(x0 + (x1 - x0) * t), Math.round(y0 + (y1 - y0) * t), brush, color);
		}
	}

	/** See-through blocks (leaves, glass) are erased to clear. Solid blocks go back to white. */
	public int eraserColor(String texture) {
		return seeThrough.get(texture) ? 0 : 0xFFFFFFFF;
	}

	public void fill(String texture, int x, int y, int color) {
		int[] picture = pictures.get(texture);
		int from = picture[y * SIZE + x];
		if (from == color) return;
		Deque<Integer> todo = new ArrayDeque<>();
		todo.push(y * SIZE + x);
		while (!todo.isEmpty()) {
			int i = todo.pop();
			if (picture[i] != from) continue;
			picture[i] = color;
			int px = i % SIZE, py = i / SIZE;
			if (px > 0) todo.push(i - 1);
			if (px < SIZE - 1) todo.push(i + 1);
			if (py > 0) todo.push(i - SIZE);
			if (py < SIZE - 1) todo.push(i + SIZE);
		}
	}

	/** Hue, saturation and brightness from 0 to 1, as a solid ARGB color. */
	public static int hsv(float h, float s, float v) {
		float h6 = (h - (float) Math.floor(h)) * 6;
		int part = (int) h6;
		float f = h6 - part, p = v * (1 - s), q = v * (1 - s * f), t = v * (1 - s * (1 - f));
		float r = part == 0 || part == 5 ? v : part == 1 ? q : part == 4 ? t : p;
		float g = part == 1 || part == 2 ? v : part == 0 ? t : part == 3 ? q : p;
		float b = part == 3 || part == 4 ? v : part == 2 ? t : part == 5 ? q : p;
		return 0xFF000000 | Math.round(r * 255) << 16 | Math.round(g * 255) << 8 | Math.round(b * 255);
	}

	public static float[] toHsv(int color) {
		float r = (color >> 16 & 255) / 255f, g = (color >> 8 & 255) / 255f, b = (color & 255) / 255f;
		float max = Math.max(r, Math.max(g, b)), d = max - Math.min(r, Math.min(g, b));
		float h = d == 0 ? 0 : max == r ? ((g - b) / d + 6) % 6 : max == g ? (b - r) / d + 2 : (r - g) / d + 4;
		return new float[] {h / 6, max == 0 ? 0 : d / max, max};
	}
}
