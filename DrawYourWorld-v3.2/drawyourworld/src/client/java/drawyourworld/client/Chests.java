package drawyourworld.client;

import java.util.List;

import net.minecraft.resources.Identifier;

/** Finds the textures of chests, which are kept apart from other blocks. */
public final class Chests {
	private Chests() { }

	/** "waxed_exposed_copper_chest" uses the texture "copper_exposed". Returns null if it is not a chest. */
	static String kind(String block) {
		String name = block.startsWith("waxed_") ? block.substring("waxed_".length()) : block;
		return switch (name) {
			case "chest" -> "normal";
			case "trapped_chest" -> "trapped";
			case "ender_chest" -> "ender";
			case "copper_chest" -> "copper";
			default -> name.endsWith("_copper_chest") ? "copper_" + name.substring(0, name.length() - "_copper_chest".length()) : null;
		};
	}

	public static void addPages(Identifier block, List<Shape> pages) {
		String kind = kind(block.getPath());
		if (kind == null) return;
		for (String half : new String[] {"", "_left", "_right"}) {
			Identifier texture = Identifier.fromNamespaceAndPath(block.getNamespace(), "entity/chest/" + kind + half);
			TexturePixels.Original original = WorldPaint.original(texture);
			if (original == null) continue;
			Shape shape = Boxes.chest(half).shape(texture.toString(), original.frameWidth(), original.frameHeight());
			shape.yaw = -35;
			shape.pitch = 28;
			pages.add(shape.named(half.isEmpty() ? null : "big chest," + half.replace('_', ' ') + " half"));
		}
	}
}
