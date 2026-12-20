package drawyourworld.client;

import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.textures.FilterMode;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

import drawyourworld.DrawYourWorld;
import drawyourworld.PaintRules;
import drawyourworld.Picture;

/**
 * Swaps the textures of mobs. Each mob has one main texture, which starts out white. Extra layers on top, such as
 * sheep wool, saddles and glowing eyes, keep their normal look.
 */
public final class MobPaint {
	private static final int SCAN_TICKS = 5;
	/** How often to look at a mob again, in case its texture changed (an angry wolf, for example). */
	private static final int RECHECK_TICKS = 40;

	private static final Map<Identifier, Picture> DRAWINGS = new HashMap<>();
	private static final Map<Identifier, TexturePixels.Original> ORIGINALS = new HashMap<>();
	private static final Map<Identifier, TextureResources> REPLACED = new HashMap<>();
	private static final Map<Integer, Integer> NEXT_CHECK = new HashMap<>();
	private static final Set<String> BROKEN = new HashSet<>();
	/** Old textures wait a few ticks before they are freed, in case the graphics card is still using them. */
	private static final Deque<Runnable> TO_FREE = new ArrayDeque<>();

	private static int ticks;

	private MobPaint() { }

	public static boolean isDrawn(Identifier texture) {
		return DRAWINGS.containsKey(texture);
	}

	public static void start() {
		stop();
	}

	/** Puts every mob texture back to normal. */
	public static void stop() {
		Minecraft client = Minecraft.getInstance();
		for (Map.Entry<Identifier, TextureResources> entry : REPLACED.entrySet()) {
			client.getTextureManager().release(entry.getKey());
			freeLater(entry.getValue());
		}
		REPLACED.clear();
		DRAWINGS.clear();
		ORIGINALS.clear();
		NEXT_CHECK.clear();
	}

	public static void setDrawing(Identifier texture, Picture picture) {
		DRAWINGS.put(texture, picture);
		if (REPLACED.containsKey(texture)) replace(texture);
	}

	public static void tick(Minecraft client) {
		ticks++;
		if (ticks % SCAN_TICKS != 0) return;
		while (TO_FREE.size() > 0 && TO_FREE.peek() instanceof Timed timed && timed.at <= ticks) TO_FREE.poll().run();
		if (!WorldPaint.isActive() || client.level == null) return;

		if (NEXT_CHECK.size() > 4096) NEXT_CHECK.clear();
		for (Entity entity : client.level.entitiesForRendering()) {
			if (!(entity instanceof Mob) || NEXT_CHECK.getOrDefault(entity.getId(), 0) > ticks) continue;
			NEXT_CHECK.put(entity.getId(), ticks + RECHECK_TICKS);
			Look look = look(entity);
			if (look != null && !REPLACED.containsKey(look.texture)) replace(look.texture);
		}
	}

	private record Timed(int at, Runnable action) implements Runnable {
		@Override
		public void run() {
			action.run();
		}
	}

	private static void freeLater(TextureResources resources) {
		TO_FREE.add(new Timed(ticks + 20, resources::close));
	}

	/** How a mob looks right now. */
	private record Look(Identifier texture, EntityModel<?> model, LivingEntityRenderState state) { }

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static Look look(Entity entity) {
		String type = entity.getType().toString();
		if (BROKEN.contains(type)) return null;
		try {
			var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
			EntityRenderer<?, ?> renderer = dispatcher.getRenderer(entity);
			EntityRenderState state = dispatcher.extractEntity(entity, 1);
			if (!(renderer instanceof LivingEntityRenderer living) || !(state instanceof LivingEntityRenderState livingState)) return null;
			Identifier texture = living.getTextureLocation(livingState);
			if (texture == null || !PaintRules.isMobTexture(texture.getPath())) return null;
			EntityModel<?> model = (EntityModel<?>) living.getModel();
			if (livingState.isBaby) {
				EntityModel<?> baby = babyModel(living);
				if (baby != null) model = baby;
			}
			return new Look(texture, model, livingState);
		} catch (RuntimeException e) {
			DrawYourWorld.LOGGER.warn("Can't paint this kind of mob: " + type, e);
			BROKEN.add(type);
			return null;
		}
	}

