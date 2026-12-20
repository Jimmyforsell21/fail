package voiceyourworld.client;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import javax.sound.sampled.AudioFormat;

import com.mojang.blaze3d.audio.SoundBuffer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import voiceyourworld.Recording;
import voiceyourworld.SoundNames;
import voiceyourworld.VoiceYourWorld;

/** Knows every recording, and swaps them in when the game plays a sound. */
public final class Voices {
	private static final AudioFormat FORMAT = new AudioFormat(Recording.RATE, 16, 1, true, false);
	private static final int MAX_REAL_SECONDS = 8;
	private static final short[] SILENCE = new short[Recording.RATE / 20];

	/** {@code mine} is true if this player made it, so they may record it again. */
	public record Voice(String owner, boolean mine, short[] samples) { }

	/** The game's own version of a sound. */
	public record Real(String sound, short[] samples) { }

	private static final Map<String, Voice> VOICES = new LinkedHashMap<>();
	/** Sounds that are loaded into the sound card. Thrown away when the game restarts its sound. */
	private static final Map<String, CompletableFuture<SoundBuffer>> LOADED = new HashMap<>();
	private static final Set<String> HEARD = new LinkedHashSet<>();
	private static final List<String> NEW = new ArrayList<>();

	private static boolean active;
	private static boolean silence;
	private static boolean locks;
	/** While recording, the game is quiet so its own sounds do not end up in the take. */
	public static boolean muted;
	/** Set only while the mod itself plays a sound. */
	private static boolean playOriginal;
	private static String originalName;
	private static SoundInstance lastPlayed;
	/** The real sound that was played last, for drawing and scoring. */
	private static volatile Real real;
	private static short[] playThis;

	private Voices() { }

	public static synchronized void start(boolean silence, List<String> heard) {
		stop();
		active = true;
		Voices.silence = silence;
		HEARD.addAll(heard);
	}

	public static synchronized void stop() {
		active = false;
		locks = false;
		muted = false;
		VOICES.clear();
		LOADED.clear();
		HEARD.clear();
		NEW.clear();
	}

	public static boolean isActive() {
		return active;
	}

	public static synchronized Voice get(String sound) {
		return VOICES.get(sound);
	}

	public static synchronized void put(String sound, Voice voice) {
		VOICES.put(sound, voice);
		LOADED.remove(sound);
		HEARD.add(sound);
		NEW.remove(sound);
	}

	public static synchronized void remove(String sound) {
		VOICES.remove(sound);
		LOADED.remove(sound);
	}

	public static synchronized void setLocks(boolean on) {
		locks = on;
	}

	/** True if an action with this sound has to wait for a recording. */
	public static synchronized boolean isLocked(String sound) {
		return active && locks && SoundNames.canRecord(sound) && !VOICES.containsKey(sound);
	}

	/** Makes this the sound that the record key opens. */
	public static synchronized void want(String sound) {
		if (!HEARD.remove(sound)) NEW.add(sound);
		HEARD.add(sound);
	}

	public static synchronized List<String> heard() {
		return new ArrayList<>(HEARD);
	}

	/** The newest sound that still needs recording, or null. */
	public static synchronized String newestMissing() {
		String newest = null;
		for (String sound : HEARD) {
			if (!VOICES.containsKey(sound)) newest = sound;
		}
		return newest;
	}

	/** Sounds that came up for the first time since the last call. */
	public static synchronized List<String> takeNew() {
		List<String> sounds = new ArrayList<>(NEW);
		NEW.clear();
		return sounds;
	}

	/** The game restarted its sound, so everything has to be loaded into the sound card again. */
	public static synchronized void forgetLoaded() {
		LOADED.clear();
	}

	/** What to play in place of a sound, or null to leave it alone. */
	private static synchronized short[] replacement(SoundInstance instance, String name) {
		if (playOriginal) return null;
		if (playThis != null) return playThis;
		if (!active) return null;
		if (muted) return SILENCE;
		SoundSource source = instance.getSource();
		if (source == SoundSource.MUSIC || source == SoundSource.RECORDS || !SoundNames.canRecord(name)) return null;

		Voice voice = VOICES.get(name);
		if (voice != null) return voice.samples;
		// Moving it to the end makes this the newest one.
		want(name);
		return silence ? SILENCE : null;
	}

