package drawyourworld.client;

import drawyourworld.PaintStore;

/** Works out what a block texture should look like. Has no Minecraft code, so it can be tested alone. */
public final class TexturePixels {
	/** A game texture as it was before the mod changed it. Animated textures hold several frames in one image. */
	public record Original(int imageWidth, int imageHeight, int frameWidth, int frameHeight, int[] pixels, boolean seeThrough) { }

	private TexturePixels() { }

	/** The whole image: the drawing if there is one, otherwise white with the original see-through parts. */
	public static int[] compose(Original original, int[] drawing, boolean hidden) {
		int[] out = new int[original.pixels.length];
		if (hidden) return out;
		for (int y = 0; y < original.imageHeight; y++) {
			for (int x = 0; x < original.imageWidth; x++) {
				int i = y * original.imageWidth + x;
				if (drawing == null) {
					out[i] = original.pixels[i] & 0xFF000000 | 0xFFFFFF;
				} else {
					int dx = x % original.frameWidth * PaintStore.SIZE / original.frameWidth;
					int dy = y % original.frameHeight * PaintStore.SIZE / original.frameHeight;
					int color = drawing[dy * PaintStore.SIZE + dx];
					out[i] = original.seeThrough ? color : color | 0xFF000000;
				}
			}
		}
		return out;
	}

	public static int[] firstFrame(Original original, int[] image) {
		int[] out = new int[original.frameWidth * original.frameHeight];
		for (int y = 0; y < original.frameHeight; y++) {
			System.arraycopy(image, y * original.imageWidth, out, y * original.frameWidth, original.frameWidth);
		}
		return out;
	}

	/** Scales a frame to 16x16 for the paint screen. */
	public static int[] toCanvas(Original original, int[] frame) {
		int[] out = new int[PaintStore.PIXELS];
		for (int y = 0; y < PaintStore.SIZE; y++) {
			for (int x = 0; x < PaintStore.SIZE; x++) {
				out[y * PaintStore.SIZE + x] = frame[y * original.frameHeight / PaintStore.SIZE * original.frameWidth
						+ x * original.frameWidth / PaintStore.SIZE];
			}
		}
		return out;
	}

	/** Half-size copy for viewing from far away. Clear pixels do not darken the color. */
	public static int[] half(int[] src, int width, int height) {
		int w = Math.max(1, width / 2), h = Math.max(1, height / 2);
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int a = 0, r = 0, g = 0, b = 0, strongest = 0, clear = 0;
				for (int k = 0; k < 4; k++) {
					int c = src[Math.min(height - 1, y * 2 + k / 2) * width + Math.min(width - 1, x * 2 + k % 2)];
					int alpha = c >>> 24;
					a += alpha;
					strongest = Math.max(strongest, alpha);
					if (alpha == 0) clear++;
					r += (c >> 16 & 255) * alpha;
					g += (c >> 8 & 255) * alpha;
					b += (c & 255) * alpha;
				}
				// Keep leaves and flowers solid far away, instead of fading out.
				out[y * w + x] = clear > 2 ? 0 : strongest << 24 | r / a << 16 | g / a << 8 | b / a;
			}
		}
		return out;
	}

	/** Adds a border by repeating the edge pixels, which stops neighbouring textures from bleeding in. */
	public static int[] pad(int[] src, int width, int height, int pad) {
		int w = width + pad * 2, h = height + pad * 2;
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				out[y * w + x] = src[Math.clamp(y - pad, 0, height - 1) * width + Math.clamp(x - pad, 0, width - 1)];
			}
		}
		return out;
	}
}
