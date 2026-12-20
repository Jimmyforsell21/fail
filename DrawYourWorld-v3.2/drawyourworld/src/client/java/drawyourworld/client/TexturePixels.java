package drawyourworld.client;

import drawyourworld.Picture;

/** Works out what a texture should look like. Has no Minecraft code, so it can be tested alone. */
public final class TexturePixels {
	/** A game texture as it was before the mod changed it. Animated textures hold several frames in one image. */
	public record Original(int imageWidth, int imageHeight, int frameWidth, int frameHeight, int[] pixels, boolean seeThrough) { }

	private TexturePixels() { }

	/** The whole image: the drawing if there is one, otherwise white with the original see-through parts. */
	public static int[] compose(Original original, Picture drawing, boolean hidden, boolean repeated) {
		int[] out = new int[original.pixels.length];
		if (hidden) return out;
		int tileWidth = repeated ? original.frameWidth / 2 : original.frameWidth;
		int tileHeight = repeated ? original.frameHeight / 2 : original.frameHeight;
		for (int y = 0; y < original.imageHeight; y++) {
			for (int x = 0; x < original.imageWidth; x++) {
				int i = y * original.imageWidth + x;
				if (drawing == null) {
					out[i] = original.pixels[i] & 0xFF000000 | 0xFFFFFF;
				} else {
					int color = drawing.at(x % original.frameWidth % tileWidth, y % original.frameHeight % tileHeight, tileWidth, tileHeight);
					int alpha = original.pixels[i] >>> 24;
					if (!original.seeThrough) {
						color |= 0xFF000000;
					} else if (color >>> 24 != 0 && alpha != 0 && alpha != 255) {
						// Things like water, ice and slime stay partly see-through where they are painted.
						color = color & 0xFFFFFF | alpha << 24;
					}
					out[i] = color;
				}
			}
		}
		return out;
	}

	/** The sun and moon have black around them, which does not show in the sky. Only the bright part turns white. */
	public static int[] whiteSky(Original original) {
		int[] out = original.pixels.clone();
		for (int i = 0; i < out.length; i++) {
			int c = out[i];
			if (Math.max(c >> 16 & 255, Math.max(c >> 8 & 255, c & 255)) >= 48) out[i] = c & 0xFF000000 | 0xFFFFFF;
		}
		return out;
	}

	/** One moment of a moving drawing. Flowing drawings slide down, and still ones sway from side to side. */
	public static Picture moving(Picture drawing, int time, boolean flowing) {
		int w = drawing.width(), h = drawing.height();
		int[] out = new int[w * h];
		for (int y = 0; y < h; y++) {
			int sway = flowing ? 0 : (int) Math.round(Math.sin((y + time) * 2 * Math.PI / h) * w / 16.0);
			int from = flowing ? Math.floorMod(y - time, h) : y;
			for (int x = 0; x < w; x++) out[y * w + x] = drawing.pixels()[from * w + Math.floorMod(x + sway, w)];
		}
		return new Picture(w, h, out);
	}

	public static int[] firstFrame(Original original, int[] image) {
		int[] out = new int[original.frameWidth * original.frameHeight];
		for (int y = 0; y < original.frameHeight; y++) {
			System.arraycopy(image, y * original.imageWidth, out, y * original.frameWidth, original.frameWidth);
		}
		return out;
	}

	/** Doubles a 16x16 texture, so there is room for a 32x32 drawing. It looks the same as before. */
	public static int[] enlarge(int[] src, int width, int height, int times) {
		int[] out = new int[width * times * height * times];
		for (int i = 0; i < out.length; i++) out[i] = src[i / (width * times) / times * width + i % (width * times) / times];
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
