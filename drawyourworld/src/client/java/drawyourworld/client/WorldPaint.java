package drawyourworld.client;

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
import net.minecraft.data.AtlasIds;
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

	private static volatile boolean active;
	/** Set if changing textures live fails. The slower way, reloading all textures, is used instead. */
	private static boolean liveFailed;
	private static int reloadIn = -1;

	private WorldPaint() { }

	public static boolean isActive() {
		return active;
	}

	public static boolean controls(Identifier texture) {
		return active && isPaintable(texture);
	}

	/** Item textures only count if the item they belong to is known, so nothing is left white for good. */
	public static boolean isPaintable(Identifier texture) {
		return PaintRules.isBlockTexture(texture.getPath())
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
		refreshAll();
	}

	public static void stop() {
		if (!active) return;
		active = false;
		DRAWINGS.clear();
		refreshAll();
	}

	public static void setDrawing(Identifier texture, Picture picture) {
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
	public static void onAtlasRebuilt() {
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
		if (!controls(texture)) return original.pixels();
		String path = texture.getPath();
		return TexturePixels.compose(original, DRAWINGS.get(texture), PaintRules.isHiddenOverlay(path), PaintRules.isRepeated(path));
	}

	/** The picture to start from in the paint screen. */
	public static Picture canvasFor(Identifier texture) {
		Picture shown = DRAWINGS.get(texture);
		if (shown == null) {
			TexturePixels.Original original = ORIGINALS.get(texture);
			int[] frame = TexturePixels.firstFrame(original, wanted(texture, original));
			shown = new Picture(original.frameWidth(), original.frameHeight(), frame);
		}
		int[] pixels = new int[Picture.SIZE * Picture.SIZE];
		for (int i = 0; i < pixels.length; i++) {
			pixels[i] = shown.at(i % Picture.SIZE, i / Picture.SIZE, Picture.SIZE, Picture.SIZE);
		}
		return new Picture(Picture.SIZE, Picture.SIZE, pixels);
	}

	public static void tick(Minecraft client) {
		if (reloadIn >= 0 && client.gui.screen() == null && reloadIn-- == 0) client.reloadResourcePacks();
		if (WAITING.isEmpty()) return;

		try {
			List<Identifier> batch = WAITING.stream().limit(TEXTURES_PER_TICK).toList();
			batch.forEach(WAITING::remove);
			update(client, AtlasIds.BLOCKS, TextureAtlas.LOCATION_BLOCKS, batch);
			update(client, AtlasIds.ITEMS, TextureAtlas.LOCATION_ITEMS, batch);
		} catch (ReflectiveOperationException | RuntimeException e) {
			DrawYourWorld.LOGGER.warn("Could not change textures live. Reloading all textures instead, which is slower.", e);
			WAITING.clear();
			liveFailed = true;
			reloadIn = RELOAD_DELAY_TICKS;
		}
	}

	/** The game packs textures into big sheets. Blocks and items have separate ones. */
	private static void update(Minecraft client, Identifier sheet, Identifier sheetTexture, List<Identifier> textures)
			throws ReflectiveOperationException {
		TextureAtlas atlas = client.getAtlasManager().getAtlasOrThrow(sheet);
		GpuTextureView view = client.getTextureManager().getTexture(sheetTexture).textureView();
		GpuTexture gpu = view.texture();
		int mipLevels = callInt(gpu, "getMipLevels");
		for (Identifier texture : textures) {
			TextureAtlasSprite sprite = atlas.getSprite(texture);
			TexturePixels.Original original = ORIGINALS.get(texture);
			if (original != null && sprite.contents().name().equals(texture)) {
				upload(gpu, view.getWidth(0), view.getHeight(0), mipLevels, sprite, texture, original);
			}
		}
	}

	private static void upload(GpuTexture gpu, int atlasWidth, int atlasHeight, int mipLevels, TextureAtlasSprite sprite,
			Identifier texture, TexturePixels.Original original) throws ReflectiveOperationException {
		int width = original.frameWidth(), height = original.frameHeight();
		int x = Math.round(sprite.getU0() * atlasWidth), y = Math.round(sprite.getV0() * atlasHeight);
		int pad = Math.max(0, x - callInt(sprite, "getX"));
		int[] pixels = TexturePixels.firstFrame(original, wanted(texture, original));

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

	/** Looked up by name while running, so a renamed method switches to the slower way instead of breaking the mod. */
	private static int callInt(Object target, String method) throws ReflectiveOperationException {
		Method found = target.getClass().getMethod(method);
		found.setAccessible(true);
		return (int) found.invoke(target);
	}
}
