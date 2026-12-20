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

	/**
	 * The key for an item. Most items that place a block share the block's name and are painted together with it. Others,
	 * such as seeds (which place wheat) and redstone, look nothing like their block, so they are painted on their own.
	 *
	 * @param block the block it places, or null
	 */
	public static String itemKey(String item, String block) {
		return item.equals(block) ? block : ITEM + item;
	}

	/** The sun, moon and clouds can always be painted. */
	public static final String SKY = "sky";
	/** Not a real texture of its own size: a 32x32 pattern that says where clouds are. */
	public static final String CLOUDS = "environment/clouds";

	public static boolean isChestTexture(String path) {
		return path.startsWith("entity/chest/") && !path.startsWith("entity/chest/christmas");
	}

	public static boolean isPaintingTexture(String path) {
		return path.startsWith("painting/") && !path.equals("painting/back");
	}

	public static boolean isSkyTexture(String path) {
		return path.startsWith("environment/celestial/") && !path.contains("end_flash");
	}

	/** Textures on their own sheets. They keep their normal size. */
	public static boolean isSheetTexture(String path) {
		return isChestTexture(path) || isPaintingTexture(path) || isSkyTexture(path);
	}

	public static boolean isEquipmentTexture(String path) {
		return path.startsWith("textures/entity/equipment/") && path.endsWith(".png");
	}

	public static boolean mayPaint(String found, String path, int width, int height) {
		if (!Picture.validSize(width, height)) return false;
		boolean normalSize = width == Picture.SIZE && height == Picture.SIZE;
		if (found.startsWith(MOB)) return isMobTexture(path);
		if (found.equals(SKY)) return isSkyTexture(path) || path.equals(CLOUDS) && normalSize;
		return isBlockTexture(path) || isItemTexture(path) || isChestTexture(path) || isPaintingTexture(path) || isEquipmentTexture(path);
	}

	/** Overlays (such as the green edge on grass) would cover the player's drawing, so they are hidden. */
	public static boolean isHiddenOverlay(String path) {
		return path.startsWith("block/") && path.endsWith("_overlay") && !path.equals(WATER_OVERLAY);
	}
}
