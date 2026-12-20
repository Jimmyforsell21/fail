package voiceyourworld.client;

import java.util.List;
import java.util.Locale;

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

/** A panel with the real sound next to your own. Record, listen, cut, change how loud it is, and save. */
public class RecordScreen extends Screen {
	private static final int PANEL_H = 204, PAD = 12, GAP = 10, WAVE_Y = 50, WAVE_H = 48, UNDER_Y = WAVE_Y + WAVE_H + 4, VOLUME_H = 12;
	private static final int SCORE_Y = 122, BAR_Y = 134, MAIN_Y = 146, EXTRA_Y = 178;
	private static final int BLUE = 0xFF4FA8FF, ORANGE = 0xFFFF9A3C, GREEN = 0xFF5BD06B, RED = 0xFFE5484D, GREY = 0xFFB0B8C8, WHITE = 0xFFFFFFFF;
	/** The score that counts as a pass. It is only for fun. */
	private static final int PASS = 50;
	private static final float MAX_VOLUME = 4;
	/** The real sound plays by itself this many ticks after the screen opens. */
	private static final int PLAY_TICK = 4;

	private enum Drag { NONE, START, END, VOLUME }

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
		super(Component.literal("Sound: " + name(sound)));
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

	private int panelWidth() {
		return Math.min(360, width - 12);
	}

	private int left() {
		return (width - panelWidth()) / 2;
	}

	private int top() {
		return Math.max(0, (height - PANEL_H) / 2);
	}

	/** How wide each of the two waves is. */
	private int waveWidth() {
		return (panelWidth() - PAD * 2 - GAP) / 2;
	}

	private int mineX() {
		return left() + PAD + waveWidth() + GAP;
	}

	@Override
	protected void init() {
		boolean recording = microphone.isRunning();
		Voices.Voice voice = Voices.get(sound);
		place("Replay", left() + PAD, top() + UNDER_Y, waveWidth(), 16, () -> Voices.playOriginal(sound)).active = !recording;

		if (recording) {
			row(MAIN_Y, 20, 1, new Choice("Stop", this::record));
		} else if (clip != null) {
			row(MAIN_Y, 20, 4, new Choice("My take", this::listen), new Choice("Retry", this::record),
					new Choice("Save + next", () -> save(true)), new Choice("Continue", () -> save(false)));
		} else if (lockedByFriend()) {
			row(MAIN_Y, 20, 1, new Choice("Listen", this::listen));
		} else if (voice != null) {
			row(MAIN_Y, 20, 2, new Choice("Listen", this::listen), new Choice("Record again", this::record));
		} else {
			row(MAIN_Y, 20, 1, new Choice("Record", this::record));
		}
		if (recording) return;

		int w = (panelWidth() - PAD * 2 - 12) / 4;
		String mic = Microphone.chosen == null ? "Default" : Microphone.chosen;
		while (mic.length() > 1 && font.width("Mic: " + mic) > w - 8) mic = mic.substring(0, mic.length() - 1);
		row(EXTRA_Y, 16, 4, new Choice("Mic: " + mic, this::nextMicrophone), new Choice("Auto cut", () -> {
			if (clip != null) clip.autoTrim();
		}), new Choice("Sound book", VoiceYourWorldClient::openBook), new Choice("Later", this::onClose));
	}

	private record Choice(String text, Runnable action) { }

	/** A centered row of buttons. {@code columns} sets how wide they are. */
	private void row(int y, int h, int columns, Choice... choices) {
		int room = panelWidth() - PAD * 2, w = Math.min(120, (room - (columns - 1) * 4) / columns);
		int x = (width - choices.length * w - (choices.length - 1) * 4) / 2;
		for (Choice choice : choices) {
			place(choice.text, x, top() + y, w, h, choice.action);
			x += w + 4;
		}
	}

