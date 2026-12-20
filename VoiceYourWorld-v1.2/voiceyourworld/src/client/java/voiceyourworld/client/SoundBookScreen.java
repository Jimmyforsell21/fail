package voiceyourworld.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;

import voiceyourworld.SoundNames;

/** Shows which sounds have been heard and recorded, and who recorded them. */
public class SoundBookScreen extends Screen {
	private static final int ROW = 15, LIST_Y = 72, MARGIN = 12;

	enum Tab {
		MOBS("Mobs", "entity."), BLOCKS("Blocks", "block."), ITEMS("Items", "item."), OTHER("Other", "");

		final String label;
		final String prefix;

		Tab(String label, String prefix) {
			this.label = label;
			this.prefix = prefix;
		}

		static Tab of(String sound) {
			String path = sound.substring(sound.indexOf(':') + 1);
			for (Tab tab : values()) {
				if (path.startsWith(tab.prefix)) return tab;
			}
			return OTHER;
		}
	}

	private static Tab tab = Tab.MOBS;

	private final List<String> sounds = new ArrayList<>();
	private int total;
	private int page;

	public SoundBookScreen() {
		super(Component.literal("Sound Book"));
	}

	@Override
	protected void init() {
		sounds.clear();
		for (String sound : Voices.heard()) {
			if (Tab.of(sound) == tab && SoundNames.canRecord(sound)) sounds.add(sound);
		}
		// Sounds that still need recording come first.
		sounds.sort(Comparator.comparing((String sound) -> Voices.get(sound) != null).thenComparing(SoundNames::pretty));
		total = 0;
		for (var id : BuiltInRegistries.SOUND_EVENT.keySet()) {
			if (Tab.of(id.toString()) == tab && SoundNames.canRecord(id.toString())) total++;
		}
		page = Math.max(0, Math.min(page, pages() - 1));

		int w = Math.min(80, (width - MARGIN * 2) / 4 - 4);
		for (Tab each : Tab.values()) {
			button(each.label, MARGIN + each.ordinal() * (w + 4), 24, w, () -> {
				tab = each;
				page = 0;
				rebuildWidgets();
			}).active = each != tab;
		}
		int bottom = height - 24;
		button("<", MARGIN, bottom, 30, () -> turn(-1)).active = page > 0;
		button(">", MARGIN + 34, bottom, 30, () -> turn(1)).active = page < pages() - 1;
		button("Close", width - MARGIN - 60, bottom, 60, this::onClose);
	}

	private Button button(String text, int x, int y, int w, Runnable action) {
		return addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, w, 18).build());
	}

	private void turn(int by) {
		page += by;
		rebuildWidgets();
	}

	private int rows() {
		return Math.max(1, (height - 30 - LIST_Y) / ROW);
	}

	private int pages() {
		return Math.max(1, (sounds.size() + rows() * 2 - 1) / (rows() * 2));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.text(font, title.getString(), MARGIN, 8, 0xFFFFFFFF);
		int recorded = (int) sounds.stream().filter(sound -> Voices.get(sound) != null).count(), all = Math.max(total, sounds.size());
		graphics.text(font, "Recorded " + recorded + " of " + all + "   Heard " + sounds.size(), MARGIN, 47, 0xFFFFFFFF);
		int bar = width - MARGIN * 2;
		graphics.fill(MARGIN, 59, MARGIN + bar, 64, 0xFF303848);
		graphics.fill(MARGIN, 59, MARGIN + bar * sounds.size() / Math.max(1, all), 64, 0xFF7A8AA8);
		graphics.fill(MARGIN, 59, MARGIN + bar * recorded / Math.max(1, all), 64, 0xFF5BD06B);

		if (sounds.isEmpty()) graphics.text(font, "Nothing heard yet. Go make some noise!", MARGIN, LIST_Y + 4, 0xFFB0B8C8);
		int hover = at(graphics.mouseX(), graphics.mouseY());
		for (int i = first(); i < Math.min(sounds.size(), first() + rows() * 2); i++) {
			Voices.Voice voice = Voices.get(sounds.get(i));
			int slot = i - first(), x = MARGIN + slot / rows() * (bar / 2), y = LIST_Y + slot % rows() * ROW;
			if (i == hover) graphics.fill(x, y, x + bar / 2 - 4, y + ROW - 1, 0x40FFFFFF);
			graphics.fill(x + 2, y + 4, x + 8, y + 10, voice != null ? 0xFF5BD06B : 0xFFF0B040);
			String owner = voice == null ? "" : voice.mine() ? " (you)" : " (" + voice.owner() + ")";
			int ownerWidth = font.width(owner);
			String name = shorten(SoundNames.pretty(sounds.get(i)), bar / 2 - 18 - ownerWidth);
			graphics.text(font, name, x + 12, y + 3, 0xFFFFFFFF);
			graphics.text(font, owner, x + 12 + font.width(name), y + 3, 0xFF9FD8A8);
		}
		graphics.centeredText(font, "Page " + (page + 1) + " of " + pages() + " - click one to open it", width / 2, height - 19, 0xFFB0B8C8);
	}

	private String shorten(String text, int room) {
		if (font.width(text) <= room) return text;
		while (text.length() > 1 && font.width(text + "...") > room) text = text.substring(0, text.length() - 1);
		return text + "...";
	}

	private int first() {
		return page * rows() * 2;
	}

	private int at(double x, double y) {
		int column = (int) Math.floor((x - MARGIN) / ((width - MARGIN * 2) / 2.0)), row = (int) Math.floor((y - LIST_Y) / ROW);
		if (column < 0 || column > 1 || row < 0 || row >= rows()) return -1;
		int index = first() + column * rows() + row;
		return index < sounds.size() ? index : -1;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		int index = at(event.x(), event.y());
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || index < 0) return false;
		VoiceYourWorldClient.openRecorder(sounds.get(index));
		return true;
	}
}
