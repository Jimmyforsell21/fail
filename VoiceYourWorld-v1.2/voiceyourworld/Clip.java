package voiceyourworld.client;

import voiceyourworld.Recording;

/** A take that is being edited: the raw sound, where it starts and ends, and how loud it is. No Minecraft code. */
public final class Clip {
	private static final int WINDOW = Recording.RATE / 100;
	private static final int FADE = Recording.RATE / 200;

	private final short[] raw;
	/** From 0 to 1 along the raw sound. */
	public float start;
	public float end = 1;
	/** 1 is normal. New takes are set so quiet microphones still come out clearly. */
	public float volume = 1;

	public Clip(short[] raw) {
		this.raw = raw;
		autoVolume();
		autoTrim();
	}

	public boolean isEmpty() {
		return raw.length < WINDOW * 2;
	}

	/** True if the microphone picked up next to nothing. */
	public boolean isSilent() {
		return peak(0, raw.length) < 200;
	}

	private int peak(int from, int to) {
		int peak = 0;
		for (int i = from; i < Math.min(to, raw.length); i++) peak = Math.max(peak, Math.abs((int) raw[i]));
		return peak;
	}

	private void autoVolume() {
		int peak = peak(0, raw.length);
		volume = peak < 200 ? 1 : Math.clamp(26000f / peak, 0.25f, 4f);
	}

	/** Cuts the quiet parts off both ends, such as the click of the mouse button and the pause before you start. */
	public void autoTrim() {
		start = 0;
		end = 1;
		int windows = raw.length / WINDOW, loud = Math.max(150, peak(0, raw.length) / 12), first = -1, last = -1;
		for (int i = 0; i < windows; i++) {
			if (peak(i * WINDOW, (i + 1) * WINDOW) < loud) continue;
			if (first < 0) first = i;
			last = i;
		}
		if (first < 0) return;
		start = (float) Math.max(0, first - 2) / windows;
		end = (float) Math.min(windows, last + 8) / windows;
	}

	/** Keeps at least a moment of sound between the two ends. */
	public void setStart(float value) {
		start = Math.clamp(value, 0, Math.max(0, end - smallest()));
	}

	public void setEnd(float value) {
		end = Math.clamp(value, Math.min(1, start + smallest()), 1);
	}

	private float smallest() {
		return Math.min(1, WINDOW * 5f / Math.max(1, raw.length));
	}

	public float seconds() {
		return (end - start) * raw.length / Recording.RATE;
	}

	/** The finished sound, with tiny fades so it does not click. */
	public short[] finish() {
		int from = Math.round(start * raw.length), to = Math.min(Math.round(end * raw.length), from + Recording.MAX_LENGTH);
		short[] out = new short[Math.max(1, to - from)];
		for (int i = 0; i < to - from; i++) {
			float fade = Math.min(1, Math.min(i, out.length - 1 - i) / (float) FADE);
			out[i] = (short) Math.clamp(Math.round(raw[from + i] * volume * fade), -32768, 32767);
		}
		return out;
	}

	/** How tall the wave is in each of {@code count} columns, from 0 to 1. */
	public float[] wave(int count) {
		float[] wave = new float[count];
		for (int i = 0; i < count; i++) {
			wave[i] = Math.min(1, peak((int) ((long) i * raw.length / count), (int) ((long) (i + 1) * raw.length / count)) * volume / 32767);
		}
		return wave;
	}

	/** How hard quiet parts are pushed up. Higher is louder. */
	private static final float DRIVE = 3.5f;

	/**
	 * Makes a sound as loud as it can be without crackling: the loudest part goes to the top, and the quieter parts
	 * are raised a lot more than the loud ones. Minecraft plays some sounds, such as footsteps, very quietly, so this matters.
	 */
	public static short[] loud(short[] in) {
		int peak = 0;
		for (short sample : in) peak = Math.max(peak, Math.abs((int) sample));
		if (peak < 50) return in;
		short[] out = new short[in.length];
		double top = Math.tanh(DRIVE);
		for (int i = 0; i < in.length; i++) out[i] = (short) Math.round(Math.tanh(DRIVE * in[i] / peak) / top * 32000);
		return out;
	}

	/** Changes 16-bit sound from a microphone to the mod's own speed. */
	public static short[] resample(short[] in, float rate) {
		if (in.length == 0) return in;
		double step = rate / Recording.RATE;
		short[] out = new short[(int) (in.length / step)];
		for (int i = 0; i < out.length; i++) {
			// Averages the samples in between, which avoids a harsh sound.
			int from = (int) (i * step), to = Math.max(from + 1, (int) ((i + 1) * step));
			long sum = 0;
			for (int j = from; j < to; j++) sum += in[Math.min(j, in.length - 1)];
			out[i] = (short) (sum / (to - from));
		}
		return out;
	}
}
