package drawyourworld.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.Identifier;

import drawyourworld.DrawYourWorld;
import drawyourworld.PaintRules;
import drawyourworld.Picture;

/** Keeps the block and item textures on the graphics card matching the drawings. */
public final class WorldPaint {
	private static final int TEXTURES_PER_TICK = 200;
	private static final int RELOAD_DELAY_TICKS = 40;

	private static final Map<Identifier, TexturePixels.Original> ORIGINALS = new ConcurrentHashMap<>();
	private static final Map<Identifier, Picture> DRAWINGS = new ConcurrentHashMap<>();
	private static final Set<Identifier> WAITING = new LinkedHashSet<>();

	private static final Identifier WATER_FLOW = Identifier.fromNamespaceAndPath("minecraft", "block/water_flow");
	private static final Identifier WATER_OVERLAY = Identifier.fromNamespaceAndPath("minecraft", PaintRules.WATER_OVERLAY);

	/** One loaded texture, before and after it was enlarged. */
	public record Loaded(FrameSize size, NativeImage image, FrameSize newSize, NativeImage newImage) { }

	private static final ThreadLocal<Loaded> LAST_LOADED = new ThreadLocal<>();

	/** The game packs textures into big sheets. These are the ones it has made so far, by name. */
	private static final Map<Identifier, TextureAtlas> SHEETS = new ConcurrentHashMap<>();
	private static final String[] MOVING = {"block/water_still", "block/water_flow", "block/water_overlay", "block/lava_still", "block/lava_flow"};
	private static final int MOVE_TICKS = 3;

	private static volatile boolean active;
	/** Set if changing textures live fails. The slower way, reloading all textures, is used instead. */
	private static boolean liveFailed;
	private static int reloadIn = -1;
	private static int ticks;

	private WorldPaint() { }

	public static boolean isActive() {
		return active;
	}

	public static boolean controls(Identifier texture) {
		return active && isPaintable(texture);
	}

	/** Item textures only count if the item they belong to is known, so nothing is left white for good. */
	public static boolean isPaintable(Identifier texture) {
		return PaintRules.isBlockTexture(texture.getPath()) || PaintRules.isSheetTexture(texture.getPath())
				|| PaintRules.isItemTexture(texture.getPath()) && ItemTextures.owner(texture) != null;
	}

	public static boolean isDrawn(Identifier texture) {
		return DRAWINGS.containsKey(texture);
	}

	public static TexturePixels.Original original(Identifier texture) {
		return ORIGINALS.get(texture);
	}

	public static Set<Identifier> loadedTextures() {
		return ORIGINALS.keySet();
	}

	public static void start() {
		DRAWINGS.clear();
		active = true;
		loadSheetTextures();
		refreshAll();
	}

	public static void stop() {
		if (!active) return;
		active = false;
		DRAWINGS.clear();
		refreshAll();
	}

	/** Chests, paintings, the sun and the moon. Their originals are read straight from the game's files. */
	private static void loadSheetTextures() {
		for (String folder : new String[] {"entity/chest", "painting", "environment/celestial"}) {
			for (Identifier file : TextureFiles.list("textures/" + folder)) {
				String path = file.getPath().substring("textures/".length(), file.getPath().length() - ".png".length());
				TexturePixels.Original original = PaintRules.isSheetTexture(path) ? TextureFiles.read(file) : null;
				if (original != null) ORIGINALS.put(Identifier.fromNamespaceAndPath(file.getNamespace(), path), original);
			}
		}
	}

	public static Picture drawing(Identifier texture) {
		return DRAWINGS.get(texture);
	}

	/** Null removes the drawing. */
	public static void setDrawing(Identifier texture, Picture picture) {
		if (picture == null) {
			DRAWINGS.remove(texture);
			refresh(texture);
			if (texture.equals(WATER_FLOW)) {
				DRAWINGS.remove(WATER_OVERLAY);
				refresh(WATER_OVERLAY);
			}
			return;
		}
		DRAWINGS.put(texture, picture);
		refresh(texture);
		if (texture.equals(WATER_FLOW)) {
			DRAWINGS.put(WATER_OVERLAY, picture);
			refresh(WATER_OVERLAY);
		}
	}

	public static void refreshAll() {
		ORIGINALS.keySet().forEach(WorldPaint::refresh);
	}

	private static void refresh(Identifier texture) {
		if (liveFailed) {
			reloadIn = RELOAD_DELAY_TICKS;
		} else {
			WAITING.add(texture);
		}
	}

	/** Called when the game has rebuilt its block textures, for example after changing resource packs. */
	public static void onAtlasRebuilt(Identifier name, TextureAtlas sheet) {
		SHEETS.put(name, sheet);
		ItemIcons.refresh();
		if (active && !liveFailed) refreshAll();
	}

