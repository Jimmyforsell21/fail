package drawyourworld.client;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
 * Swaps the textures of mobs. Each mob has one main texture, which starts out white, and some have layers on top,
 * such as wool. Armor and saddles work the same way. Glowing eyes keep their normal look.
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

	/** Armor, saddles and other worn things, which turn white a few at a time after joining. */
	private static final Deque<Identifier> TO_WHITEN = new ArrayDeque<>();
	private static final Map<Object, List<Extra>> EXTRAS = new HashMap<>();

	private static int ticks;

	private MobPaint() { }

	public static boolean isDrawn(Identifier texture) {
		return DRAWINGS.containsKey(texture);
	}

	public static void start() {
		stop();
		TO_WHITEN.addAll(Equipment.allTextures());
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
		TO_WHITEN.clear();
		EXTRAS.clear();
	}

	public static Picture drawing(Identifier texture) {
		return DRAWINGS.get(texture);
	}

	/** Null removes the drawing. */
	public static void setDrawing(Identifier texture, Picture picture) {
		if (picture == null) {
			DRAWINGS.remove(texture);
		} else {
			DRAWINGS.put(texture, picture);
		}
		if (REPLACED.containsKey(texture)) replace(texture);
	}

	public static void tick(Minecraft client) {
		ticks++;
		for (int i = 0; i < 8 && WorldPaint.isActive() && !TO_WHITEN.isEmpty(); i++) replaceOnce(TO_WHITEN.poll());
		if (ticks % SCAN_TICKS != 0) return;
		while (TO_FREE.size() > 0 && TO_FREE.peek() instanceof Timed timed && timed.at <= ticks) TO_FREE.poll().run();
		if (!WorldPaint.isActive() || client.level == null) return;

		if (NEXT_CHECK.size() > 4096) NEXT_CHECK.clear();
		for (Entity entity : client.level.entitiesForRendering()) {
			if (!(entity instanceof Mob) || NEXT_CHECK.getOrDefault(entity.getId(), 0) > ticks) continue;
			NEXT_CHECK.put(entity.getId(), ticks + RECHECK_TICKS);
			Look look = look(entity);
			if (look == null) continue;
			replaceOnce(look.texture);
			for (Extra extra : look.extras) replaceOnce(extra.texture);
		}
	}

	private static void replaceOnce(Identifier texture) {
		if (!REPLACED.containsKey(texture)) replace(texture);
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
	private record Look(Identifier texture, EntityModel<?> model, LivingEntityRenderState state, List<Extra> extras) { }

	/** A layer on top of a mob, such as wool. Without a model of its own, it uses the mob's. */
	private record Extra(Identifier texture, EntityModel<?> model, boolean baby) { }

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
			boolean isBaby = livingState.isBaby;
			List<Extra> extras = EXTRAS.computeIfAbsent(living, MobPaint::findExtras).stream()
					.filter(extra -> extra.baby == isBaby && !extra.texture.equals(texture)).toList();
			return new Look(texture, model, livingState, extras);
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

	/** Looks inside the renderer's layers for their textures and models. Layers it can't read are left alone. */
	private static List<Extra> findExtras(Object renderer) {
		List<Extra> extras = new ArrayList<>();
		for (Object value : values(renderer, List.class).values()) {
			for (Object layer : (List<?>) value) {
				if (layer == null || !layer.getClass().getName().contains("Layer")) continue;
				Map<String, Object> models = values(layer, EntityModel.class);
				values(layer, Identifier.class).forEach((name, texture) -> {
					if (!PaintRules.isMobTexture(((Identifier) texture).getPath())) return;
					boolean baby = name.toLowerCase(Locale.ROOT).contains("baby");
					EntityModel<?> model = null;
					for (Map.Entry<String, Object> entry : models.entrySet()) {
						if (entry.getKey().toLowerCase(Locale.ROOT).contains("baby") == baby) model = (EntityModel<?>) entry.getValue();
					}
					extras.add(new Extra((Identifier) texture, model, baby));
				});
			}
		}
		return extras;
	}

	/** Every field of this type in an object, by name. */
	private static Map<String, Object> values(Object target, Class<?> type) {
		Map<String, Object> found = new LinkedHashMap<>();
		for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
			for (Field field : c.getDeclaredFields()) {
				if (!type.isAssignableFrom(field.getType())) continue;
				try {
					field.setAccessible(true);
					Object value = field.get(target);
					if (value != null) found.put(field.getName(), value);
				} catch (ReflectiveOperationException | RuntimeException e) {
					// Not readable, so this layer keeps its normal look.
				}
			}
		}
		return found;
	}

	private static TexturePixels.Original original(Identifier texture) {
		TexturePixels.Original known = ORIGINALS.get(texture);
		if (known == null) {
			known = TextureFiles.read(texture);
			if (known != null) ORIGINALS.put(texture, known);
		}
		return known;
	}

	/** The picture to start from in the paint screen, or null. */
	public static Picture canvasFor(Identifier texture) {
		TexturePixels.Original original = original(texture);
		if (original == null) return null;
		return new Picture(original.imageWidth(), original.imageHeight(),
				TexturePixels.compose(original, DRAWINGS.get(texture), false, false));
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

	/** The paint job for a mob, or null if this kind can't be painted. Its wool and other layers get their own pages. */
	public static PaintJob job(String key, Entity entity) {
		Look look = look(entity);
		if (look == null) return null;
		List<Shape> pages = new ArrayList<>();
		addPage(pages, look.texture, look.model, look.state, null);
		for (Extra extra : look.extras) {
			String file = extra.texture.getPath();
			String name = file.substring(file.lastIndexOf('/') + 1, file.length() - ".png".length()).replace('_', ' ');
			addPage(pages, extra.texture, extra.model != null ? extra.model : look.model, look.state, name);
		}
		return pages.isEmpty() ? null : PaintJob.of(key, entity.getName(), pages);
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static void addPage(List<Shape> pages, Identifier texture, EntityModel<?> model, LivingEntityRenderState state, String name) {
		TexturePixels.Original original = original(texture);
		if (original == null) return;
		Corners corners = new Corners();
		try {
			((EntityModel) model).setupAnim(state);
			model.renderToBuffer(new PoseStack(), corners, 0, 0, -1);
		} catch (RuntimeException e) {
			DrawYourWorld.LOGGER.warn("Could not read the model for " + texture, e);
			return;
		}
		Shape shape = Shape.model(texture.toString(), original.imageWidth(), original.imageHeight(), corners.done());
		if (!shape.quads.isEmpty()) pages.add(shape.named(name));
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
