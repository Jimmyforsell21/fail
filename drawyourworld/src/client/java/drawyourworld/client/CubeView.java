package drawyourworld.client;

/** Maths for a turning cube drawn flat on the screen. Has no Minecraft code, so it can be tested alone. */
public final class CubeView {
	/** Same order as the game's directions: down, up, north, south, west, east. */
	public static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
	public static final String[] NAMES = {"Bottom", "Top", "North side", "South side", "West side", "East side"};

	// For each face: top-left corner, then the "right" and "down" directions of its picture.
	private static final float[][] FACES = {
		{0, 0, 1, 1, 0, 0, 0, 0, -1},
		{0, 1, 0, 1, 0, 0, 0, 0, 1},
		{1, 1, 0, -1, 0, 0, 0, -1, 0},
		{0, 1, 1, 1, 0, 0, 0, -1, 0},
		{0, 1, 0, 0, 0, 1, 0, -1, 0},
		{1, 1, 1, 0, 0, -1, 0, -1, 0}
	};

	public float yaw = -35;
	public float pitch = 28;

	public void turn(double dx, double dy) {
		yaw += (float) dx;
		pitch = Math.max(-90, Math.min(90, pitch + (float) dy));
	}

	private float[] rotate(float x, float y, float z) {
		double a = Math.toRadians(yaw), b = Math.toRadians(pitch);
		double x1 = x * Math.cos(a) + z * Math.sin(a);
		double z1 = -x * Math.sin(a) + z * Math.cos(a);
		double y2 = y * Math.cos(b) - z1 * Math.sin(b);
		double z2 = y * Math.sin(b) + z1 * Math.cos(b);
		return new float[] {(float) x1, (float) y2, (float) z2};
	}

	/**
	 * Where a face lands on the screen, as {ux, uy, vx, vy, originX, originY}: one picture pixel to the right moves
	 * by (ux, uy), and one down moves by (vx, vy). Null if the face points away from the viewer.
	 */
	public float[] project(int face, float centerX, float centerY, float scale, int size) {
		float[] f = FACES[face];
		float[] origin = rotate(f[0] - 0.5f, f[1] - 0.5f, f[2] - 0.5f);
		float[] u = rotate(f[3], f[4], f[5]);
		float[] v = rotate(f[6], f[7], f[8]);
		float step = scale / size;
		float[] m = {u[0] * step, -u[1] * step, v[0] * step, -v[1] * step,
			centerX + origin[0] * scale, centerY - origin[1] * scale};
		return m[0] * m[3] - m[1] * m[2] > 0.01f * step * step ? m : null;
	}

	/** The pixel under the mouse as {face, x, y}, or null when the mouse is not on the cube. */
	public int[] pick(double mouseX, double mouseY, float centerX, float centerY, float scale, int size) {
		for (int face = 0; face < 6; face++) {
			float[] m = project(face, centerX, centerY, scale, size);
			if (m == null) continue;
			double det = m[0] * m[3] - m[1] * m[2];
			double dx = mouseX - m[4], dy = mouseY - m[5];
			int x = (int) Math.floor((dx * m[3] - dy * m[2]) / det);
			int y = (int) Math.floor((dy * m[0] - dx * m[1]) / det);
			if (x >= 0 && y >= 0 && x < size && y < size) return new int[] {face, x, y};
		}
		return null;
	}

	public static float shade(int face) {
		return switch (face) {
			case UP -> 1f;
			case NORTH, SOUTH -> 0.88f;
			case WEST, EAST -> 0.74f;
			default -> 0.6f;
		};
	}
}
