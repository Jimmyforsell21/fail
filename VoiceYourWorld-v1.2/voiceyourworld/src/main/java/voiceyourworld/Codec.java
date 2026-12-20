package voiceyourworld;

/** Squeezes sound to a quarter of its size (the IMA ADPCM format), so it is quick to send to friends. */
public final class Codec {
	private static final int[] INDEX = {-1, -1, -1, -1, 2, 4, 6, 8};
	private static final int[] STEP = new int[89];

	static {
		// Each step is about 10% bigger than the last, as in the standard table.
		double step = 7;
		for (int i = 0; i < STEP.length; i++) {
			STEP[i] = (int) Math.min(32767, Math.round(step));
			step *= 1.1;
		}
	}

	private Codec() { }

	public static byte[] encode(short[] samples) {
		byte[] out = new byte[(samples.length + 1) / 2];
		int value = 0, index = 0;
		for (int i = 0; i < samples.length; i++) {
			int step = STEP[index], diff = samples[i] - value, code = 0;
			if (diff < 0) {
				code = 8;
				diff = -diff;
			}
			code |= Math.min(7, diff * 4 / step);
			value = next(value, step, code);
			index = Math.clamp(index + INDEX[code & 7], 0, STEP.length - 1);
			out[i / 2] |= (byte) (i % 2 == 0 ? code : code << 4);
		}
		return out;
	}

	public static short[] decode(byte[] data, int length) {
		short[] out = new short[length];
		int value = 0, index = 0;
		for (int i = 0; i < length; i++) {
			int code = data[i / 2] >> (i % 2 * 4) & 15;
			value = next(value, STEP[index], code);
			index = Math.clamp(index + INDEX[code & 7], 0, STEP.length - 1);
			out[i] = (short) value;
		}
		return out;
	}

	private static int next(int value, int step, int code) {
		int change = step * (code & 7) / 4 + step / 8;
		return Math.clamp((code & 8) != 0 ? value - change : value + change, -32768, 32767);
	}
}
