package drawyourworld.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * A 3D thing to paint, made of flat rectangles that each show part of a picture. Has no Minecraft code, so it can be
 * tested alone. In these coordinates x is right, y is up and z is towards the viewer, before turning.
 */
public final class Shape {
	/** How far the corners of a 1x1x1 cube are from its middle. Every shape is scaled to this size. */
	private static final float RADIUS = 0.87f;

	/** {@code u} and {@code v} are how far one picture pixel goes to the right and down. */
	public record Quad(String texture, int x, int y, int width, int height, float[] origin, float[] u, float[] v,
			float[] normal, String label) {
		/** Light from above, the same way the game shades blocks. */
		public float shade() {
			float nx = normal[0] * normal[0], ny = normal[1] * normal[1], nz = normal[2] * normal[2], sum = nx + ny + nz;
			return sum == 0 ? 1 : (nx * 0.74f + ny * (normal[1] > 0 ? 1 : 0.6f) + nz * 0.88f) / sum;
		}
	}

	/**
	 * Where a quad lands on the screen. {@code m} is {ux, uy, vx, vy, originX, originY}. If {@code flipped}, pixels run
	 * right to left, which keeps the rectangle facing forwards so the game does not hide it.
	 */
	public record Placed(Quad quad, float[] m, float[] depth, boolean flipped) {
		public float depthAt(float x, float y) {
			return depth[0] + depth[1] * x + depth[2] * y;
		}

		/** Changes a screen column into a column of the quad. */
		public int column(int x) {
			return flipped ? quad.width - 1 - x : x;
		}
	}

	/** What the mouse is over, in pixels of the whole texture. */
	public record Hit(Quad quad, int x, int y) { }

	public final List<Quad> quads;
	/** True for shapes like a cube, where no visible side can cover another. */
	public final boolean simple;
	/** What this page shows, or null when there is nothing to add to the title. */
	public String name;
	public float yaw = -35;
	public float pitch = 28;

	public Shape(List<Quad> quads, boolean simple) {
		this.quads = quads;
		this.simple = simple;
	}

	public Shape named(String name) {
		this.name = name;
		return this;
	}

	/** The game's order for sides. */
	public static final String[] SIDES = {"Bottom", "Top", "North side", "South side", "West side", "East side"};

	/** One flat piece of a model: its texture, the size of that texture, and four corners. See {@link #model}. */
	public record Patch(String texture, int width, int height, List<float[]> corners, String label) { }

	public static Shape cube(String[] textures, int size) {
		return cube(textures, texture -> new int[] {size, size});
	}