	private Button place(String text, int x, int y, int w, int h, Runnable action) {
		return addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, w, h).build());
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
		int x = left(), y = top(), w = panelWidth();
		graphics.fill(x - 1, y - 1, x + w + 1, y + PANEL_H + 1, 0xFF000000);
		graphics.fill(x, y, x + w, y + PANEL_H, 0xFF4A5064);
		graphics.fill(x + 1, y + 1, x + w - 1, y + PANEL_H - 1, 0xF01A1D28);
		graphics.fill(x + PAD, y + EXTRA_Y - 7, x + w - PAD, y + EXTRA_Y - 6, 0xFF343A4C);
		super.extractRenderState(graphics);

		Voices.Voice voice = Voices.get(sound);
		graphics.centeredText(font, title.getString(), width / 2, y + 9, WHITE);
		String status = voice != null ? voice.mine() ? "This one is yours" : "Recorded by " + voice.owner()
				: Voices.isLocked(sound) ? "Make this sound to unlock it!" : "Nobody has made this sound yet";
		graphics.centeredText(font, status, width / 2, y + 22, voice != null ? GREEN : GREY);

		int wave = waveWidth();
		graphics.text(font, "Target", x + PAD, y + WAVE_Y - 11, BLUE);
		graphics.text(font, "Your take", mineX(), y + WAVE_Y - 11, ORANGE);
		drawBox(graphics, x + PAD, BLUE);
		drawBox(graphics, mineX(), microphone.isRunning() ? RED : ORANGE);
		drawReal(graphics);

		int middle = y + WAVE_Y + WAVE_H / 2, mineMiddle = mineX() + wave / 2;
		if (microphone.isRunning()) {
			int level = Math.round(Math.min(1, microphone.level() * 2) * (WAVE_H / 2f - 4)) + 1;
			graphics.fill(mineX() + 4, middle - level, mineX() + wave - 4, middle + level, RED);
			graphics.centeredText(font, "Recording...", width / 2, y + SCORE_Y, RED);
			drawBar(graphics, microphone.seconds() / Recording.MAX_SECONDS, RED);
			return;
		}
		if (clip == null) {
			graphics.centeredText(font, voice != null ? "Click Listen" : "Nothing yet", mineMiddle, middle - 4, GREY);
			String hint = voice != null ? "" : "Press Record, then copy the sound";
			graphics.centeredText(font, message != null ? message : hint, width / 2, y + SCORE_Y, message != null ? ORANGE : WHITE);
			return;
		}

		drawWave(graphics, clip.wave(wave / 2), mineX(), ORANGE, clip.start, clip.end);
		for (float end : new float[] {clip.start, clip.end}) {
			int at = mineX() + Math.round(end * wave);
			graphics.fill(at - 1, y + WAVE_Y, at + 1, y + WAVE_Y + WAVE_H, WHITE);
			graphics.fill(at - 2, middle - 7, at + 2, middle + 7, WHITE);
		}
		int volumeY = y + UNDER_Y + 2, filled = Math.round(clip.volume / MAX_VOLUME * wave);
		graphics.fill(mineX(), volumeY, mineX() + wave, volumeY + VOLUME_H, 0xFF0E1018);
		graphics.fill(mineX(), volumeY, mineX() + filled, volumeY + VOLUME_H, 0xFF7A4A1E);
		graphics.fill(mineX() + filled - 1, volumeY - 1, mineX() + filled + 1, volumeY + VOLUME_H + 1, WHITE);
		graphics.centeredText(font, "Volume " + Math.round(clip.volume * 100) + "%", mineMiddle, volumeY + 2, WHITE);

		if (message != null) {
			graphics.centeredText(font, message, width / 2, y + SCORE_Y, ORANGE);
		} else if (real == null) {
			graphics.centeredText(font, "Press Replay to see your score", width / 2, y + SCORE_Y, WHITE);
		} else {
			drawScore(graphics);
		}
	}

	private void drawBox(GuiGraphicsExtractor graphics, int x, int color) {
		int y = top() + WAVE_Y, w = waveWidth();
		graphics.fill(x - 1, y - 1, x + w + 1, y + WAVE_H + 1, color);
		graphics.fill(x, y, x + w, y + WAVE_H, 0xFF0E1018);
	}

	private void drawWave(GuiGraphicsExtractor graphics, float[] wave, int x, int color, float start, float end) {
		int middle = top() + WAVE_Y + WAVE_H / 2;
		for (int i = 0; i < wave.length; i++) {
			float at = (i + 0.5f) / wave.length;
			int tall = Math.max(1, Math.round(wave[i] * (WAVE_H / 2f - 3)));
			graphics.fill(x + i * 2, middle - tall, x + i * 2 + 1, middle + tall, at >= start && at <= end ? color : 0xFF4A5064);
		}
	}

	private void drawReal(GuiGraphicsExtractor graphics) {
		Voices.Real now = Voices.real(sound);
		if (now == null || now.samples().length == 0) {
			graphics.centeredText(font, "Press Replay", left() + PAD + waveWidth() / 2, top() + WAVE_Y + WAVE_H / 2 - 4, GREY);
			return;
		}
		if (now != real || realWave.length != waveWidth() / 2) {
			real = now;
			realWave = new Clip(now.samples()).wave(waveWidth() / 2);
		}
		drawWave(graphics, realWave, left() + PAD, BLUE, 0, 1);
	}

	/** A bar across the panel, from 0 to 1. */
	private void drawBar(GuiGraphicsExtractor graphics, float amount, int color) {
		int x = left() + PAD, w = panelWidth() - PAD * 2, y = top() + BAR_Y;
		graphics.fill(x, y, x + w, y + 6, 0xFF0E1018);
		graphics.fill(x, y, x + Math.round(w * Math.clamp(amount, 0, 1)), y + 6, color);
	}

	private void drawScore(GuiGraphicsExtractor graphics) {
		// Waits until a handle is let go, so dragging stays smooth.
		String now = System.identityHashCode(real) + " " + System.identityHashCode(clip) + " " + clip.start + " " + clip.end;
		if (!now.equals(scored) && drag == Drag.NONE) {
			scored = now;
			score = Match.score(new Clip(real.samples()).finish(), clip.finish());
		}
		boolean pass = score >= PASS;
		String text = score + "% match - " + (pass ? "PASS! " : "FAIL, but it still counts! ") + (pass ? Match.words(score) : "");
		graphics.centeredText(font, text.trim(), width / 2, top() + SCORE_Y, pass ? GREEN : RED);
		drawBar(graphics, score / 100f, pass ? GREEN : RED);
		int mark = left() + PAD + (panelWidth() - PAD * 2) * PASS / 100;
		graphics.fill(mark, top() + BAR_Y - 2, mark + 1, top() + BAR_Y + 8, WHITE);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		if (clip == null || microphone.isRunning() || event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
		double at = (event.x() - mineX()) / waveWidth(), y = event.y() - top();
		if (at < -0.03 || at > 1.03) return false;
		if (y >= WAVE_Y && y < WAVE_Y + WAVE_H) {
			drag = Math.abs(at - clip.start) < Math.abs(at - clip.end) ? Drag.START : Drag.END;
		} else if (y >= UNDER_Y && y < UNDER_Y + VOLUME_H + 4) {
			drag = Drag.VOLUME;
		} else {
			return false;
		}
		message = null;
		dragTo(at);
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (drag == Drag.NONE) return super.mouseDragged(event, dx, dy);
		dragTo((event.x() - mineX()) / waveWidth());
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		drag = Drag.NONE;
		return super.mouseReleased(event);
	}

	private void dragTo(double at) {
		switch (drag) {
			case START -> clip.setStart((float) at);
			case END -> clip.setEnd((float) at);
			case VOLUME -> clip.volume = Math.clamp((float) at * MAX_VOLUME, 0.1f, MAX_VOLUME);
			default -> { }
		}
	}
}
