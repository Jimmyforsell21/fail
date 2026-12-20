package drawyourworld.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.platform.InputConstants;
import org.joml.Matrix3x2f;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import drawyourworld.Payloads;
import drawyourworld.Picture;

public class PaintScreen extends Screen {
	/** Shapes with more pixels than this are drawn a row at a time, to keep the game fast. */
	private static final int MAX_CELLS = 9000;
	private static final int[] BRUSHES = {1, 2, 3, 4, 6, 8};
	private static final int LEFT = 8, TOP = 24;
	private static final int WHEEL = 42;
	private static final int BAR_Y = TOP + WHEEL * 2 + 6, BAR_H = 10;
	private static final int RECENT_Y = BAR_Y + BAR_H + 18, RECENT = 10;
	private static final int TOOLS_X = LEFT + WHEEL * 2 + 8, TOOLS_W = 54;
	private static final int VIEW_X = TOOLS_X + TOOLS_W + 8;
	/** Colors remembered between paint screens. */
	private static final List<Integer> RECENTS = new ArrayList<>();

	private enum Tool { BRUSH, ERASER, FILL, PICKER }

	private enum Drag { NONE, PAINT, TURN, WHEEL, BAR }

	private final PaintJob job;
	private final int waiting;
	private final Runnable skipAll;
	private final Canvas canvas = new Canvas();

	private Tool tool = Tool.BRUSH;
	private Drag drag = Drag.NONE;
	private int brush = 1;
	private int page;
	private float hue = 0.3f, saturation = 0.6f, brightness = 1;
	private Shape.Hit last;

	/** @param waiting how many more things are waiting to be painted after this one */
	public PaintScreen(PaintJob job, int waiting, Runnable skipAll) {
		super(job.name());
		this.job = job;
		this.waiting = waiting;
		this.skipAll = skipAll;
		job.pictures().forEach((texture, picture) -> canvas.add(texture, picture, job.seeThrough().contains(texture)));
	}

	@Override
	protected void init() {
		int y = TOP;
		for (Tool each : Tool.values()) {
			button(label(each), TOOLS_X, y, TOOLS_W, () -> {
				tool = each;
				rebuildWidgets();
			});
			y += 20;
		}
		button("Size: " + brush, TOOLS_X, y, TOOLS_W, () -> {
			brush = BRUSHES[(Arrays.binarySearch(BRUSHES, brush) + 1) % BRUSHES.length];
			rebuildWidgets();
		});
		button("Undo", TOOLS_X, y + 20, TOOLS_W, canvas::undo);
		if (waiting > 0) {
			button("Skip all " + (waiting + 1), LEFT, height - 24, 80, () -> {
				skipAll.run();
				onClose();
			});
		}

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
	}

	private String label(Tool each) {
		String name = each.name().charAt(0) + each.name().substring(1).toLowerCase(Locale.ROOT);
		return each == tool ? "> " + name : name;
	}

	private void button(String text, int x, int y, int w, Runnable action) {
		addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, w, 18).build());
	}

	private void finish() {
		for (String texture : canvas.textures()) {
			// Also sends untouched pictures the first time, so something left white counts as finished.
			if (canvas.changed().contains(texture) || !PaintJob.isDrawn(Identifier.parse(texture))) {
				ClientPlayNetworking.send(new Payloads.Submit(job.key(), texture, canvas.get(texture)));
			}
		}
		onClose();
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
		graphics.text(font, title.getString(), LEFT, 8, 0xFFFFFFFF);
		drawColors(graphics);

		graphics.fill(VIEW_X, TOP, width - 8, height - 44, 0x60101830);
		Shape.Hit hover = pick(graphics.mouseX(), graphics.mouseY());
		drawShape(graphics, hover);

		String hint = hover == null ? "Drag outside it to turn it"
				: hover.quad().label() + " - " + (hover.x() + 1) + ", " + (hover.y() + 1);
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

		graphics.fill(LEFT, BAR_Y + BAR_H + 4, LEFT + 12, BAR_Y + BAR_H + 14, color());
		graphics.text(font, String.format(Locale.ROOT, "#%06X", color() & 0xFFFFFF), LEFT + 16, BAR_Y + BAR_H + 5, 0xFFFFFFFF);
		for (int i = 0; i < RECENTS.size(); i++) {
			int x = LEFT + i * RECENT;
			graphics.fill(x, RECENT_Y, x + RECENT - 1, RECENT_Y + RECENT - 1, RECENTS.get(i));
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

	/** The shaded color of a pixel. Clear pixels are a grey checkerboard on blocks and items, and nothing on mobs. */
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
		double x = event.x(), y = event.y();
		last = null;

		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
			drag = Drag.TURN;
			return true;
		}
		if (Math.hypot(x - LEFT - WHEEL, y - TOP - WHEEL) <= WHEEL) {
			drag = Drag.WHEEL;
		} else if (x >= LEFT && x < LEFT + WHEEL * 2 && y >= BAR_Y && y < BAR_Y + BAR_H) {
			drag = Drag.BAR;
		} else if (y >= RECENT_Y && y < RECENT_Y + RECENT && x >= LEFT && x < LEFT + RECENTS.size() * RECENT) {
			setColor(RECENTS.get((int) (x - LEFT) / RECENT));
			return true;
		} else if (x >= VIEW_X) {
			Shape.Hit hit = pick(x, y);
			if (hit == null) {
				drag = Drag.TURN;
				return true;
			}
			String texture = hit.quad().texture();
			Picture picture = canvas.get(texture);
			int px = Math.floorMod(hit.x(), picture.width()), py = Math.floorMod(hit.y(), picture.height());
			if (tool == Tool.PICKER) {
				int picked = picture.pixels()[py * picture.width() + px];
				if (picked >>> 24 != 0) setColor(picked);
				tool = Tool.BRUSH;
				rebuildWidgets();
				return true;
			}
			canvas.beginStroke(texture);
			if (tool != Tool.ERASER) remember(color());
			if (tool == Tool.FILL) {
				canvas.fill(texture, px, py, color(), area(hit.quad(), picture));
				return true;
			}
			drag = Drag.PAINT;
		} else {
			return false;
		}
		dragTo(x, y);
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
			}
			case BAR -> brightness = (float) Math.max(0, Math.min(1, (x - LEFT) / (WHEEL * 2 - 2)));
			case PAINT -> {
				Shape.Hit hit = pick(x, y);
				if (hit == null) {
					last = null;
					return;
				}
				String texture = hit.quad().texture();
				boolean sameSide = last != null && last.quad() == hit.quad();
				// Dragging onto a side with a different picture starts a new undo step.
				if (last != null && !last.quad().texture().equals(texture)) canvas.beginStroke(texture);
				int color = tool == Tool.ERASER ? canvas.eraserColor(texture) : color();
				Shape.Hit from = sameSide ? last : hit;
				canvas.line(texture, from.x(), from.y(), hit.x(), hit.y(), brush, color, area(hit.quad(), canvas.get(texture)));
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

	private void setColor(int color) {
		float[] hsv = Canvas.toHsv(color);
		hue = hsv[0];
		saturation = hsv[1];
		brightness = hsv[2];
	}

	private static void remember(int color) {
		RECENTS.remove((Integer) color);
		RECENTS.add(0, color);
		if (RECENTS.size() > 8) RECENTS.remove(8);
	}
}
