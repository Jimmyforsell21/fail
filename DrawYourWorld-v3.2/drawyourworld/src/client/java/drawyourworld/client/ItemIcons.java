package drawyourworld.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import net.minecraft.client.Minecraft;

import drawyourworld.DrawYourWorld;

/**
 * The game saves a picture of every item icon in the hotbar and inventory, and only draws it again if the item changes.
 * This throws the saved pictures away after something is painted, so the game draws new ones on the next frame.
 */
public final class ItemIcons {
	private static boolean old;
	private static boolean broken;

	private ItemIcons() { }

	public static void refresh() {
		old = true;
	}

	public static void tick(Minecraft client) {
		if (!old || broken) return;
		old = false;
		try {
			Object renderer = field(client.gameRenderer, "guiRenderer").get(client.gameRenderer);
			Field saved = field(renderer, "itemAtlas");
			Object icons = saved.get(renderer);
			if (icons == null) return;
			// The game does the same thing itself when it closes. It makes a new set when there is none.
			saved.set(renderer, null);
			Method close = icons.getClass().getMethod("close");
			close.setAccessible(true);
			close.invoke(icons);
		} catch (ReflectiveOperationException | RuntimeException e) {
			DrawYourWorld.LOGGER.warn("Item icons can't be refreshed", e);
			broken = true;
		}
	}

	private static Field field(Object target, String name) throws ReflectiveOperationException {
		Field field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}
}
