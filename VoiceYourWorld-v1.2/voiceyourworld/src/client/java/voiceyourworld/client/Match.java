package voiceyourworld.client;

import voiceyourworld.Recording;

/** Scores how close a recording is to the real sound, just for fun. No Minecraft code. */
public final class Match {
	private static final int PARTS = 24;

	private Match() { }

	/** From 0 to 100. Looks at when it is loud and quiet, how long it is, and how high or low it sounds. */
	public static int score(short[] real, short[] mine) {
		double[] a = shape(real), b = shape(mine);
		double both = 0, aa = 0, bb = 0;
		for (int i = 0; i < PARTS; i++) {
			both += a[i] * b[i];
			aa += a[i] * a[i];
			bb += b[i] * b[i];
		}
		if (aa == 0 || bb == 0) return 0;
		// Any two sounds overlap a bit, so only what is above that counts.
		double shape = Math.max(0, (both / Math.sqrt(aa * bb) - 0.5) * 2);
		double length = ratio(real.length, mine.length);
		double pitch = ratio(pitch(real), pitch(mine));
		return (int) Math.round(100 * (shape * 0.4 + length * 0.25 + pitch * 0.35));
	}

	public static String words(int score) {
		return score >= 85 ? "Spot on!" : score >= 65 ? "Really close!" : score >= 40 ? "Not bad!" : "Totally unique!";
	}

	private static double ratio(double a, double b) {
		return Math.max(a, b) == 0 ? 1 : Math.min(a, b) / Math.max(a, b);
	}

	private static double[] shape(short[] sound) {
		double[] shape = new double[PARTS];
		for (int i = 0; i < PARTS; i++) {
			int from = (int) ((long) i * sound.length / PARTS), to = (int) ((long) (i + 1) * sound.length / PARTS);
			double sum = 0;
			for (int j = from; j < to; j++) sum += (double) sound[j] * sound[j];
			shape[i] = Math.sqrt(sum / Math.max(1, to - from));
		}
		return shape;
	}

	/** How often the wave goes up and down each second. Very quiet parts are skipped. */
	private static double pitch(short[] sound) {
		int peak = 0, crossings = 0, side = 0;
		for (short sample : sound) peak = Math.max(peak, Math.abs((int) sample));
		for (short sample : sound) {
			if (Math.abs((int) sample) < peak / 10) continue;
			int now = sample > 0 ? 1 : -1;
			if (side != 0 && now != side) crossings++;
			side = now;
		}
		return crossings / 2.0 * Recording.RATE / Math.max(1, sound.length);
	}
}
