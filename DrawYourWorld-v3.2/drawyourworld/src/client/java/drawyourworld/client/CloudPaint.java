package drawyourworld.client;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.resources.Identifier;

import drawyourworld.DrawYourWorld;
import drawyourworld.PaintRules;
import drawyourworld.Picture;

/**
 * Changes the shape of the clouds. The game has no other way to do this, so it uses the cloud renderer's private parts.
 * If those ever change, clouds keep their normal look and everything else still works.
 */
public final class CloudPaint {
	public static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("minecraft", PaintRules.CLOUDS);
	private static final int CHECK_TICKS = 20;

	private static Picture drawing;
	private static Object normal;
	private static Object ours;
	private static boolean changed;
	private static boolean broken;
	private static int ticks;

	private CloudPaint() { }

	public static boolean works() {
		return !broken && normalMap() != null;
	}

	public static Picture drawing() {
		return drawing;
	}

	public static void setDrawing(Picture picture) {
		drawing = picture;
		changed = true;
	}

	public static Picture canvas() {
		if (drawing != null) return drawing;
		try {
			Object map = normalMap();
			return CloudPattern.sample((long[]) read(map, "cells"), (int) read(map, "width"), (int) read(map, "height"));
		} catch (ReflectiveOperationException e) {
			return new Picture(Picture.SIZE, Picture.SIZE, new int[Picture.SIZE * Picture.SIZE]);
		}
	}

	public static void tick(Minecraft client) {
		if (broken || !changed && ++ticks % CHECK_TICKS != 0) return;
		try {
			Object renderer = renderer(client);
			if (renderer == null) return;
			Field map = field(CloudRenderer.class, "texture");
			Object now = map.get(renderer);
			if (now == null) return;
			if (now != ours) normal = now;
			// Also runs again after a resource pack change, which puts the normal clouds back.
			if (changed || drawing != null && now != ours) {
				ours = drawing == null ? null : build(normal);
				map.set(renderer, drawing == null ? normal : ours);
				field(CloudRenderer.class, "needsRebuild").set(renderer, true);
				changed = false;
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			DrawYourWorld.LOGGER.warn("Clouds can't be painted", e);
			broken = true;
		}
	}

	private static Object normalMap() {
		if (normal != null) return normal;
		try {
			Object renderer = renderer(Minecraft.getInstance());
			return renderer == null ? null : field(CloudRenderer.class, "texture").get(renderer);
		} catch (ReflectiveOperationException | RuntimeException e) {
			return null;
		}
	}

	private static Object build(Object like) throws ReflectiveOperationException {
		int width = (int) read(like, "width"), height = (int) read(like, "height");
		String[] names = {"isNorthEmpty", "isSouthEmpty", "isWestEmpty", "isEastEmpty"};
		long[] flags = new long[4];
		long all = 0;
		for (int i = 0; i < 4; i++) {
			Method method = CloudRenderer.class.getDeclaredMethod(names[i], long.class);
			method.setAccessible(true);
			flags[i] = CloudPattern.flag(cell -> {
				try {
					return (boolean) method.invoke(null, cell);
				} catch (ReflectiveOperationException e) {
					throw new IllegalStateException(e);
				}
			});
			all |= flags[i];
		}
		long cloud = 0;
		for (long cell : (long[]) read(like, "cells")) {
			if ((cell & ~all) != 0) {
				cloud = cell & ~all;
				break;
			}
		}
		if (cloud == 0) throw new IllegalStateException("No clouds to copy");
		Constructor<?> constructor = like.getClass().getDeclaredConstructor(long[].class, int.class, int.class);
		constructor.setAccessible(true);
		return constructor.newInstance(CloudPattern.build(drawing, width, height, flags, cloud), width, height);
	}

	private static Object renderer(Minecraft client) throws ReflectiveOperationException {
		return client.levelRenderer == null ? null : field(client.levelRenderer.getClass(), "cloudRenderer").get(client.levelRenderer);
	}

	private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
		Field field = type.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}

	private static Object read(Object map, String name) throws ReflectiveOperationException {
		Method method = map.getClass().getDeclaredMethod(name);
		method.setAccessible(true);
		return method.invoke(map);
	}
}