	public static Shape cube(String[] textures, Function<String, int[]> sizes) {
		float[][] sides = {
			{0, 0, 1, 1, 0, 0, 0, 0, -1, 0, -1, 0},
			{0, 1, 0, 1, 0, 0, 0, 0, 1, 0, 1, 0},
			{1, 1, 0, -1, 0, 0, 0, -1, 0, 0, 0, -1},
			{0, 1, 1, 1, 0, 0, 0, -1, 0, 0, 0, 1},
			{0, 1, 0, 0, 0, 1, 0, -1, 0, -1, 0, 0},
			{1, 1, 1, 0, 0, -1, 0, -1, 0, 1, 0, 0}
		};
		List<Quad> quads = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			float[] s = sides[i];
			int[] size = sizes.apply(textures[i]);
			float stepU = 1f / size[0], stepV = 1f / size[1];
			quads.add(new Quad(textures[i], 0, 0, size[0], size[1], new float[] {s[0] - 0.5f, s[1] - 0.5f, s[2] - 0.5f},
					new float[] {s[3] * stepU, s[4] * stepU, s[5] * stepU}, new float[] {s[6] * stepV, s[7] * stepV, s[8] * stepV},
					new float[] {s[9], s[10], s[11]}, SIDES[i]));
		}
		return new Shape(quads, true);
	}

	/** A flat picture, seen from the front and from behind. Used for items. */
	public static Shape flat(String texture, int width, int height) {
		float step = 1.2f / Math.max(width, height);
		List<Quad> quads = new ArrayList<>();
		for (int side = 1; side >= -1; side -= 2) {
			quads.add(new Quad(texture, 0, 0, width, height, new float[] {-step * width / 2, step * height / 2, 0}, new float[] {step, 0, 0},
					new float[] {0, -step, 0}, new float[] {0, 0, side}, side > 0 ? "Front" : "Back"));
		}
		Shape shape = new Shape(quads, true);
		shape.yaw = 0;
		shape.pitch = 0;
		return shape;
	}

	/** Builds a mob from its model. Each corner is {x, y, z, u, v, normalX, normalY, normalZ}, four for each side. */
	public static Shape model(String texture, int textureWidth, int textureHeight, List<float[]> corners) {
		List<Patch> patches = new ArrayList<>();
		for (int i = 0; i + 3 < corners.size(); i += 4) {
			patches.add(new Patch(texture, textureWidth, textureHeight, corners.subList(i, i + 4), "Pixel"));
		}
		Shape shape = patches(patches);
		// Mobs look towards -z, so start by looking at their face.
		shape.yaw = 150;
		shape.pitch = 12;
		return shape;
	}

	/** Puts pieces together, and scales the result to fit the screen. */
	public static Shape patches(List<Patch> patches) {
		List<Quad> quads = new ArrayList<>();
		float[] min = {1e9f, 1e9f, 1e9f}, max = {-1e9f, -1e9f, -1e9f};
		for (Patch patch : patches) {
			Quad quad = side(patch);
			if (quad == null) continue;
			quads.add(quad);
			for (float[] corner : patch.corners) {
				for (int axis = 0; axis < 3; axis++) {
					min[axis] = Math.min(min[axis], corner[axis]);
					max[axis] = Math.max(max[axis], corner[axis]);
				}
			}
		}
		if (quads.isEmpty()) return new Shape(quads, false);

		float size = (float) Math.sqrt(sq(max[0] - min[0]) + sq(max[1] - min[1]) + sq(max[2] - min[2]));
		float scale = RADIUS * 2 / Math.max(size, 1e-4f);
		List<Quad> fitted = new ArrayList<>();
		for (Quad q : quads) {
			float[] origin = new float[3];
			for (int axis = 0; axis < 3; axis++) origin[axis] = (q.origin[axis] - (min[axis] + max[axis]) / 2) * scale;
			fitted.add(new Quad(q.texture, q.x, q.y, q.width, q.height, origin, times(q.u, scale), times(q.v, scale), q.normal, q.label));
		}
		return new Shape(fitted, false);
	}

	private static Quad side(Patch patch) {
		int textureWidth = patch.width, textureHeight = patch.height;
		List<float[]> c = patch.corners;
		float[] a = c.get(0), b = c.get(1), d = c.get(3);
		float bu = (b[3] - a[3]) * textureWidth, bv = (b[4] - a[4]) * textureHeight;
		float du = (d[3] - a[3]) * textureWidth, dv = (d[4] - a[4]) * textureHeight;
		float det = bu * dv - bv * du;
		if (Math.abs(det) < 0.01f) return null;
		float minU = 1e9f, minV = 1e9f, maxU = -1e9f, maxV = -1e9f;
		for (float[] corner : c) {
			minU = Math.min(minU, corner[3] * textureWidth);
			maxU = Math.max(maxU, corner[3] * textureWidth);
			minV = Math.min(minV, corner[4] * textureHeight);
			maxV = Math.max(maxV, corner[4] * textureHeight);
		}
		int x = Math.round(minU), y = Math.round(minV);
		int width = Math.max(1, Math.round(maxU) - x), height = Math.max(1, Math.round(maxV) - y);
		float[] origin = new float[3], u = new float[3], v = new float[3];
		for (int axis = 0; axis < 3; axis++) {
			float eb = b[axis] - a[axis], ed = d[axis] - a[axis];
			float perU = (eb * dv - ed * bv) / det, perV = (ed * bu - eb * du) / det;
			origin[axis] = a[axis] + perU * (minU - a[3] * textureWidth) + perV * (minV - a[4] * textureHeight);
			u[axis] = perU * (maxU - minU) / width;
			v[axis] = perV * (maxV - minV) / height;
		}
		return new Quad(patch.texture, x, y, width, height, origin, u, v, new float[] {a[5], a[6], a[7]}, patch.label);
	}

	private static float sq(float x) {
		return x * x;
	}

	private static float[] times(float[] a, float scale) {
		return new float[] {a[0] * scale, a[1] * scale, a[2] * scale};
	}

	public void turn(double dx, double dy) {
		yaw += (float) dx;
		pitch = Math.max(-90, Math.min(90, pitch + (float) dy));
	}

	private float[] rotate(float[] p) {
		double a = Math.toRadians(yaw), b = Math.toRadians(pitch);
		double x = p[0] * Math.cos(a) + p[2] * Math.sin(a);
		double z = -p[0] * Math.sin(a) + p[2] * Math.cos(a);
		return new float[] {(float) x, (float) (p[1] * Math.cos(b) - z * Math.sin(b)), (float) (p[1] * Math.sin(b) + z * Math.cos(b))};
	}

	/** Every side that faces the viewer. */
	public List<Placed> place(float centerX, float centerY, float scale) {
		List<Placed> placed = new ArrayList<>();
		for (Quad quad : quads) {
			if (rotate(quad.normal)[2] <= 0.01f) continue;
			float[] o = rotate(quad.origin), u = rotate(quad.u), v = rotate(quad.v);
			boolean flipped = -u[0] * v[1] + u[1] * v[0] < 0;
			if (flipped) {
				for (int i = 0; i < 3; i++) {
					o[i] += u[i] * quad.width;
					u[i] = -u[i];
				}
			}
			placed.add(new Placed(quad, new float[] {u[0] * scale, -u[1] * scale, v[0] * scale, -v[1] * scale,
				centerX + o[0] * scale, centerY - o[1] * scale}, new float[] {o[2], u[2], v[2]}, flipped));
		}
		return placed;
	}

	/** The pixel under the mouse, or null. When sides overlap, the closest one wins. */
	public Hit pick(double mouseX, double mouseY, float centerX, float centerY, float scale) {
		Hit best = null;
		float bestDepth = 0;
		for (Placed placed : place(centerX, centerY, scale)) {
			float[] m = placed.m;
			double det = m[0] * m[3] - m[1] * m[2];
			if (Math.abs(det) < 1e-5) continue;
			double dx = mouseX - m[4], dy = mouseY - m[5];
			double x = (dx * m[3] - dy * m[2]) / det, y = (dy * m[0] - dx * m[1]) / det;
			Quad quad = placed.quad;
			if (x < 0 || y < 0 || x >= quad.width || y >= quad.height) continue;
			float depth = placed.depthAt((float) x, (float) y);
			if (best == null || depth > bestDepth) {
				best = new Hit(quad, quad.x + placed.column((int) x), quad.y + (int) y);
				bestDepth = depth;
			}
		}
		return best;
	}
}