	/** For short sounds, which the game loads all at once. */
	public static synchronized CompletableFuture<SoundBuffer> buffer(SoundInstance instance) {
		String name = instance.getIdentifier().toString();
		short[] samples = replacement(instance, name);
		if (samples == null) return null;
		if (samples == playThis) return load(samples);
		return LOADED.computeIfAbsent(samples == SILENCE ? "" : name, key -> load(samples));
	}

	private static CompletableFuture<SoundBuffer> load(short[] samples) {
		return CompletableFuture.completedFuture(new SoundBuffer(bytes(samples, 0, samples.length), FORMAT));
	}

	/** For long sounds, which the game reads bit by bit. */
	public static CompletableFuture<AudioStream> stream(SoundInstance instance, boolean looping) {
		short[] samples = replacement(instance, instance.getIdentifier().toString());
		return samples == null ? null : CompletableFuture.completedFuture(new Stream(samples, looping));
	}

	private static ByteBuffer bytes(short[] samples, int from, int count) {
		ByteBuffer bytes = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.nativeOrder());
		for (int i = 0; i < count; i++) bytes.putShort(samples[(from + i) % samples.length]);
		return bytes.flip();
	}

	private static final class Stream implements AudioStream {
		private final short[] samples;
		private final boolean looping;
		private int at;

		Stream(short[] samples, boolean looping) {
			this.samples = samples;
			this.looping = looping;
		}

		@Override
		public AudioFormat getFormat() {
			return FORMAT;
		}

		@Override
		public ByteBuffer read(int size) {
			int count = looping ? size / 2 : Math.min(size / 2, samples.length - at);
			ByteBuffer bytes = bytes(samples, at, count);
			at = looping ? (at + count) % samples.length : at + count;
			return bytes;
		}

		@Override
		public void close() { }
	}

	/** Plays the game's own version of a sound. */
	public static void playOriginal(String sound) {
		playOriginal = true;
		originalName = sound;
		play(sound);
		playOriginal = false;
	}

	public static void play(String sound, short[] samples) {
		playThis = samples;
		play(sound);
		playThis = null;
	}

	private static void play(String sound) {
		SoundEvent event = SoundEvent.createVariableRangeEvent(Identifier.parse(sound));
		stopPlaying();
		lastPlayed = SimpleSoundInstance.forUI(event, 1, 1);
		Minecraft.getInstance().getSoundManager().play(lastPlayed);
	}

	/** Stops the sound that the recording screen is playing, so the microphone doesn't pick it up. */
	public static void stopPlaying() {
		if (lastPlayed != null) Minecraft.getInstance().getSoundManager().stop(lastPlayed);
		lastPlayed = null;
	}

	/** Returns null until the real version of this sound has been played. */
	public static Real real(String sound) {
		Real now = real;
		return now != null && now.sound.equals(sound) ? now : null;
	}

	/** Called with the file of every normal sound. Reads the one that was asked for, so it can be drawn. */
	public static void useFile(SoundBufferLibrary library, Identifier file) {
		if (!playOriginal) return;
		String sound = originalName;
		library.getStream(file, false).thenAccept(stream -> {
			try (stream) {
				real = new Real(sound, read(stream));
			} catch (IOException | RuntimeException e) {
				VoiceYourWorld.LOGGER.warn("Could not read the real version of {}", sound);
			}
		});
	}

	private static short[] read(AudioStream stream) throws IOException {
		AudioFormat format = stream.getFormat();
		int channels = format.getChannels(), most = (int) format.getSampleRate() * MAX_REAL_SECONDS, count = 0;
		short[] samples = new short[most];
		while (count < most) {
			ByteBuffer bytes = stream.read(16384);
			if (bytes == null || !bytes.hasRemaining()) break;
			bytes.order(ByteOrder.nativeOrder());
			while (count < most && bytes.remaining() >= channels * 2) {
				int sum = 0;
				for (int i = 0; i < channels; i++) sum += bytes.getShort();
				samples[count++] = (short) (sum / channels);
			}
		}
		return Clip.resample(Arrays.copyOf(samples, count), format.getSampleRate());
	}
}