	/** Babies have their own model, kept in a private field. If it can't be read, the adult model is used. */
	private static EntityModel<?> babyModel(Object renderer) {
		for (Class<?> c = renderer.getClass(); c != null; c = c.getSuperclass()) {
			try {
				var field = c.getDeclaredField("babyModel");
				field.setAccessible(true);
				return field.get(renderer) instanceof EntityModel<?> model ? model : null;
			} catch (ReflectiveOperationException | RuntimeException e) {
				// Not in this class. Try the one it extends.
			}
		}
		return null;
	}

	private static TexturePixels.Original original(Identifier texture) {
		TexturePixels.Original known = ORIGINALS.get(texture);
		if (known != null) return known;
		var resource = Minecraft.getInstance().getResourceManager().getResource(texture);
		if (resource.isEmpty()) return null;
		try (InputStream in = resource.get().open(); NativeImage image = NativeImage.read(in)) {
			int width = image.getWidth(), height = image.getHeight();
			if (!Picture.validSize(width, height)) return null;
			int[] pixels = new int[width * height];
			for (int i = 0; i < pixels.length; i++) pixels[i] = image.getPixel(i % width, i / width);
			var original = new TexturePixels.Original(width, height, width, height, pixels, true);
			ORIGINALS.put(texture, original);
			return original;
		} catch (java.io.IOException e) {
			DrawYourWorld.LOGGER.warn("Could not read the mob texture " + texture, e);
			return null;
		}
	}

	private static void replace(Identifier texture) {
		TexturePixels.Original original = original(texture);
		if (original == null) return;
		int width = original.imageWidth(), height = original.imageHeight();
		int[] pixels = TexturePixels.compose(original, DRAWINGS.get(texture), false, false);
		TextureResources resources;
		try (NativeImage image = new NativeImage(width, height, false)) {
			for (int i = 0; i < pixels.length; i++) image.setPixel(i % width, i / width, pixels[i]);
			resources = TextureResources.from2dImage(texture::toString, image,
					RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
		}
		Minecraft.getInstance().getTextureManager().registerProvider(texture, new ExternalTextureProvider(resources));
		TextureResources old = REPLACED.put(texture, resources);
		if (old != null) freeLater(old);
	}

	/** The paint job for a mob, or null if this kind can't be painted. */
	public static PaintJob job(String key, Entity entity) {
		Look look = look(entity);
		if (look == null) return null;
		TexturePixels.Original original = original(look.texture);
		if (original == null) return null;

		Corners corners = new Corners();
		try {
			pose(look);
			look.model.renderToBuffer(new PoseStack(), corners, 0, 0, -1);
		} catch (RuntimeException e) {
			DrawYourWorld.LOGGER.warn("Could not read the model of " + key, e);
			return null;
		}
		int width = original.imageWidth(), height = original.imageHeight();
		String id = look.texture.toString();
		Shape shape = Shape.model(id, width, height, corners.done());
		if (shape.quads.isEmpty()) return null;
		Picture start = new Picture(width, height, TexturePixels.compose(original, DRAWINGS.get(look.texture), false, false));
		return new PaintJob(key, entity.getName(), List.of(shape), Map.of(id, start), Set.of(), List.of(look.texture));
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static void pose(Look look) {
		((EntityModel) look.model).setupAnim(look.state);
	}

	/** Collects the corners of a model instead of drawing it. Models are upside down, so they are turned over here. */
	private static final class Corners implements VertexConsumer {
		private final List<float[]> corners = new ArrayList<>();
		private float[] now;

		List<float[]> done() {
			return corners;
		}

		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			now = new float[] {-x, -y, z, 0, 0, 0, 0, 0};
			corners.add(now);
			return this;
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			now[3] = u;
			now[4] = v;
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			now[5] = -x;
			now[6] = -y;
			now[7] = z;
			return this;
		}

		@Override
		public VertexConsumer setColor(int r, int g, int b, int a) {
			return this;
		}

		@Override
		public VertexConsumer setColor(int color) {
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			return this;
		}

		@Override
		public VertexConsumer setUv3(float u, float v) {
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float width) {
			return this;
		}
	}
}
