package drawyourworld.client;

import java.util.function.LongPredicate;

import drawyourworld.Picture;

/** Turns a drawing into the game's map of clouds. Has no Minecraft code, so it can be tested alone. */
public final class CloudPattern {
	private CloudPattern() { }

	/** Finds which bit the game uses for "there is no cloud on this side". */
	public static long flag(LongPredicate test) {
		for (int bit = 0; bit < 63; bit++) {
			if (test.test(1L << bit)) return 1L << bit;
		}
		throw new IllegalStateException("Unknown cloud format");
	}

	/** {@code flags} are north, south, west, east. {@code cloud} is the value of a cloud with neighbours on every side. */
	public static long[] build(Picture drawing, int width, int height, long[] flags, long cloud) {
		long[] cells = new long[width * height];
		for (int z = 0; z < height; z++) {
			for (int x = 0; x < width; x++) {
				if (!cloudAt(drawing, x, z, width, height)) continue;
				long cell = cloud;
				if (!cloudAt(drawing, x, z - 1, width, height)) cell |= flags[0];
				if (!cloudAt(drawing, x, z + 1, width, height)) cell |= flags[1];
				if (!cloudAt(drawing, x - 1, z, width, height)) cell |= flags[2];
				if (!cloudAt(drawing, x + 1, z, width, height)) cell |= flags[3];
				cells[z * width + x] = cell;
			}
		}
		return cells;
	}

	private static boolean cloudAt(Picture drawing, int x, int z, int width, int height) {
		int px = Math.floorMod(x, width) % drawing.width(), pz = Math.floorMod(z, height) % drawing.height();
		return drawing.pixels()[pz * drawing.width() + px] >>> 24 > 25;
	}

	/** The corner of the normal cloud map, as a drawing to start from. */
	public static Picture sample(long[] cells, int width, int height) {
		int[] pixels = new int[Picture.SIZE * Picture.SIZE];
		for (int i = 0; i < pixels.length; i++) {
			int x = i % Picture.SIZE % width, z = i / Picture.SIZE % height;
			pixels[i] = cells[z * width + x] != 0 ? 0xFFFFFFFF : 0;
		}
		return new Picture(Picture.SIZE, Picture.SIZE, pixels);
	}
}
