package drawyourworld.client;

import java.util.ArrayList;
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

import drawyourworld.PaintStore;
import drawyourworld.Payloads;

public class PaintScreen extends Screen {
	private static final int SIZE = PaintStore.SIZE;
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

	private final String block;
	private final BlockTextures textures;
	private final Canvas canvas = new Canvas();
	private final CubeView cube = new CubeView();

	private Tool tool = Tool.BRUSH;
	private Drag drag = Drag.NONE;
	private int brush = 1;
	private int page;
	private float hue = 0.3f, saturation = 0.6f, brightness = 1;
	private int[] last;

	public PaintScreen(String block, Component name, BlockTextures textures) {
		super(name);
		this.block = block;
		this.textures = textures;
		for (Identifier[] sides : textures.pages()) {
			for (Identifier side : sides) {
				if (canvas.get(side.toString()) == null) {
					canvas.add(side.toString(), WorldPaint.canvasFor(side), WorldPaint.original(side).seeThrough());
				}
			}
		}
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
			brush = brush % 4 + 1;
			rebuildWidgets();
		});
		button("Undo", TOOLS_X, y + 20, TOOLS_W, canvas::undo);

		int bottom = height - 24;
		button("Done", width - 68, bottom, 60, this::finish);
		button("Later", width - 132, bottom, 60, this::onClose);
		int pages = textures.pages().size();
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
			// Also sends untouched sides the first time, so a block left white counts as finished.
			if (canvas.changed().contains(texture) || !WorldPaint.isDrawn(Identifier.parse(texture))) {
				ClientPlayNetworking.send(new Payloads.Submit(block, texture, canvas.get(texture)));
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

	private float cubeScale() {
		return Math.max(20, Math.min(width - 8 - VIEW_X, height - 44 - TOP) / 1.75f);
	}

	private int[] pick(double x, double y) {
		return cube.pick(x, y, centerX(), centerY(), cubeScale(), SIZE);
	}

	private String texture(int face) {
		return textures.pages().get(page)[face].toString();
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
		int[] hover = pick(graphics.mouseX(), graphics.mouseY());
		for (int face = 0; face < 6; face++) drawFace(graphics, face, hover);

		String hint = hover == null ? "Click to paint - drag outside the cube to turn it"
				: CubeView.NAMES[hover[0]] + " - " + (hover[1] + 1) + ", " + (hover[2] + 1);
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

	private void drawFace(GuiGraphicsExtractor graphics, int face, int[] hover) {
		float[] m = cube.project(face, centerX(), centerY(), cubeScale(), SIZE);
		if (m == null) return;
		int[] pixels = canvas.get(texture(face));
		float shade = CubeView.shade(face);
		graphics.pose().pushMatrix();
		graphics.pose().mul(new Matrix3x2f(m[0], m[1], m[2], m[3], m[4], m[5]));
		// A solid layer underneath, so no background shows through between pixels.
		graphics.fill(0, 0, SIZE, SIZE, shown(pixels, 0, 0, shade));
		for (int y = 0; y < SIZE; y++) {
			for (int x = 0; x < SIZE; ) {
				int color = shown(pixels, x, y, shade);
				int end = x + 1;
				while (end < SIZE && shown(pixels, end, y, shade) == color) end++;
				graphics.fill(x, y, end, y + 1, color);
				x = end;
			}
		}
		if (hover != null && hover[0] == face) {
			graphics.fill(hover[1], hover[2], hover[1] + 1, hover[2] + 1, 0x80000000);
		}
		graphics.pose().popMatrix();
	}

	/** See-through pixels are shown as a grey checkerboard. */
	private static int shown(int[] pixels, int x, int y, float shade) {
		int color = pixels[y * SIZE + x];
		if (color >>> 24 < 26) color = (x + y) % 2 == 0 ? 0xFF8A8F9C : 0xFF70757F;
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
			int[] hit = pick(x, y);
			if (hit == null) {
				drag = Drag.TURN;
				return true;
			}
			if (tool == Tool.PICKER) {
				int picked = canvas.get(texture(hit[0]))[hit[2] * SIZE + hit[1]];
				if (picked >>> 24 != 0) setColor(picked);
				tool = Tool.BRUSH;
				rebuildWidgets();
				return true;
			}
			canvas.beginStroke(texture(hit[0]));
			if (tool != Tool.ERASER) remember(color());
			if (tool == Tool.FILL) {
				canvas.fill(texture(hit[0]), hit[1], hit[2], color());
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
			cube.turn(dx, dy);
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
				int[] hit = pick(x, y);
				if (hit == null) {
					last = null;
					return;
				}
				String texture = texture(hit[0]);
				boolean sameFace = last != null && last[0] == hit[0];
				// Dragging onto another side starts a new undo step for that side's picture.
				if (last != null && !texture(last[0]).equals(texture)) canvas.beginStroke(texture);
				int color = tool == Tool.ERASER ? canvas.eraserColor(texture) : color();
				canvas.line(texture, sameFace ? last[1] : hit[1], sameFace ? last[2] : hit[2], hit[1], hit[2], brush, color);
				last = hit;
			}
			default -> { }
		}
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
