package drawyourworld;

/** Decides which textures turn white and can be painted. */
public final class PaintRules {
	private static final String[] KEEP_ORIGINAL = {
		"destroy_stage_", "nether_portal", "fire_", "soul_fire_", "campfire_fire", "soul_campfire_fire"
	};

	/** How water looks behind glass. It copies the drawing of flowing water. */
	public static final String WATER_OVERLAY = "block/water_overlay";

	private PaintRules() { }

	/** The game only shows a quarter of these at a time, so the drawing is repeated in all four quarters. */
	public static boolean isRepeated(String path) {
		return path.equals("block/water_flow") || path.equals("block/lava_flow") || path.equals(WATER_OVERLAY);
	}

	/** @param path the part of the texture id after the colon, such as "block/stone" */
	public static boolean isBlockTexture(String path) {
		if (!path.startsWith("block/")) return false;
		String name = path.substring("block/".length());
		for (String prefix : KEEP_ORIGINAL) {
			if (name.startsWith(prefix)) return false;
		}
		return true;
	}

	/** Clocks and compasses have a numbered picture for every hand position, so they are left alone. */
	public static boolean isItemTexture(String path) {
		return path.startsWith("item/") && !path.matches(".*_\\d\\d");
	}

	public static boolean isMobTexture(String path) {
		return path.startsWith("textures/entity/") && path.endsWith(".png");
	}

	/** Found things are remembered as "minecraft:stone", "item/minecraft:apple",
	 * "mob/minecraft:cow" or "fluid/minecraft:water". */
	public static final String ITEM = "item/";
	public static final String MOB = "mob/";
	public static final String WATER = "fluid/minecraft:water";
	public static final String LAVA = "fluid/minecraft:lava";

	public static boolean mayPaint(String found, String texturePath, int width, int height) {
		if (found.startsWith(MOB)) return isMobTexture(texturePath) && Picture.validSize(width, height);
		return (isBlockTexture(texturePath) || isItemTexture(texturePath)) && width == Picture.SIZE && height == Picture.SIZE;
	}

	/** Overlays (such as the green edge on grass) would cover the player's drawing, so they are hidden. */
	public static boolean isHiddenOverlay(String path) {
		return path.startsWith("block/") && path.endsWith("_overlay") && !path.equals(WATER_OVERLAY);
	}
}
