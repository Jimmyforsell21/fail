package drawyourworld.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.mojang.blaze3d.platform.InputConstants;
import org.joml.Matrix3x2f;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;

import drawyourworld.Payloads;
import drawyourworld.Picture;

public class PaintScreen extends Screen {
	/** Shapes with more pixels than this are drawn a row at a time, to keep the game fast. */
	private static final int MAX_CELLS = 9000;
	private static final int[] BRUSHES = {1, 2, 3, 4, 6, 8};
	private static final int LEFT = 8, TOP = 24;
	private static final int WHEEL = 42;
	private static final int BAR_Y = TOP + WHEEL * 2 + 6, BAR_H = 10;
	private static final int HEX_Y = BAR_Y + BAR_H + 4;
	private static final int RECENT_Y = HEX_Y + 20, RECENT = 10;
	private static final int TOOLS_X = LEFT + WHEEL * 2 + 6, TOOL_W = 48, GAP = 2;
	private static final int VIEW_X = TOOLS_X + TOOL_W * 2 + GAP + 6;
	private static final int PALETTE_Y = RECENT_Y + 14, SWATCH = 11, COLUMNS = 16, SWATCH_Y = PALETTE_Y + 18;
	private static final Palettes PALETTES = new Palettes(FabricLoader.getInstance().getConfigDir().resolve("drawyourworld-colors.txt"));
	/** Remembered between paint screens. Starts on the first ready-made palette. */
	private static int paletteIndex = 5;

	private enum Tool { BRUSH, ERASER, FILL, PICKER, DARKEN, LIGHTEN, COPY, PASTE }

	private enum Drag { NONE, PAINT, TURN, WHEEL, BAR }

	private enum MirrorMode {
		OFF("off", false, false), ACROSS("|", true, false), DOWN("--", false, true), BOTH("+", true, true);

		final String label;
		final Canvas.Mirror mirror;

		MirrorMode(String label, boolean across, boolean down) {
			this.label = label;
			this.mirror = new Canvas.Mirror(across, down);
		}
	}

	private final PaintJob job;
	private final int waiting;
	private final Runnable skipAll;
	private final Canvas canvas = new Canvas();
	/** What was in the world before this screen changed it, to put back if the player cancels. */
	private final Map<Identifier, Picture> before = new HashMap<>();

	private final List<Palettes.Palette> palettes;

	private Tool tool = Tool.BRUSH;
	private MirrorMode mirror = MirrorMode.OFF;
	private Drag drag = Drag.NONE;
	private int brush = 1;
	private int page;
	private float hue = 0.3f, saturation = 0.6f, brightness = 1;
	private Shape.Hit last;
	private EditBox hexBox;
	private boolean settingHex;
	private boolean done;
	private String message;

	/** @param waiting how many more things are waiting to be painted after this one */
	public PaintScreen(PaintJob job, int waiting, Runnable skipAll) {
		super(job.name());
		this.job = job;
		this.waiting = waiting;
		this.skipAll = skipAll;
		job.pictures().forEach((texture, picture) -> canvas.add(texture, picture, job.seeThrough().contains(texture)));
		palettes = PALETTES.with(job.pictures().values());
	}

