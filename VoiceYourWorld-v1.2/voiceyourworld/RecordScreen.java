package voiceyourworld.client;

import java.util.List;
import java.util.Locale;

import org.joml.Matrix3x2f;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import voiceyourworld.Codec;
import voiceyourworld.Payloads;
import voiceyourworld.Recording;
import voiceyourworld.SoundNames;

/** Looks like Sound Mimic: the real sound on top, yours under it, a big score, and buttons below. */
public class RecordScreen extends Screen {
	private static final int W = 210, PAD = 7, BUTTON_H = 18, BUTTON_GAP = 3;
	/** Colors from Minecraft's own menus: the inventory grey, the dark label text, and the bright green and red of chat. */
	private static final int BLUE = 0xFF5AAEFF, ORANGE = 0xFFFFA733, GREEN = 0xFF55FF55, RED = 0xFFFF5555, LIGHT = 0xFFFFFFFF, TEXT = 0xFF404040;
	/** The score that counts as a pass. It is only for fun: any sound can be saved. */
	private static final int PASS = 50;
	/** The real sound plays by itself this many ticks after the screen opens. */
	private static final int PLAY_TICK = 4;

	private enum Drag { NONE, START, END }

	private final String sound;
	private final Microphone microphone = new Microphone();
	private Clip clip;
	private Drag drag = Drag.NONE;
	private String message;
	private int ticks;
	private Voices.Real real;
	private float[] realWave;
	/** The score for {@code scored}, so it is only worked out when something changed. */
	private String scored = "";
	private int score;

	public RecordScreen(String sound) {
		super(Component.literal(name(sound)));
		this.sound = sound;
	}

	/** The game's own subtitle if it has one, such as "Cow moos". */
	private static String name(String sound) {
		String key = "subtitles." + sound.substring(sound.indexOf(':') + 1), subtitle = Component.translatable(key).getString();
		return subtitle.equals(key) ? SoundNames.pretty(sound).replace(": ", " ") : subtitle;
	}

	private boolean lockedByFriend() {
		Voices.Voice voice = Voices.get(sound);
		return voice != null && !voice.mine();
	}

	private int buttons() {
		return microphone.isRunning() || clip == null ? 1 : 3;
	}

	/** The waves shrink on small screens so everything fits. */
	private int waveHeight() {
		int rest = 18 + 14 + 14 + 40 + buttons() * (BUTTON_H + BUTTON_GAP) + PAD * 2;
		return Math.clamp((height - 8 - rest) / 2, 22, 60);
	}

	private int panelHeight() {
		return 18 + 14 + 14 + waveHeight() * 2 + 40 + buttons() * (BUTTON_H + BUTTON_GAP) + PAD;
	}

	private int left() {
		return (width - W) / 2;
	}

	private int top() {
		return Math.max(2, (height - panelHeight()) / 2);
	}

	private int targetY() {
		return top() + 18 + 12;
	}

	private int mineY() {
		return targetY() + waveHeight() + 14;
	}

	private int scoreY() {
		return mineY() + waveHeight() + 6;
	}

	private int waveX() {
		return left() + PAD;
	}

	private int waveWidth() {
		return W - PAD * 2;
	}

	@Override
	protected void init() {
		int y = scoreY() + 34, w = waveWidth(), x = waveX();
		if (microphone.isRunning()) {
			button("Stop", x, y, w, this::record);
		} else if (clip != null) {
			button("My take", x, y, w, this::listen);
			button("Continue", x, y + BUTTON_H + BUTTON_GAP, w, () -> save(false)).active = !lockedByFriend();
			button("Retry", x, y + (BUTTON_H + BUTTON_GAP) * 2, w, this::record);
		} else if (Voices.get(sound) != null) {
			button(lockedByFriend() ? "Listen" : "Record again", x, y, w, lockedByFriend() ? this::listen : this::record);
		} else {
			button("Record", x, y, w, this::record);
		}
		if (!microphone.isRunning()) addRenderableWidget(Button.builder(Component.literal("Mic"), b -> nextMicrophone()).bounds(left() + W - PAD - 26, top() + 3, 26, 12).build());
	}

