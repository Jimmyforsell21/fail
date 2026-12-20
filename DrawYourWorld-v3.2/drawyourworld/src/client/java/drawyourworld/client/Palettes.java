package drawyourworld.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import drawyourworld.Picture;

/**
 * Ready-made colors, and the player's own, which are saved on this computer and work in every world. Has no Minecraft
 * code, so it can be tested alone.
 */
public final class Palettes {
	public static final int MAX_COLORS = 48;
	public static final int MAX_RECENT = 8;
	private static final int OWN = 4;

	/** {@code own} palettes can be changed by the player. */
	public record Palette(String name, List<Integer> colors, boolean own) { }

	private final Path file;
	private final List<Palette> all = new ArrayList<>();
	public final List<Integer> recent = new ArrayList<>();

	public Palettes(Path file) {
		this.file = file;
		for (int i = 1; i <= OWN; i++) all.add(new Palette("My Colors " + i, new ArrayList<>(), true));
		add("Rainbow", "FF3B30 FF9500 FFD60A 34C759 00C7BE 0A84FF 7D4CDB FF2D92");
		add("Nature", "4C9A2A 8DB600 2E6B3E A3B18A 8B5A2B C2A060 6B8FB5 D98E73");
		add("Wood", "B8945F 7A5A34 6B4A2A C9A878 A0522D 4A3020 D8B98A 8A6B4F");
		add("Stone, Metal", "8E8E8E 5C6066 B0B7BD D9DEE2 D4A72C B8693D 4F6F73 3A3D42");
		add("Skin, Hair", "FFDBC4 F0BE98 D99A6C B06F45 80492C 4E2C1C E0B04C 5A2E1A");
		add("Ocean", "0B3D6B 1370A8 2BA8C9 6FD6D6 B5EDE4 F2DDA4 FF7F6B 2C5F6F");
		add("Fire, Lava", "FFF3B0 FFD000 FF9E00 FF6A00 E63400 A31200 5C0A00 2B0A08");
		add("Ice, Snow", "FFFFFF E3F4FF BFE3FA 8FC9F0 5AA5DC 3A78B5 A9B8D8 D7CDF0");
		add("Pastel", "FFC9DE FFD8BE FFF1B8 CDEFC3 BFE8EE C5D3FA DCC8F5 F3E6DA");
		add("Neon", "FF1744 FF6D00 FFEA00 76FF03 00E5FF 2979FF D500F9 FF4081");
		add("Candy", "FF5FA2 FF9AC9 C86BFA 7AD7FF 8BF0C0 FFE066 FF8A5B FFFFFF");
		add("Spooky", "2B1B3D 5B2A86 8E44AD 3F7D20 A4D03A FF7518 B3001B D9D2C0");
		add("Greys", "FFFFFF E0E0E0 C0C0C0 A0A0A0 808080 606060 404040 202020");
		load();
	}

	/** Every color comes in four shades: light, normal, dark and darker. */
	private void add(String name, String colors) {
		List<Integer> shades = new ArrayList<>();
		for (String hex : colors.split(" ")) {
			int color = Canvas.parseHex(hex);
			shades.add(mix(color, 255, 0.4f));
			shades.add(color);
			shades.add(mix(color, 0, 0.25f));
			shades.add(mix(color, 0, 0.5f));
		}
		all.add(new Palette(name, List.copyOf(new LinkedHashSet<>(shades)), false));
	}

	private static int mix(int color, int towards, float amount) {
		int out = 0xFF000000;
		for (int shift = 0; shift <= 16; shift += 8) {
			int c = color >> shift & 255;
			out |= Math.round(c + (towards - c) * amount) << shift;
		}
		return out;
	}

	/** All palettes, starting with the colors already used in a drawing. */
	public List<Palette> with(Iterable<Picture> pictures) {
		Set<Integer> used = new LinkedHashSet<>();
		for (Picture picture : pictures) {
			for (int color : picture.pixels()) {
				if (color >>> 24 != 0 && used.size() < MAX_COLORS) used.add(color | 0xFF000000);
			}
		}
		List<Palette> palettes = new ArrayList<>(all);
		palettes.add(OWN, new Palette("In This Drawing", List.copyOf(used), false));
		return palettes;
	}

	/** Returns false if the palette is full or already has this color. */
	public boolean save(Palette palette, int color) {
		if (!palette.own || palette.colors.size() >= MAX_COLORS || palette.colors.contains(color)) return false;
		palette.colors.add(color);
		store();
		return true;
	}

	public void remove(Palette palette, int index) {
		if (!palette.own) return;
		palette.colors.remove(index);
		store();
	}

	public void use(int color) {
		recent.remove((Integer) color);
		recent.add(0, color);
		if (recent.size() > MAX_RECENT) recent.remove(MAX_RECENT);
	}

	/** One line for each list, such as "my1=FF8800 00FF00". */
	private void load() {
		if (!Files.exists(file)) return;
		try {
			for (String line : Files.readAllLines(file)) {
				int equals = line.indexOf('=');
				if (equals < 0) continue;
				List<Integer> into = null;
				for (int i = 0; i < OWN; i++) {
					if (line.startsWith("my" + (i + 1) + "=")) into = all.get(i).colors;
				}
				if (line.startsWith("recent=")) into = recent;
				if (into == null) continue;
				for (String hex : line.substring(equals + 1).trim().split(" ")) {
					Integer color = Canvas.parseHex(hex);
					if (color != null && into.size() < (into == recent ? MAX_RECENT : MAX_COLORS)) into.add(color);
				}
			}
		} catch (IOException e) {
			// Unreadable, so start with empty palettes.
		}
	}

	public void store() {
		List<String> lines = new ArrayList<>();
		lines.add("recent=" + hex(recent));
		for (int i = 0; i < OWN; i++) lines.add("my" + (i + 1) + "=" + hex(all.get(i).colors));
		try {
			Files.createDirectories(file.getParent());
			Files.write(file, lines);
		} catch (IOException e) {
			// The colors still work until the game closes.
		}
	}

	private static String hex(List<Integer> colors) {
		StringBuilder out = new StringBuilder();
		for (int color : colors) out.append(String.format(Locale.ROOT, "%06X ", color & 0xFFFFFF));
		return out.toString().trim();
	}
}
