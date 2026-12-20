package drawyourworld.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.ItemStack;

import drawyourworld.DrawYourWorld;
import drawyourworld.PaintRules;

/** Shows what has been found and painted. Click something to paint it. */
public class BookScreen extends Screen {
	private static final int ROW = 20, LIST_Y = 72, MARGIN = 12;

	private enum Tab { BLOCKS, ITEMS, MOBS, SKY }

	/** {@code icon} is empty for mobs and the sky. */
	private record Entry(String key, Component name, ItemStack icon, boolean painted) { }

	/** How many things there are in the game. Counting takes a moment, so it is only done once. */
	private static final int[] TOTALS = {-1, -1, -1, 3};
	private static Tab tab = Tab.BLOCKS;

	private final Set<String> found;
	private final Set<String> finished;
	private final List<Entry> entries = new ArrayList<>();
	private int page;

	public BookScreen(Set<String> found, Set<String> finished) {
		super(Component.literal("Progress Book"));
		this.found = found;
		this.finished = finished;
	}

	@Override
	protected void init() {
		fillEntries();
		page = Math.max(0, Math.min(page, pages() - 1));
		int width = Math.min(80, (this.width - MARGIN * 2) / 4 - 4);
		for (Tab each : Tab.values()) {
			String name = each == Tab.SKY ? "Sky, water" : each.name().charAt(0) + each.name().substring(1).toLowerCase(java.util.Locale.ROOT);
			button(name, MARGIN + each.ordinal() * (width + 4), 24, width, () -> {
				tab = each;
				page = 0;
				rebuildWidgets();
			}).active = each != tab;
		}
		int bottom = height - 24;
		button("<", MARGIN, bottom, 30, () -> turn(-1)).active = page > 0;
		button(">", MARGIN + 34, bottom, 30, () -> turn(1)).active = page < pages() - 1;
		button("Close", this.width - MARGIN - 60, bottom, 60, this::onClose);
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
		return Math.max(1, (entries.size() + rows() * 2 - 1) / (rows() * 2));
	}

	private void fillEntries() {
		entries.clear();
		if (tab == Tab.SKY) {
			add(PaintRules.SKY);
			for (String key : List.of(PaintRules.WATER, PaintRules.LAVA)) {
				if (found.contains(key)) add(key);
			}
		} else {
			for (String key : found) {
				if (tabOf(key) == tab) add(key);
			}
		}
		// Things that still need painting come first.
		entries.sort(Comparator.comparing(Entry::painted).thenComparing(entry -> entry.name().getString()));
		if (TOTALS[tab.ordinal()] < 0) TOTALS[tab.ordinal()] = count(tab);
	}

	private static Tab tabOf(String key) {
		if (key.startsWith(PaintRules.MOB)) return Tab.MOBS;
		if (key.startsWith(PaintRules.ITEM)) return Tab.ITEMS;
		return key.startsWith("fluid/") || key.equals(PaintRules.SKY) ? Tab.SKY : Tab.BLOCKS;
	}

	private void add(String key) {
		boolean painted = finished.contains(key);
		if (key.startsWith(PaintRules.MOB)) {
			var type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(key.substring(PaintRules.MOB.length())));
			entries.add(new Entry(key, Component.translatable(type.getDescriptionId()), ItemStack.EMPTY, painted));
		} else if (key.startsWith(PaintRules.ITEM)) {
			Identifier id = Identifier.parse(key.substring(PaintRules.ITEM.length()));
			List<Identifier> textures = ItemTextures.of(id);
			if (textures.isEmpty()) return;
			ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(id));
			entries.add(new Entry(key, stack.getHoverName(), stack, painted || textures.stream().allMatch(PaintJob::isDrawn)));
		} else if (tabOf(key) == Tab.SKY) {
			String name = key.equals(PaintRules.WATER) ? "Water" : key.equals(PaintRules.LAVA) ? "Lava" : "Sun, moon and clouds";
			entries.add(new Entry(key, Component.literal(name), ItemStack.EMPTY, painted));
		} else {
			var block = BuiltInRegistries.BLOCK.getValue(Identifier.parse(key));
			Set<Identifier> textures = PaintJob.mainTextures(block);
			if (textures.isEmpty()) return;
			entries.add(new Entry(key, block.getName(), new ItemStack(block), painted || textures.stream().allMatch(PaintJob::isDrawn)));
		}
	}

	private static int count(Tab tab) {
		int count = 0;
		if (tab == Tab.BLOCKS) {
			for (var block : BuiltInRegistries.BLOCK) {
				if (!PaintJob.mainTextures(block).isEmpty()) count++;
			}
		} else if (tab == Tab.ITEMS) {
			for (var item : BuiltInRegistries.ITEM) {
				boolean alone = DrawYourWorld.itemKey(item).startsWith(PaintRules.ITEM);
				if (alone && !ItemTextures.of(BuiltInRegistries.ITEM.getKey(item)).isEmpty()) count++;
			}
		} else {
			for (var type : BuiltInRegistries.ENTITY_TYPE) {
				if (type.getCategory() != MobCategory.MISC) count++;
			}
		}
		return count;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.text(font, title.getString(), MARGIN, 8, 0xFFFFFFFF);

		int painted = (int) entries.stream().filter(Entry::painted).count();
		// Villagers and golems are not in the game's list of animals and monsters, so the total can be a little low.
		int total = Math.max(TOTALS[tab.ordinal()], entries.size());
		graphics.text(font, "Painted " + painted + " of " + total + "   Found " + entries.size(), MARGIN, 47, 0xFFFFFFFF);
		int bar = width - MARGIN * 2;
		graphics.fill(MARGIN, 59, MARGIN + bar, 64, 0xFF303848);
		graphics.fill(MARGIN, 59, MARGIN + bar * entries.size() / Math.max(1, total), 64, 0xFF7A8AA8);
		graphics.fill(MARGIN, 59, MARGIN + bar * painted / Math.max(1, total), 64, 0xFF5BD06B);

		if (entries.isEmpty()) graphics.text(font, "Nothing found yet. Go explore!", MARGIN, LIST_Y + 4, 0xFFB0B8C8);
		int hover = at(graphics.mouseX(), graphics.mouseY());
		for (int i = first(); i < Math.min(entries.size(), first() + rows() * 2); i++) {
			Entry entry = entries.get(i);
			int slot = i - first(), x = MARGIN + slot / rows() * (bar / 2), y = LIST_Y + slot % rows() * ROW;
			if (i == hover) graphics.fill(x, y, x + bar / 2 - 4, y + ROW - 1, 0x40FFFFFF);
			if (!entry.icon.isEmpty()) graphics.fakeItem(entry.icon, x + 1, y + 1);
			graphics.fill(x + 20, y + 6, x + 26, y + 12, entry.painted ? 0xFF5BD06B : 0xFFF0B040);
			graphics.text(font, shorten(entry.name.getString(), bar / 2 - 36), x + 30, y + 5, 0xFFFFFFFF);
		}
		graphics.centeredText(font, "Page " + (page + 1) + " of " + pages() + " - click one to paint it", width / 2, height - 19, 0xFFB0B8C8);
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
		return index < entries.size() ? index : -1;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		int index = at(event.x(), event.y());
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || index < 0) return false;
		DrawYourWorldClient.paintFromBook(entries.get(index).key);
		return true;
	}
}
