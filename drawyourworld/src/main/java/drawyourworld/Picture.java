package drawyourworld;

/** One drawing: ARGB pixels, row by row. */
public record Picture(int width, int height, int[] pixels) {
	/** Size of block and item drawings. Mob drawings use the size of the mob's own texture. */
	public static final int SIZE = 32;
	public static final int MAX_SIZE = 256;

	public static boolean validSize(int width, int height) {
		return width > 0 && height > 0 && width <= MAX_SIZE && height <= MAX_SIZE;
	}

	/** The color at a spot, when this picture is stretched to a different size. */
	public int at(int x, int y, int ofWidth, int ofHeight) {
		return pixels[y * height / ofHeight * width + x * width / ofWidth];
	}
}
