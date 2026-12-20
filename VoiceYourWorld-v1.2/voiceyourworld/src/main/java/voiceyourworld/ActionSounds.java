package voiceyourworld;

import java.util.Map;
import java.util.Set;

/** Which sound belongs to which action. Works on names only, and returns null if an action has no sound of its own. */
public final class ActionSounds {
	private static final Map<String, String> USE_ITEM = Map.ofEntries(
			Map.entry("ender_pearl", "entity.ender_pearl.throw"), Map.entry("ender_eye", "entity.ender_eye.launch"),
			Map.entry("snowball", "entity.snowball.throw"), Map.entry("egg", "entity.egg.throw"),
			Map.entry("blue_egg", "entity.egg.throw"), Map.entry("brown_egg", "entity.egg.throw"),
			Map.entry("experience_bottle", "entity.experience_bottle.throw"), Map.entry("splash_potion", "entity.splash_potion.throw"),
			Map.entry("lingering_potion", "entity.lingering_potion.throw"), Map.entry("wind_charge", "entity.wind_charge.throw"),
			Map.entry("fishing_rod", "entity.fishing_bobber.throw"), Map.entry("bow", "entity.arrow.shoot"),
			Map.entry("crossbow", "item.crossbow.shoot"), Map.entry("trident", "item.trident.throw"));
	/** These work only when you click a block. */
	private static final Map<String, String> USE_ITEM_ON_BLOCK = Map.of(
			"flint_and_steel", "item.flintandsteel.use", "fire_charge", "item.firecharge.use", "bone_meal", "item.bone_meal.use",
			"firework_rocket", "entity.firework_rocket.launch", "water_bucket", "item.bucket.empty", "lava_bucket", "item.bucket.empty_lava");
	/** Clicking these opens or changes them, even with a block in your hand. */
	private static final Set<String> CLICKABLE = Set.of("crafting_table", "furnace", "blast_furnace", "smoker", "enchanting_table",
			"brewing_stand", "beacon", "hopper", "dropper", "dispenser", "crafter", "loom", "stonecutter", "grindstone", "cartography_table",
			"smithing_table", "anvil", "chipped_anvil", "damaged_anvil", "lectern", "note_block", "repeater", "comparator",
			"daylight_detector", "jukebox", "cake", "composter", "flower_pot", "decorated_pot", "chiseled_bookshelf");

	private ActionSounds() { }

	private static String path(String id) {
		return id.substring(id.indexOf(':') + 1);
	}

	/** Opening, pressing or ringing a block. */
	public static String useBlock(String block) {
		String path = path(block);
		if (path.equals("chest") || path.equals("trapped_chest")) return "minecraft:block.chest.open";
		if (path.endsWith("copper_chest")) return "minecraft:block.copper_chest.open";
		if (path.equals("ender_chest") || path.equals("barrel")) return "minecraft:block." + path + ".open";
		if (path.endsWith("shulker_box")) return "minecraft:block.shulker_box.open";
		if (path.equals("lever")) return "minecraft:block.lever.click";
		if (path.equals("bell")) return "minecraft:block.bell.use";
		// Iron ones only open with redstone.
		if (path.equals("iron_door") || path.equals("iron_trapdoor")) return null;
		if (path.endsWith("_trapdoor")) return "minecraft:block." + material(path, "wooden") + "_trapdoor.open";
		if (path.endsWith("_door")) return "minecraft:block." + material(path, "wooden") + "_door.open";
		if (path.endsWith("_fence_gate")) {
			String material = material(path, "");
			return "minecraft:block." + (material.isEmpty() ? "" : material + "_") + "fence_gate.open";
		}
		if (path.endsWith("_button")) {
			return "minecraft:block." + (path.contains("stone") ? "stone" : material(path, "wooden")) + "_button.click_on";
		}
		return null;
	}

	private static String material(String path, String other) {
		if (path.contains("copper")) return "copper";
		if (path.startsWith("bamboo") || path.startsWith("cherry")) return path.substring(0, 6) + "_wood";
		if (path.startsWith("crimson") || path.startsWith("warped")) return "nether_wood";
		return other;
	}

	/** True if clicking this block does something, so a block in your hand is not placed. */
	public static boolean isClickable(String block) {
		String path = path(block);
		return useBlock(block) != null || CLICKABLE.contains(path) || path.endsWith("_bed") || path.endsWith("_sign");
	}

	public static String useItemOnBlock(String item) {
		String path = path(item);
		return named(path.endsWith("_hoe") ? "item.hoe.till" : USE_ITEM_ON_BLOCK.get(path));
	}

	/** {@code animation} is how the item is held while it is used, such as EAT. */
	public static String useItem(String item, String animation) {
		if (animation.equals("EAT")) return "minecraft:entity.generic.eat";
		if (animation.equals("DRINK")) return "minecraft:entity.generic.drink";
		return named(USE_ITEM.get(path(item)));
	}

	public static String attack(String mob) {
		return "minecraft:entity." + path(mob) + ".hurt";
	}

	private static String named(String path) {
		return path == null ? null : "minecraft:" + path;
	}
}
