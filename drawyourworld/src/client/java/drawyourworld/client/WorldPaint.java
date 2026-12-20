package drawyourworld.client;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Iterator;
import java.util.LinkedHashSet;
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
import net.minecraft.resources.Identifier;

import drawyourworld.DrawYourWorld;
import drawyourworld.PaintRules;

/** Keeps the block textures on the graphics card matching the drawings. */
public final class WorldPaint {
	private static final int TEXTURES_PER_TICK = 200;
	private static final int RELOAD_DELAY_TICKS = 40;

	private static final Map<Identifier, TexturePixels.Original> ORIGINALS = new ConcurrentHashMap<>();
	private static final Map<Identifier, int[]> DRAWINGS = new ConcurrentHashMap<>();
	private static final Set<Identifier> WAITING = new LinkedHashSet<>();

	private static volatile boolean active;
	/** Set if changing textures live fails. The slower way, reloading all textures, is used instead. */
	private static boolean liveFailed;
	private static int reloadIn = -1;

	private WorldPaint() { }

	public static boolean isActive() {
		return active;
	}

	public static boolean controls(Identifier texture) {
		return active && PaintRules.isBlockTexture(texture.getPath());
	}

	public static boolean isDrawn(Identifier texture) {
		return DRAWINGS.containsKey(texture);
	}

	public static TexturePixels.Original original(Identifier texture) {
		return ORIGINALS.get(texture);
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

	public static void setDrawing(Identifier texture, int[] pixels) {
		DRAWINGS.put(texture, pixels);
		refresh(texture);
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

	/** Called for each texture the game loads, before it is used. May run on several threads at once. */
	public static void onTextureLoaded(Identifier texture, NativeImage image, int frameWidth, int frameHeight) {
		if (!PaintRules.isBlockTexture(texture.getPath()) || image.format() != NativeImage.Format.RGBA) return;
		int width = image.getWidth(), height = image.getHeight();
		int[] pixels = new int[width * height];
		boolean seeThrough = false;
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int color = image.getPixel(x, y);
				pixels[y * width + x] = color;
				seeThrough |= color >>> 24 != 255;
			}
		}
		var original = new TexturePixels.Original(width, height, frameWidth, frameHeight, pixels, seeThrough);
		ORIGINALS.put(texture, original);
		if (!active) return;

		int[] shown = wanted(texture, original);
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) image.setPixel(x, y, shown[y * width + x]);
		}
	}

	private static int[] wanted(Identifier texture, TexturePixels.Original original) {
		if (!active) return original.pixels();
		return TexturePixels.compose(original, DRAWINGS.get(texture), PaintRules.isHiddenOverlay(texture.getPath()));
	}

	/** The picture to start from in the paint screen. */
	public static int[] canvasFor(Identifier texture) {
		TexturePixels.Original original = ORIGINALS.get(texture);
		int[] drawing = DRAWINGS.get(texture);
		return drawing != null ? drawing
				: TexturePixels.toCanvas(original, TexturePixels.firstFrame(original, wanted(texture, original)));
	}

	public static void tick(Minecraft client) {
		if (reloadIn >= 0 && client.gui.screen() == null && reloadIn-- == 0) client.reloadResourcePacks();
		if (WAITING.isEmpty()) return;

		try {
			TextureAtlas atlas = client.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
			GpuTextureView view = client.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).textureView();
			GpuTexture gpu = view.texture();
			int mipLevels = callInt(gpu, "getMipLevels");
			Iterator<Identifier> next = WAITING.iterator();
			for (int i = 0; i < TEXTURES_PER_TICK && next.hasNext(); i++) {
				Identifier texture = next.next();
				next.remove();
				TextureAtlasSprite sprite = atlas.getSprite(texture);
				TexturePixels.Original original = ORIGINALS.get(texture);
				if (original != null && sprite.contents().name().equals(texture)) {
					upload(gpu, view.getWidth(0), view.getHeight(0), mipLevels, sprite, texture, original);
				}
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			DrawYourWorld.LOGGER.warn("Could not change textures live. Reloading all textures instead, which is slower.", e);
			WAITING.clear();
			liveFailed = true;
			reloadIn = RELOAD_DELAY_TICKS;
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
