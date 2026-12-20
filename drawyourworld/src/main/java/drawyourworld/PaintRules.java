package drawyourworld;

/** Decides which block textures turn white and can be painted. */
public final class PaintRules {
	private static final String[] KEEP_ORIGINAL = {
		"water_", "lava_", "destroy_stage_", "nether_portal", "fire_", "soul_fire_", "campfire_fire", "soul_campfire_fire"
	};

	private PaintRules() { }

	/** @param path the part of the texture id after the colon, such as "block/stone" */
	public static boolean isBlockTexture(String path) {
		if (!path.startsWith("block/")) return false;
		String name = path.substring("block/".length());
		for (String prefix : KEEP_ORIGINAL) {
			if (name.startsWith(prefix)) return false;
		}
		return true;
	}

	/** Overlays (such as the green edge on grass) would cover the player's drawing, so they are hidden. */
	public static boolean isHiddenOverlay(String path) {
		return path.startsWith("block/") && path.endsWith("_overlay");
	}
}