	@Override
	protected void init() {
		int row = TOP;
		for (Tool each : Tool.values()) {
			int column = each.ordinal() % 2;
			String name = each.name().charAt(0) + each.name().substring(1).toLowerCase(Locale.ROOT);
			Button button = button(name, TOOLS_X + column * (TOOL_W + GAP), row, TOOL_W, () -> {
				tool = each;
				message = null;
				rebuildWidgets();
			});
			button.active = each != tool;
			row += column * 20;
		}
		row += 6;
		button("Size " + brush, TOOLS_X, row, TOOL_W, () -> {
			brush = BRUSHES[(Arrays.binarySearch(BRUSHES, brush) + 1) % BRUSHES.length];
			rebuildWidgets();
		});
		button("Mirror " + mirror.label, TOOLS_X + TOOL_W + GAP, row, TOOL_W + 6, () -> {
			mirror = MirrorMode.values()[(mirror.ordinal() + 1) % MirrorMode.values().length];
			rebuildWidgets();
		});
		button("Undo", TOOLS_X, row + 20, TOOL_W, () -> preview(canvas.undo()));
		button("Redo", TOOLS_X + TOOL_W + GAP, row + 20, TOOL_W, () -> preview(canvas.redo()));

		hexBox = new EditBox(font, LEFT + 16, HEX_Y, 60, 14, Component.literal("Color code"));
		hexBox.setMaxLength(7);
		hexBox.setResponder(text -> {
			Integer typed = settingHex ? null : Canvas.parseHex(text);
			if (typed != null) setColor(typed, false);
		});
		addRenderableWidget(hexBox);
		showHex();

		small("<", LEFT, 14, () -> turnPalette(-1));
		small(">", LEFT + 100, 14, () -> turnPalette(1));
		small("Save color", LEFT + 118, 70, this::saveColor);

		int bottom = height - 24;
		button("Done", width - 68, bottom, 60, this::finish);
		button("Later", width - 132, bottom, 60, this::onClose);
		int pages = job.pages().size();
		if (pages > 1) {
			button("Part " + (page + 1) + "/" + pages, width - 206, bottom, 70, () -> {
				page = (page + 1) % pages;
				rebuildWidgets();
			});
		}
		if (waiting > 0) {
			button("Skip all " + (waiting + 1), LEFT, bottom, 80, () -> {
				skipAll.run();
				onClose();
			});
		}
	}