	/**
	 * Called for each texture the game loads, before it is used. May run on several threads at once. The game asks twice
	 * for each texture, once for the size and once for the image, so the last answer is kept.
	 */
	public static Loaded onTextureLoaded(Identifier texture, FrameSize size, NativeImage image) {
		Loaded last = LAST_LOADED.get();
		if (last != null && (last.size == size || last.newSize == size) && (last.image == image || last.newImage == image)) {
			LAST_LOADED.remove();
			return last;
		}
		Loaded loaded = load(texture, size, image);
		LAST_LOADED.set(loaded);
		return loaded;
	}

	private static Loaded load(Identifier texture, FrameSize size, NativeImage image) {
		String path = texture.getPath();
		boolean wantedHere = PaintRules.isBlockTexture(path) || PaintRules.isItemTexture(path);
		if (!wantedHere || image.format() != NativeImage.Format.RGBA) return new Loaded(size, image, size, image);

		int goal = PaintRules.isRepeated(path) ? Picture.SIZE * 2 : Picture.SIZE;
		boolean canGrow = size.width() == size.height() && size.width() >= 16 && goal % size.width() == 0;
		int times = canGrow ? goal / size.width() : 1;
		int width = image.getWidth(), height = image.getHeight();
		int[] small = new int[width * height];
		boolean seeThrough = false;
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int color = image.getPixel(x, y);
				small[y * width + x] = color;
				seeThrough |= color >>> 24 != 255;
			}
		}
		int bigWidth = width * times, bigHeight = height * times;
		var original = new TexturePixels.Original(bigWidth, bigHeight, size.width() * times, size.height() * times,
				TexturePixels.enlarge(small, width, height, times), seeThrough);
		ORIGINALS.put(texture, original);

		NativeImage big = times == 1 ? image : new NativeImage(image.format(), bigWidth, bigHeight, false);
		int[] shown = wanted(texture, original);
		for (int y = 0; y < bigHeight; y++) {
			for (int x = 0; x < bigWidth; x++) big.setPixel(x, y, shown[y * bigWidth + x]);
		}
		if (times == 1) return new Loaded(size, image, size, image);
		image.close();
		return new Loaded(size, image, new FrameSize(size.width() * times, size.height() * times), big);
	}

	private static int[] wanted(Identifier texture, TexturePixels.Original original) {
		return wanted(texture, original, DRAWINGS.get(texture));
	}

	private static int[] wanted(Identifier texture, TexturePixels.Original original, Picture drawing) {
		if (!controls(texture)) return original.pixels();
		String path = texture.getPath();
		if (drawing == null && PaintRules.isSkyTexture(path)) return TexturePixels.whiteSky(original);
		return TexturePixels.compose(original, drawing, PaintRules.isHiddenOverlay(path), PaintRules.isRepeated(path));
	}

	/** The size to draw at, as {width, height}. Normally 32x32, but big or oblong textures keep their own size. */
	public static int[] canvasSize(Identifier texture) {
		TexturePixels.Original original = ORIGINALS.get(texture);
		int width = original.frameWidth(), height = original.frameHeight();
		boolean normal = PaintRules.isRepeated(texture.getPath()) || width == height && width <= Picture.SIZE;
		if (normal && !PaintRules.isSheetTexture(texture.getPath()) || !Picture.validSize(width, height)) {
			return new int[] {Picture.SIZE, Picture.SIZE};
		}
		return new int[] {width, height};
	}

	/** The picture to start from in the paint screen. */
	public static Picture canvasFor(Identifier texture) {
		Picture shown = DRAWINGS.get(texture);
		if (shown == null) {
			TexturePixels.Original original = ORIGINALS.get(texture);
			int[] frame = TexturePixels.firstFrame(original, wanted(texture, original));
			shown = new Picture(original.frameWidth(), original.frameHeight(), frame);
		}
		int[] size = canvasSize(texture);
		int[] pixels = new int[size[0] * size[1]];
		for (int i = 0; i < pixels.length; i++) pixels[i] = shown.at(i % size[0], i / size[0], size[0], size[1]);
		return new Picture(size[0], size[1], pixels);
	}

	public static void tick(Minecraft client) {
		ticks++;
		if (reloadIn >= 0 && client.gui.screen() == null && reloadIn-- == 0) client.reloadResourcePacks();
		if (liveFailed) return;
		try {
			if (!WAITING.isEmpty()) {
				List<Identifier> batch = WAITING.stream().limit(TEXTURES_PER_TICK).toList();
				batch.forEach(WAITING::remove);
				for (Identifier texture : batch) show(client, texture, DRAWINGS.get(texture));
				ItemIcons.refresh();
			}
			if (active && ticks % MOVE_TICKS == 0) {
				for (String path : MOVING) {
					Identifier texture = Identifier.fromNamespaceAndPath("minecraft", path);
					Picture drawing = DRAWINGS.get(texture);
					if (drawing == null) continue;
					boolean flowing = PaintRules.isRepeated(path);
					// Lava moves slower than water.
					int time = ticks / MOVE_TICKS / (path.contains("lava") ? 4 : 1);
					show(client, texture, TexturePixels.moving(drawing, time, flowing));
				}
			}
		} catch (RuntimeException e) {
			DrawYourWorld.LOGGER.warn("Could not change textures live. Reloading all textures instead, which is slower.", e);
			if (client.player != null) {
				client.player.sendOverlayMessage(net.minecraft.network.chat.Component.literal("Draw Your World is in slow mode: " + e));
			}
			WAITING.clear();
			liveFailed = true;
			reloadIn = RELOAD_DELAY_TICKS;
		}
	}

	/** Puts a texture on every sheet that has it. */
	private static void show(Minecraft client, Identifier texture, Picture drawing) {
		TexturePixels.Original original = ORIGINALS.get(texture);
		if (original == null) return;
		for (Map.Entry<Identifier, TextureAtlas> sheet : SHEETS.entrySet()) {
			TextureAtlasSprite sprite = find(sheet.getKey().getPath(), sheet.getValue(), texture);
			if (sprite == null) continue;
			GpuTextureView view = client.getTextureManager().getTexture(sheet.getKey()).textureView();
			upload(view.texture(), view.getWidth(0), view.getHeight(0), sprite, wanted(texture, original, drawing), original);
		}
	}

	/** Paintings and the sun and moon are listed on their sheet without the folder name. */
	private static TextureAtlasSprite find(String sheet, TextureAtlas atlas, Identifier texture) {
		String path = texture.getPath();
		boolean painting = PaintRules.isPaintingTexture(path), sky = PaintRules.isSkyTexture(path);
		if (painting && !sheet.contains("painting") || sky && !sheet.contains("celestial")) return null;
		TextureAtlasSprite sprite = atlas.getSprite(texture);
		if (sprite.contents().name().equals(texture)) return sprite;
		if (!painting && !sky) return null;
		String shorter = path.substring(painting ? "painting/".length() : "environment/celestial/".length());
		Identifier name = Identifier.fromNamespaceAndPath(texture.getNamespace(), shorter);
		sprite = atlas.getSprite(name);
		return sprite.contents().name().equals(name) ? sprite : null;
	}

	private static void upload(GpuTexture gpu, int atlasWidth, int atlasHeight, TextureAtlasSprite sprite, int[] image,
			TexturePixels.Original original) {
		int width = original.frameWidth(), height = original.frameHeight();
		int x = Math.round(sprite.getU0() * atlasWidth), y = Math.round(sprite.getV0() * atlasHeight);
		int pad = Math.max(0, x - left(sprite, x));
		int mipLevels = mipLevels(sprite.contents());
		int[] pixels = TexturePixels.firstFrame(original, image);

		for (int level = 0; level < mipLevels; level++) {
			int levelPad = pad >> level;
			int w = width + levelPad * 2, h = height + levelPad * 2;
			int[] padded = TexturePixels.pad(pixels, width, height, levelPad);
			ByteBuffer bytes = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
			for (int color : padded) {
				bytes.put((byte) (color >> 16)).put((byte) (color >> 8)).put((byte) color).put((byte) (color >>> 24));
			}
			bytes.flip();
			RenderSystem.getDevice().createCommandEncoder().writeToTexture(gpu, bytes, level, 0,
					(x >> level) - levelPad, (y >> level) - levelPad, w, h);
			if (width == 1 || height == 1) break;
			pixels = TexturePixels.half(pixels, width, height);
			width /= 2;
			height /= 2;
		}
	}

	/** The game keeps one smaller copy of each texture for every distance, so their number is the number of levels. */
	private static int mipLevels(Object contents) {
		for (Class<?> c = contents.getClass(); c != null; c = c.getSuperclass()) {
			for (Field field : c.getDeclaredFields()) {
				if (field.getType() != NativeImage[].class) continue;
				try {
					field.setAccessible(true);
					return ((NativeImage[]) field.get(contents)).length;
				} catch (ReflectiveOperationException e) {
					throw new IllegalStateException("Can't read texture levels", e);
				}
			}
		}
		return 1;
	}

	/** Where the texture's border starts. Without this only the border is missed, so a failure is fine. */
	private static int left(TextureAtlasSprite sprite, int otherwise) {
		try {
			Method method = TextureAtlasSprite.class.getMethod("getX");
			return (int) method.invoke(sprite);
		} catch (ReflectiveOperationException | RuntimeException e) {
			return otherwise;
		}
	}
}
