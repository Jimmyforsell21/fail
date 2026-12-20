package drawyourworld.client;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import drawyourworld.Picture;

/** The pictures being drawn, with the tools and undo. Has no Minecraft code, so it can be tested alone. */
public final class Canvas {
	private static final int MAX_UNDO = 40;

	private record Change(String texture, Picture before) { }

	private final Map<String, Picture> pictures = new LinkedHashMap<>();
	private final Map<String, Boolean> seeThrough = new LinkedHashMap<>();
	private final Deque<Change> undo = new ArrayDeque<>();
	private final Deque<Change> redo = new ArrayDeque<>();
	/** Pixels already shaded in this stroke, so going over them again does not shade them twice. */
	private final Set<Integer> shaded = new HashSet<>();
	private Picture clipboard;
	private final Set<String> changed = new LinkedHashSet<>();

	private static Picture copy(Picture picture) {
		return new Picture(picture.width(), picture.height(), picture.pixels().clone());
	}

	public void add(String texture, Picture picture, boolean canBeSeeThrough) {
		pictures.put(texture, copy(picture));
		seeThrough.put(texture, canBeSeeThrough);
	}

	public Picture get(String texture) {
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
		undo.push(new Change(texture, copy(pictures.get(texture))));
		if (undo.size() > MAX_UNDO) undo.removeLast();
		redo.clear();
		shaded.clear();
		changed.add(texture);
	}

	/** Both return the texture that changed, or null. */
	public String undo() {
		return step(undo, redo);
	}

	public String redo() {
		return step(redo, undo);
	}

	private String step(Deque<Change> from, Deque<Change> to) {
		if (from.isEmpty()) return null;
		Change change = from.pop();
		to.push(new Change(change.texture, pictures.get(change.texture)));
		pictures.put(change.texture, change.before);
		changed.add(change.texture);
		return change.texture;
	}

	/** What a brush does to a pixel. */
	public interface Ink {
		int apply(int index, int color);
	}

	public static Ink solid(int color) {
		return (index, old) -> color;
	}

	/** Makes pixels a bit darker, or lighter. Clear pixels stay clear. */
	public Ink shade(boolean darker) {
		return (index, old) -> {
			if (old >>> 24 == 0 || !shaded.add(index)) return old;
			int out = old & 0xFF000000;
			for (int shift = 0; shift <= 16; shift += 8) {
				int c = old >> shift & 255;
				out |= (darker ? c * 86 / 100 : c + (255 - c) * 18 / 100) << shift;
			}
			return out;
		};
	}

	/** Mirrors left to right, top to bottom, or both, within one side. */
	public record Mirror(boolean across, boolean down) { }

	public void copy(String texture, int[] area) {
		Picture from = pictures.get(texture);
		int[] pixels = new int[area[2] * area[3]];
		for (int i = 0; i < pixels.length; i++) {
			pixels[i] = from.pixels()[(area[1] + i / area[2]) * from.width() + area[0] + i % area[2]];
		}
		clipboard = new Picture(area[2], area[3], pixels);
	}

	/** Returns false if nothing was copied yet. Stretches the copy if the sides have different sizes. */
	public boolean paste(String texture, int[] area) {
		if (clipboard == null) return false;
		beginStroke(texture);
		Picture to = pictures.get(texture);
		for (int i = 0; i < area[2] * area[3]; i++) {
			int color = clipboard.at(i % area[2], i / area[2], area[2], area[3]);
			if (color >>> 24 == 0 && !seeThrough.get(texture)) color = 0xFFFFFFFF;
			to.pixels()[(area[1] + i / area[2]) * to.width() + area[0] + i % area[2]] = color;
		}
		return true;
	}

	/** {@code area} is the part of the picture that may change: {x, y, width, height}. */
	public void dab(String texture, int x, int y, int brush, Ink ink, int[] area, Mirror mirror) {
		Picture picture = pictures.get(texture);
		int start = -(brush - 1) / 2;
		for (int dy = start; dy < start + brush; dy++) {
			for (int dx = start; dx < start + brush; dx++) {
				int px = x + dx - area[0], py = y + dy - area[1];
				if (px < 0 || py < 0 || px >= area[2] || py >= area[3]) continue;
				put(picture, px, py, ink, area);
				if (mirror.across) put(picture, area[2] - 1 - px, py, ink, area);
				if (mirror.down) put(picture, px, area[3] - 1 - py, ink, area);
				if (mirror.across && mirror.down) put(picture, area[2] - 1 - px, area[3] - 1 - py, ink, area);
			}
		}
	}

	private static void put(Picture picture, int px, int py, Ink ink, int[] area) {
		int i = (area[1] + py) * picture.width() + area[0] + px;
		picture.pixels()[i] = ink.apply(i, picture.pixels()[i]);
	}

	public void line(String texture, int x0, int y0, int x1, int y1, int brush, Ink ink, int[] area, Mirror mirror) {
		int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
		for (int i = 0; i <= steps; i++) {
			float t = steps == 0 ? 0 : (float) i / steps;
			dab(texture, Math.round(x0 + (x1 - x0) * t), Math.round(y0 + (y1 - y0) * t), brush, ink, area, mirror);
		}
	}

	/** See-through blocks (leaves, glass) are erased to clear. Solid blocks go back to white. */
	public int eraserColor(String texture) {
		return seeThrough.get(texture) ? 0 : 0xFFFFFFFF;
	}

	/** Fills the patch of matching color, staying inside the area. */
	public void fill(String texture, int x, int y, int color, int[] area) {
		int[] picture = pictures.get(texture).pixels();
		int width = pictures.get(texture).width();
		int from = picture[y * width + x];
		if (from == color) return;
		Deque<Integer> todo = new ArrayDeque<>();
		todo.push(y * width + x);
		while (!todo.isEmpty()) {
			int i = todo.pop();
			if (picture[i] != from) continue;
			picture[i] = color;
			int px = i % width, py = i / width;
			if (px > area[0]) todo.push(i - 1);
			if (px < area[0] + area[2] - 1) todo.push(i + 1);
			if (py > area[1]) todo.push(i - width);
			if (py < area[1] + area[3] - 1) todo.push(i + width);
		}
	}

	/** Reads "#FF8800", "ff8800" or "f80". Returns null if it is not a color. */
	public static Integer parseHex(String text) {
		String hex = text.startsWith("#") ? text.substring(1) : text;
		if (hex.length() == 3) hex = hex.replaceAll("(.)", "$1$1");
		if (!hex.matches("[0-9a-fA-F]{6}")) return null;
		return 0xFF000000 | Integer.parseInt(hex, 16);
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