	private Button button(String text, int x, int y, int w, Runnable action) {
		return addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, w, BUTTON_H).build());
	}

	private void record() {
		if (microphone.isRunning()) {
			finishTake();
			return;
		}
		Voices.stopPlaying();
		ticks = PLAY_TICK;
		message = microphone.start();
		if (message == null) Voices.muted = true;
		rebuildWidgets();
	}

	private void finishTake() {
		Clip take = new Clip(microphone.stop());
		Voices.muted = false;
		if (take.isEmpty()) {
			message = "That was too short. Try again!";
		} else {
			clip = take;
			message = take.isSilent() ? "I couldn't hear anything. Try another mic" : null;
		}
		rebuildWidgets();
	}

	private void listen() {
		Voices.play(sound, clip != null ? clip.finish() : Voices.get(sound).samples());
	}

	private void nextMicrophone() {
		List<String> names = Microphone.names();
		int next = Microphone.chosen == null ? 0 : names.indexOf(Microphone.chosen) + 1;
		Microphone.chosen = next < names.size() ? names.get(next) : null;
		if (names.isEmpty()) message = "No other microphones found";
		rebuildWidgets();
	}

	private void save(boolean another) {
		if (lockedByFriend()) {
			message = "Too late! " + Voices.get(sound).owner() + " just recorded this one";
			rebuildWidgets();
			return;
		}
		short[] samples = clip.finish();
		// Used right away. The server answers with the real thing, or with a friend's if they were faster.
		Voices.put(sound, new Voices.Voice("You", true, samples));
		ClientPlayNetworking.send(new Payloads.Submit(sound, samples.length, Codec.encode(samples)));
		String next = another ? Voices.newestMissing() : null;
		if (next != null) {
			VoiceYourWorldClient.openRecorder(next);
		} else {
			onClose();
		}
	}

	@Override
	public void tick() {
		super.tick();
		if (++ticks == PLAY_TICK && !lockedByFriend()) Voices.playOriginal(sound);
		// The microphone stops by itself at the longest time.
		if (Voices.muted && !microphone.isRunning()) finishTake();
	}

	@Override
	public void removed() {
		if (Voices.muted) {
			microphone.stop();
			Voices.muted = false;
		}
		Voices.stopPlaying();
		Locks.closed(sound);
		super.removed();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		int x = left(), y = top(), h = panelHeight(), waveH = waveHeight(), w = waveWidth();
		// The same raised look as the inventory: black edge, white top and left, dark bottom and right.
		graphics.fill(x - 1, y - 1, x + W + 1, y + h + 1, 0xFF000000);
		graphics.fill(x, y, x + W, y + h, 0xFFFFFFFF);
		graphics.fill(x + 2, y + 2, x + W, y + h, 0xFF555555);
		graphics.fill(x + 2, y + 2, x + W - 2, y + h - 2, 0xFFC6C6C6);
		super.extractRenderState(graphics);

		flat(graphics, title.getString(), width / 2, y + 6, TEXT);
		Voices.Voice voice = Voices.get(sound);
		if (voice != null) graphics.text(font, voice.mine() ? "Yours" : "By " + voice.owner(), x + PAD, y + 6, 0xFF2E8B2E, false);

		Voices.Real now = Voices.real(sound);
		if (now != null && now.samples().length > 0 && (now != real || realWave.length != w / 2)) {
			real = now;
			realWave = new Clip(now.samples()).wave(w / 2);
		}
		label(graphics, "Target", real == null ? "" : seconds(real.samples().length), targetY());
		box(graphics, targetY());
		if (real != null) {
			wave(graphics, realWave, targetY(), BLUE, 0, 1);
		} else {
			flat(graphics, "Click to hear it", width / 2, targetY() + waveH / 2 - 4, 0xFFA0A0A0);
		}

		String length = microphone.isRunning() ? String.format(Locale.ROOT, "%.1fs", microphone.seconds())
				: clip != null ? String.format(Locale.ROOT, "%.1fs", clip.seconds()) : "";
		label(graphics, "Your recording", length, mineY());
		box(graphics, mineY());
		int middle = mineY() + waveH / 2;
		if (microphone.isRunning()) {
			int level = Math.round(Math.min(1, microphone.level() * 2) * (waveH / 2f - 3)) + 1;
			graphics.fill(waveX() + 3, middle - level, waveX() + w - 3, middle + level, RED);
		} else if (clip != null) {
			wave(graphics, clip.wave(w / 2), mineY(), ORANGE, clip.start, clip.end);
			for (float end : new float[] {clip.start, clip.end}) {
				int at = waveX() + Math.round(end * w);
				graphics.fill(at, mineY(), at + 1, mineY() + waveH, LIGHT);
				graphics.fill(at - 1, middle - 5, at + 2, middle + 5, LIGHT);
			}
		} else if (voice != null) {
			flat(graphics, "Click to hear it", width / 2, middle - 4, 0xFFA0A0A0);
		}

		int sy = scoreY();
		if (microphone.isRunning()) {
			big(graphics, "REC", sy, RED);
			flat(graphics, "Make the sound now!", width / 2, sy + 20, TEXT);
		} else if (message != null) {
			flat(graphics, message, width / 2, sy + 10, 0xFFB03000);
		} else if (clip == null) {
			flat(graphics, voice != null ? "This sound is done" : "Press Record and copy the sound", width / 2, sy + 10, TEXT);
		} else if (real == null) {
			flat(graphics, "Click Target to see your score", width / 2, sy + 10, TEXT);
		} else {
			String key = System.identityHashCode(real) + " " + System.identityHashCode(clip) + " " + clip.start + " " + clip.end;
			if (!key.equals(scored) && drag == Drag.NONE) {
				scored = key;
				score = Match.score(new Clip(real.samples()).finish(), clip.finish());
			}
			boolean pass = score >= PASS;
			big(graphics, score + "%", sy, pass ? GREEN : RED);
			graphics.centeredText(font, pass ? "PASS" : "FAIL (it still counts)", width / 2, sy + 20, pass ? GREEN : RED);
		}
	}

	private static String seconds(int samples) {
		return String.format(Locale.ROOT, "%.1fs", samples / (float) Recording.RATE);
	}

	private void label(GuiGraphicsExtractor graphics, String left, String right, int boxY) {
		graphics.text(font, left, waveX(), boxY - 10, TEXT, false);
		graphics.text(font, right, waveX() + waveWidth() - font.width(right), boxY - 10, TEXT, false);
	}

	private void box(GuiGraphicsExtractor graphics, int y) {
		// Sunken like an inventory slot: dark top and left, white bottom and right.
		int x = waveX(), w = waveWidth(), h = waveHeight();
		graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFFFFFFFF);
		graphics.fill(x - 1, y - 1, x + w, y + h, 0xFF373737);
		graphics.fill(x, y, x + w, y + h, 0xFF2B2B2B);
	}

	private void wave(GuiGraphicsExtractor graphics, float[] wave, int y, int color, float start, float end) {
		int middle = y + waveHeight() / 2;
		for (int i = 0; i < wave.length; i++) {
			float at = (i + 0.5f) / wave.length;
			int tall = Math.max(1, Math.round(wave[i] * (waveHeight() / 2f - 3)));
			graphics.fill(waveX() + i * 2, middle - tall, waveX() + i * 2 + 1, middle + tall, at >= start && at <= end ? color : 0xFF5A5A5A);
		}
	}

	/** Dark text without a shadow, like the labels in the inventory. */
	private void flat(GuiGraphicsExtractor graphics, String text, int middle, int y, int color) {
		graphics.text(font, text, middle - font.width(text) / 2, y, color, false);
	}

	/** Text at twice the normal size. */
	private void big(GuiGraphicsExtractor graphics, String text, int y, int color) {
		graphics.pose().pushMatrix();
		graphics.pose().mul(new Matrix3x2f(2, 0, 0, 2, width / 2f, y));
		graphics.centeredText(font, text, 0, 0, color);
		graphics.pose().popMatrix();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		if (microphone.isRunning() || event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
		double at = (event.x() - waveX()) / waveWidth(), y = event.y();
		if (at < -0.03 || at > 1.03) return false;
		if (y >= targetY() && y < targetY() + waveHeight()) {
			Voices.playOriginal(sound);
			return true;
		}
		if (y < mineY() || y >= mineY() + waveHeight()) return false;
		// Near a white handle, drag it. Anywhere else, play your take.
		double near = 6.0 / waveWidth();
		if (clip != null && Math.abs(at - clip.start) < near) {
			drag = Drag.START;
		} else if (clip != null && Math.abs(at - clip.end) < near) {
			drag = Drag.END;
		} else {
			if (clip != null || Voices.get(sound) != null) listen();
			return true;
		}
		message = null;
		dragTo(at);
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (drag == Drag.NONE) return super.mouseDragged(event, dx, dy);
		dragTo((event.x() - waveX()) / waveWidth());
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		drag = Drag.NONE;
		return super.mouseReleased(event);
	}

	private void dragTo(double at) {
		if (drag == Drag.START) clip.setStart((float) at);
		if (drag == Drag.END) clip.setEnd((float) at);
	}
}
