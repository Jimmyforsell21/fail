package voiceyourworld.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;

import voiceyourworld.Recording;

/** Records from the microphone, only between {@link #start} and {@link #stop}. */
public final class Microphone {
	private static final float[] RATES = {48000, 44100, 24000, 16000};
	/** The chosen microphone's name, or null for the computer's default. */
	public static String chosen;

	private TargetDataLine line;
	private float rate;
	private short[] samples;
	private volatile int count;
	private volatile float level;
	private volatile boolean running;
	private Thread thread;

	private static DataLine.Info info(float rate) {
		return new DataLine.Info(TargetDataLine.class, new AudioFormat(rate, 16, 1, true, false));
	}

	/** Names of the microphones that work, not counting the default. */
	public static List<String> names() {
		List<String> names = new ArrayList<>();
		for (Mixer.Info mixer : AudioSystem.getMixerInfo()) {
			try {
				boolean works = false;
				for (float rate : RATES) works |= AudioSystem.getMixer(mixer).isLineSupported(info(rate));
				if (works && !names.contains(mixer.getName()) && !mixer.getName().startsWith("Primary Sound")) names.add(mixer.getName());
			} catch (RuntimeException e) {
				// This one can't be used.
			}
		}
		return names;
	}

	/** Returns null if it started, or what went wrong. */
	public String start() {
		if (running) return null;
		for (float each : RATES) {
			try {
				line = open(each);
				line.open(new AudioFormat(each, 16, 1, true, false), (int) each / 5 * 2);
				rate = each;
				break;
			} catch (LineUnavailableException | RuntimeException e) {
				line = null;
			}
		}
		if (line == null) return "Can't use this microphone. Is it plugged in and allowed?";

		samples = new short[(int) rate * Recording.MAX_SECONDS];
		count = 0;
		running = true;
		line.start();
		thread = new Thread(this::listen, "Voice Your World microphone");
		thread.setDaemon(true);
		thread.start();
		return null;
	}

	private static TargetDataLine open(float rate) throws LineUnavailableException {
		if (chosen != null) {
			for (Mixer.Info mixer : AudioSystem.getMixerInfo()) {
				if (mixer.getName().equals(chosen) && AudioSystem.getMixer(mixer).isLineSupported(info(rate))) {
					return (TargetDataLine) AudioSystem.getMixer(mixer).getLine(info(rate));
				}
			}
		}
		return (TargetDataLine) AudioSystem.getLine(info(rate));
	}

	private void listen() {
		byte[] bytes = new byte[(int) rate / 50 * 2];
		while (running && count < samples.length) {
			int read = line.read(bytes, 0, bytes.length);
			if (read <= 0) break;
			int loudest = 0;
			for (int i = 0; i + 1 < read && count < samples.length; i += 2) {
				short sample = (short) (bytes[i] & 255 | bytes[i + 1] << 8);
				samples[count] = sample;
				count++;
				loudest = Math.max(loudest, Math.abs((int) sample));
			}
			level = loudest / 32768f;
		}
		running = false;
	}

	public boolean isRunning() {
		return running;
	}

	/** How loud it is right now, from 0 to 1. */
	public float level() {
		return running ? level : 0;
	}

	public float seconds() {
		return rate == 0 ? 0 : count / rate;
	}

	/** Turns the microphone off and returns what it heard. */
	public short[] stop() {
		running = false;
		if (line == null) return new short[0];
		line.stop();
		line.close();
		try {
			thread.join(500);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		line = null;
		return Clip.resample(Arrays.copyOf(samples, count), rate);
	}
}