	private Button button(String text, int x, int y, int w, Runnable action) {
		return addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, w, 18).build());
	}

	private void small(String text, int x, int w, Runnable action) {
		addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, PALETTE_Y, w, 14).build());
	}

	private Palettes.Palette palette() {
		return palettes.get(paletteIndex);
	}

	private void turnPalette(int by) {
		paletteIndex = Math.floorMod(paletteIndex + by, palettes.size());
		message = null;
	}

	/** Saves to the player's palette that is open, or to their first one. */
	private void saveColor() {
		if (!palette().own()) paletteIndex = 0;
		message = PALETTES.save(palette(), color()) ? "Saved! Right-click it to remove it"
				: palette().colors().contains(color()) ? "You already saved this color" : "This palette is full";
	}

	/** The palette color under the mouse, or -1. */
	private int swatchAt(double x, double y) {
		int column = (int) Math.floor((x - LEFT) / SWATCH), row = (int) Math.floor((y - SWATCH_Y) / SWATCH);
		if (column < 0 || column >= COLUMNS || row < 0) return -1;
		int index = row * COLUMNS + column;
		return index < palette().colors().size() ? index : -1;
	}

	/** Shows a picture in the world right away, for this player only. Friends see it after Done. */
	private void preview(String texture) {
		if (texture == null) return;
		Identifier id = Identifier.parse(texture);
		if (!before.containsKey(id)) before.put(id, Drawings.get(id));
		Picture picture = canvas.get(texture);
		Drawings.set(id, new Picture(picture.width(), picture.height(), picture.pixels().clone()));
	}

	private void finish() {
		done = true;
		for (String texture : canvas.textures()) {
			// Also sends untouched pictures the first time, so something left white counts as finished.
			if (canvas.changed().contains(texture) || !PaintJob.isDrawn(Identifier.parse(texture))) {
				preview(texture);
				ClientPlayNetworking.send(new Payloads.Submit(job.key(), texture, canvas.get(texture)));
			}
		}
		onClose();
	}

	@Override
	public void removed() {
		PALETTES.store();
		if (!done) before.forEach(Drawings::set);
		super.removed();
	}

	private float centerX() {
		return (VIEW_X + width - 8) / 2f;
	}

	private float centerY() {
		return (TOP + height - 44) / 2f;
	}

	private Shape shape() {
		return job.pages().get(page);
	}

	private float shapeScale() {
		return Math.max(20, Math.min(width - 8 - VIEW_X, height - 44 - TOP) / 1.75f);
	}

	private Shape.Hit pick(double x, double y) {
		return shape().pick(x, y, centerX(), centerY(), shapeScale());
	}

	private int color() {
		return Canvas.hsv(hue, saturation, brightness);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		String heading = title.getString() + (shape().name == null ? "" : " - " + shape().name);
		graphics.text(font, heading, LEFT, 8, 0xFFFFFFFF);
		drawColors(graphics);

		graphics.fill(VIEW_X, TOP, width - 8, height - 44, 0x60101830);
		Shape.Hit hover = pick(graphics.mouseX(), graphics.mouseY());
		drawShape(graphics, hover);

		String hint = message != null ? message : tool == Tool.COPY ? "Click a side to copy it" : tool == Tool.PASTE ? "Click a side to paste"
				: hover == null ? "Drag outside to turn it" : hover.quad().label() + " - " + (hover.x() + 1) + ", " + (hover.y() + 1);
		graphics.centeredText(font, hint, (int) centerX(), height - 38, 0xFFFFFFFF);
	}

	private void drawColors(GuiGraphicsExtractor graphics) {
		for (int y = -WHEEL; y < WHEEL; y += 2) {
			for (int x = -WHEEL; x < WHEEL; x += 2) {
				float distance = (float) Math.sqrt((x + 1) * (x + 1) + (y + 1) * (y + 1)) / WHEEL;
				if (distance > 1) continue;
				float angle = (float) (Math.atan2(y + 1, x + 1) / (Math.PI * 2));
				int px = LEFT + WHEEL + x, py = TOP + WHEEL + y;
				graphics.fill(px, py, px + 2, py + 2, Canvas.hsv(angle, distance, brightness));
			}
		}
		int dotX = LEFT + WHEEL + Math.round((float) Math.cos(hue * Math.PI * 2) * saturation * WHEEL);
		int dotY = TOP + WHEEL + Math.round((float) Math.sin(hue * Math.PI * 2) * saturation * WHEEL);
		graphics.fill(dotX - 3, dotY - 3, dotX + 3, dotY + 3, 0xFF000000);
		graphics.fill(dotX - 2, dotY - 2, dotX + 2, dotY + 2, color());

		for (int x = 0; x < WHEEL * 2; x += 2) {
			graphics.fill(LEFT + x, BAR_Y, LEFT + x + 2, BAR_Y + BAR_H, Canvas.hsv(hue, saturation, x / (WHEEL * 2f - 2)));
		}
		int mark = LEFT + Math.round(brightness * (WHEEL * 2 - 2));
		graphics.fill(mark, BAR_Y - 1, mark + 2, BAR_Y + BAR_H + 1, 0xFFFFFFFF);

		graphics.fill(LEFT, HEX_Y, LEFT + 14, HEX_Y + 14, color());
		for (int i = 0; i < PALETTES.recent.size(); i++) {
			int x = LEFT + i * RECENT;
			graphics.fill(x, RECENT_Y, x + RECENT - 1, RECENT_Y + RECENT - 1, PALETTES.recent.get(i));
		}

		graphics.centeredText(font, palette().name(), LEFT + 57, PALETTE_Y + 3, 0xFFFFFFFF);
		List<Integer> colors = palette().colors();
		if (colors.isEmpty()) graphics.text(font, "Click Save color to add one", LEFT, SWATCH_Y + 2, 0xFFD0D8E8);
		int over = swatchAt(graphics.mouseX(), graphics.mouseY());
		for (int i = 0; i < colors.size(); i++) {
			int x = LEFT + i % COLUMNS * SWATCH, y = SWATCH_Y + i / COLUMNS * SWATCH;
			if (i == over) graphics.fill(x - 1, y - 1, x + SWATCH, y + SWATCH, 0xFFFFFFFF);
			graphics.fill(x, y, x + SWATCH - 1, y + SWATCH - 1, colors.get(i));
		}
	}

	/** One pixel of a side, with how close it is to the viewer. */
	private record Cell(Shape.Placed placed, int x, int y, float depth) { }

	private void drawShape(GuiGraphicsExtractor graphics, Shape.Hit hover) {
		List<Shape.Placed> sides = shape().place(centerX(), centerY(), shapeScale());
		int cells = sides.stream().mapToInt(side -> side.quad().width() * side.quad().height()).sum();
		if (shape().simple || cells > MAX_CELLS) {
			sides.sort(Comparator.comparingDouble(side -> side.depthAt(side.quad().width() / 2f, side.quad().height() / 2f)));
			for (Shape.Placed side : sides) drawSide(graphics, side, hover);
			return;
		}
		// Mobs have parts in front of other parts, so draw every pixel from the furthest to the closest.
		List<Cell> all = new ArrayList<>(cells);
		for (Shape.Placed side : sides) {
			for (int y = 0; y < side.quad().height(); y++) {
				for (int x = 0; x < side.quad().width(); x++) all.add(new Cell(side, x, y, side.depthAt(x + 0.5f, y + 0.5f)));
			}
		}
		all.sort(Comparator.comparingDouble(Cell::depth));
		for (Cell cell : all) {
			int color = shown(cell.placed, cell.x, cell.y, hover);
			if (color == 0) continue;
			enter(graphics, cell.placed);
			graphics.fill(cell.x, cell.y, cell.x + 1, cell.y + 1, color);
			graphics.pose().popMatrix();
		}
	}

	private static void enter(GuiGraphicsExtractor graphics, Shape.Placed side) {
		float[] m = side.m();
		graphics.pose().pushMatrix();
		graphics.pose().mul(new Matrix3x2f(m[0], m[1], m[2], m[3], m[4], m[5]));
	}

	private void drawSide(GuiGraphicsExtractor graphics, Shape.Placed side, Shape.Hit hover) {
		int width = side.quad().width(), height = side.quad().height();
		enter(graphics, side);
		// A solid layer underneath, so no background shows through between pixels.
		if (shape().simple) graphics.fill(0, 0, width, height, shown(side, 0, 0, null));
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; ) {
				int color = shown(side, x, y, hover);
				int end = x + 1;
				while (end < width && shown(side, end, y, hover) == color) end++;
				if (color != 0) graphics.fill(x, y, end, y + 1, color);
				x = end;
			}
		}
		graphics.pose().popMatrix();
	}

	/** The shaded color of a pixel. Clear pixels are a grey checkerboard on flat shapes and cubes, and nothing on models. */
	private int shown(Shape.Placed side, int x, int y, Shape.Hit hover) {
		Shape.Quad quad = side.quad();
		Picture picture = canvas.get(quad.texture());
		int px = quad.x() + side.column(x), py = quad.y() + y;
		int color = picture.pixels()[Math.floorMod(py, picture.height()) * picture.width() + Math.floorMod(px, picture.width())];
		float shade = quad.shade();
		if (hover != null && hover.quad() == quad && hover.x() == px && hover.y() == py) {
			shade *= 0.5f;
		} else if (color >>> 24 < 26 && !shape().simple) {
			return 0;
		}
		if (color >>> 24 < 26) color = (px + py) % 2 == 0 ? 0xFF8A8F9C : 0xFF70757F;
		int r = (int) ((color >> 16 & 255) * shade), g = (int) ((color >> 8 & 255) * shade), b = (int) ((color & 255) * shade);
		return 0xFF000000 | r << 16 | g << 8 | b;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		setFocused(null);
		double x = event.x(), y = event.y();
		last = null;
		message = null;

		int swatch = swatchAt(x, y);
		if (swatch >= 0) {
			if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
				setColor(palette().colors().get(swatch), true);
			} else {
				PALETTES.remove(palette(), swatch);
			}
			return true;
		}
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
			drag = Drag.TURN;
			return true;
		}
		if (Math.hypot(x - LEFT - WHEEL, y - TOP - WHEEL) <= WHEEL) {
			drag = Drag.WHEEL;
		} else if (x >= LEFT && x < LEFT + WHEEL * 2 && y >= BAR_Y && y < BAR_Y + BAR_H) {
			drag = Drag.BAR;
		} else if (y >= RECENT_Y && y < RECENT_Y + RECENT && x >= LEFT && x < LEFT + PALETTES.recent.size() * RECENT) {
			setColor(PALETTES.recent.get((int) (x - LEFT) / RECENT), true);
			return true;
		} else if (x >= VIEW_X) {
			Shape.Hit hit = pick(x, y);
			if (hit == null) {
				drag = Drag.TURN;
				return true;
			}
			if (useOnce(hit)) return true;
			canvas.beginStroke(hit.quad().texture());
			if (tool == Tool.BRUSH) remember(color());
			drag = Drag.PAINT;
		} else {
			return false;
		}
		dragTo(x, y);
		return true;
	}

	/** Tools that work with a single click. Returns false for brushes. */
	private boolean useOnce(Shape.Hit hit) {
		String texture = hit.quad().texture();
		Picture picture = canvas.get(texture);
		int px = Math.floorMod(hit.x(), picture.width()), py = Math.floorMod(hit.y(), picture.height());
		int[] area = area(hit.quad(), picture);
		switch (tool) {
			case PICKER -> {
				int picked = picture.pixels()[py * picture.width() + px];
				if (picked >>> 24 != 0) setColor(picked, true);
				tool = Tool.BRUSH;
				rebuildWidgets();
			}
			case FILL -> {
				canvas.beginStroke(texture);
				remember(color());
				canvas.fill(texture, px, py, color(), area);
				preview(texture);
			}
			case COPY -> {
				canvas.copy(texture, area);
				tool = Tool.PASTE;
				message = "Copied! Now click a side to paste";
				rebuildWidgets();
			}
			case PASTE -> {
				if (canvas.paste(texture, area)) {
					preview(texture);
				} else {
					message = "Copy a side first";
				}
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (drag == Drag.NONE) return super.mouseDragged(event, dx, dy);
		if (drag == Drag.TURN) {
			shape().turn(dx, dy);
		} else {
			dragTo(event.x(), event.y());
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (drag == Drag.PAINT && last != null) preview(last.quad().texture());
		drag = Drag.NONE;
		last = null;
		return super.mouseReleased(event);
	}

	private void dragTo(double x, double y) {
		switch (drag) {
			case WHEEL -> {
				double rx = x - LEFT - WHEEL, ry = y - TOP - WHEEL;
				hue = (float) (Math.atan2(ry, rx) / (Math.PI * 2));
				hue -= (float) Math.floor(hue);
				saturation = (float) Math.min(1, Math.hypot(rx, ry) / WHEEL);
				showHex();
			}
			case BAR -> {
				brightness = (float) Math.max(0, Math.min(1, (x - LEFT) / (WHEEL * 2 - 2)));
				showHex();
			}
			case PAINT -> {
				Shape.Hit hit = pick(x, y);
				if (hit == null) {
					if (last != null) preview(last.quad().texture());
					last = null;
					return;
				}
				String texture = hit.quad().texture();
				boolean sameSide = last != null && last.quad() == hit.quad();
				// Dragging onto a side with a different picture starts a new undo step.
				if (last != null && !last.quad().texture().equals(texture)) {
					preview(last.quad().texture());
					canvas.beginStroke(texture);
				}
				Canvas.Ink ink = switch (tool) {
					case ERASER -> Canvas.solid(canvas.eraserColor(texture));
					case DARKEN -> canvas.shade(true);
					case LIGHTEN -> canvas.shade(false);
					default -> Canvas.solid(color());
				};
				Shape.Hit from = sameSide ? last : hit;
				canvas.line(texture, from.x(), from.y(), hit.x(), hit.y(), brush, ink, area(hit.quad(), canvas.get(texture)), mirror.mirror);
				last = hit;
			}
			default -> { }
		}
	}

	/** The part of the picture that one side uses, so big brushes do not spill onto other parts of a mob. */
	private static int[] area(Shape.Quad quad, Picture picture) {
		int x = Math.max(0, quad.x()), y = Math.max(0, quad.y());
		return new int[] {x, y, Math.min(quad.width(), picture.width() - x), Math.min(quad.height(), picture.height() - y)};
	}

	private void setColor(int color, boolean updateBox) {
		float[] hsv = Canvas.toHsv(color);
		hue = hsv[0];
		saturation = hsv[1];
		brightness = hsv[2];
		if (updateBox) showHex();
	}

	private void showHex() {
		settingHex = true;
		hexBox.setValue(String.format(Locale.ROOT, "#%06X", color() & 0xFFFFFF));
		settingHex = false;
	}

	private static void remember(int color) {
		PALETTES.use(color);
	}
}
