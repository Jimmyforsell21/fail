package drawyourworld.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Turns the sides of a block into a shape to paint. Has no Minecraft code, so it can be tested alone. */
public final class BlockShape {
	private static final float[][] OUT = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

	/**
	 * One flat piece of a block. {@code side} is the way it faces, in the game's order, and each corner is
	 * {x, y, z, u, v}, all from 0 to 1.
	 */
	public record Face(String texture, int side, float[][] corners) {
		public Face moved(float[] by) {
			float[][] moved = new float[4][];
			for (int i = 0; i < 4; i++) {
				float[] c = corners[i];
				moved[i] = new float[] {c[0] + by[0], c[1] + by[1], c[2] + by[2], c[3], c[4]};
			}
			return new Face(texture, side, moved);
		}

		/** True if it covers a whole side of the block. */
		private boolean full() {
			int axis = side < 2 ? 1 : side < 4 ? 2 : 0;
			float edge = side % 2;
			boolean[] seen = new boolean[4];
			for (float[] c : corners) {
				if (Math.abs(c[axis] - edge) > 0.001f) return false;
				float a = c[(axis + 1) % 3], b = c[(axis + 2) % 3];
				if (Math.min(Math.abs(a), Math.abs(a - 1)) > 0.001f || Math.min(Math.abs(b), Math.abs(b - 1)) > 0.001f) return false;
				seen[Math.round(a) * 2 + Math.round(b)] = true;
			}
			return seen[0] && seen[1] && seen[2] && seen[3];
		}
	}

	private BlockShape() { }

	/** The six textures of a plain cube, or null if the block has another shape. */
	static String[] cubeSides(List<Face> faces) {
		String[] sides = new String[6];
		for (Face face : faces) {
			if (!face.full()) return null;
			if (sides[face.side] == null) sides[face.side] = face.texture;
		}
		for (String side : sides) {
			if (side == null) return null;
		}
		return sides;
	}

	public static Shape of(List<Face> faces, Function<String, int[]> sizes) {
		String[] sides = cubeSides(faces);
		if (sides != null) return Shape.cube(sides, sizes);

		List<Shape.Patch> patches = new ArrayList<>();
		for (Face face : faces) {
			int[] size = sizes.apply(face.texture);
			float[] normal = normal(face);
			List<float[]> corners = new ArrayList<>();
			for (float[] c : face.corners) corners.add(new float[] {c[0], c[1], c[2], c[3], c[4], normal[0], normal[1], normal[2]});
			patches.add(new Shape.Patch(face.texture, size[0], size[1], corners, Shape.SIDES[face.side]));
		}
		Shape shape = Shape.patches(patches);
		shape.yaw = 145;
		return shape;
	}

	/** The way a piece faces. Leaning pieces, like the crossed ones of flowers, do not match a side exactly. */
	private static float[] normal(Face face) {
		float[] a = face.corners[0], b = face.corners[1], c = face.corners[2], out = OUT[face.side];
		float[] p = {b[0] - a[0], b[1] - a[1], b[2] - a[2]}, q = {c[0] - a[0], c[1] - a[1], c[2] - a[2]};
		float[] n = {p[1] * q[2] - p[2] * q[1], p[2] * q[0] - p[0] * q[2], p[0] * q[1] - p[1] * q[0]};
		float length = (float) Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
		if (length < 1e-6f) return out;
		if (n[0] * out[0] + n[1] * out[1] + n[2] * out[2] < 0) length = -length;
		return new float[] {n[0] / length, n[1] / length, n[2] / length};
	}

	/**
	 * The other half of a bed, door or tall plant: the description of its state, then how far away it is. Null for other
	 * blocks. Descriptions look like "Block{minecraft:red_bed}[facing=north,occupied=false,part=foot]".
	 */
	public static Object[] otherHalf(String state) {
		if (state.contains("half=lower")) return new Object[] {state.replace("half=lower", "half=upper"), new float[] {0, 1, 0}};
		if (!state.contains("part=foot")) return null;
		float[] way = state.contains("facing=south") ? OUT[3] : state.contains("facing=west") ? OUT[4]
				: state.contains("facing=east") ? OUT[5] : OUT[2];
		return new Object[] {state.replace("part=foot", "part=head"), way};
	}
}
