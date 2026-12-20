package drawyourworld.client;

import java.util.ArrayList;
import java.util.List;

/** Builds simple box models with the game's standard texture layout. Has no Minecraft code, so it can be tested alone. */
public final class Boxes {
	private static final int[][] SIDES = {{5, 4, 0, 1}, {2, 3, 7, 6}, {0, 4, 7, 3}, {1, 0, 3, 2}, {5, 1, 2, 6}, {4, 5, 6, 7}};
	private static final int[][] NORMALS = {{0, -1, 0}, {0, 1, 0}, {-1, 0, 0}, {0, 0, -1}, {1, 0, 0}, {0, 0, 1}};

	private final int textureWidth, textureHeight;
	/** Mob and armor models are stored upside down. Chests are not. */
	private final boolean upsideDown;
	private final List<float[]> corners = new ArrayList<>();

	public Boxes(int textureWidth, int textureHeight, boolean upsideDown) {
		this.textureWidth = textureWidth;
		this.textureHeight = textureHeight;
		this.upsideDown = upsideDown;
	}

	/** Texture spot, then position and size in model pixels. Mirrored boxes are used for left arms and legs. */
	public Boxes add(int u, int v, float x, float y, float z, int w, int h, int d, boolean mirror) {
		float x0 = mirror ? x + w : x, x1 = mirror ? x : x + w, y1 = y + h, z1 = z + d;
		float[][] points = {{x0, y, z}, {x1, y, z}, {x1, y1, z}, {x0, y1, z}, {x0, y, z1}, {x1, y, z1}, {x1, y1, z1}, {x0, y1, z1}};
		int[][] spots = {
			{u + d, v, u + d + w, v + d}, {u + d + w, v + d, u + d + w + w, v}, {u, v + d, u + d, v + d + h},
			{u + d, v + d, u + d + w, v + d + h}, {u + d + w, v + d, u + d + w + d, v + d + h},
			{u + d + w + d, v + d, u + d + w + d + w, v + d + h}
		};
		float flip = upsideDown ? -1 : 1;
		for (int side = 0; side < 6; side++) {
			int[] s = spots[side], n = NORMALS[side];
			int[][] uv = {{s[2], s[1]}, {s[0], s[1]}, {s[0], s[3]}, {s[2], s[3]}};
			for (int i = 0; i < 4; i++) {
				float[] p = points[SIDES[side][i]];
				corners.add(new float[] {p[0] * flip / 16, p[1] * flip / 16, p[2] / 16, (float) uv[i][0] / textureWidth,
					(float) uv[i][1] / textureHeight, n[0] * flip * (mirror ? -1 : 1), n[1] * flip, n[2]});
			}
		}
		return this;
	}

	public Shape shape(String texture, int realWidth, int realHeight) {
		return Shape.model(texture, realWidth, realHeight, corners);
	}

	/** {@code half} is "" for a small chest, or "_left" or "_right" for half of a big one. */
	public static Boxes chest(String half) {
		Boxes boxes = new Boxes(64, 64, false);
		int x = half.equals("_left") ? 0 : 1, w = half.isEmpty() ? 14 : 15;
		float lockX = half.isEmpty() ? 7 : half.equals("_left") ? 0 : 15;
		return boxes.add(0, 19, x, 0, 1, w, 10, 14, false).add(0, 0, x, 9, 1, w, 5, 14, false)
				.add(0, 0, lockX, 7, 15, half.isEmpty() ? 2 : 1, 4, 1, false);
	}

	/** Armor as it is worn. Pants use their own texture, with only the body and legs. */
	public static Boxes armor(boolean pants) {
		Boxes boxes = new Boxes(64, 32, true);
		boxes.add(16, 16, -4, 0, -2, 8, 12, 4, false).add(0, 16, -4, 12, -2, 4, 12, 4, false).add(0, 16, 0, 12, -2, 4, 12, 4, true);
		if (pants) return boxes;
		return boxes.add(0, 0, -4, -8, -4, 8, 8, 8, false).add(40, 16, -8, 0, -2, 4, 12, 4, false).add(40, 16, 4, 0, -2, 4, 12, 4, true);
	}
}
