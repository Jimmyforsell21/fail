package drawyourworld.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import drawyourworld.DrawYourWorld;

/** Finds the textures of things that are worn: armor, elytra, saddles, harnesses and animal armor. */
public final class Equipment {
	private static final String FOLDER = "textures/entity/equipment/";
	private static final Pattern ASSET = Pattern.compile("equipment_asset / ([a-z0-9_.:/-]+)\\]");
	private static List<Identifier> files = List.of();

	private Equipment() { }

	/** Items name the set they belong to: every piece of iron armor says "minecraft:iron". */
	static String asset(String component) {
		Matcher matcher = ASSET.matcher(component);
		return matcher.find() ? matcher.group(1) : null;
	}

	private static String assetOf(Identifier item) {
		return asset(String.valueOf(new ItemStack(BuiltInRegistries.ITEM.getValue(item)).get(DataComponents.EQUIPPABLE)));
	}

	private static String assetOfFile(Identifier file) {
		String path = file.getPath();
		return file.getNamespace() + ":" + path.substring(path.lastIndexOf('/') + 1, path.length() - ".png".length());
	}

	/** All textures that some item can unlock. */
	public static List<Identifier> allTextures() {
		try {
			files = TextureFiles.list("textures/entity/equipment");
			Set<String> assets = new HashSet<>();
			for (Identifier item : BuiltInRegistries.ITEM.keySet()) assets.add(assetOf(item));
			return files.stream().filter(file -> assets.contains(assetOfFile(file))).toList();
		} catch (RuntimeException e) {
			DrawYourWorld.LOGGER.warn("Armor can't be painted", e);
			files = List.of();
			return files;
		}
	}

	public static void addPages(Identifier item, List<Shape> pages) {
		if (files.isEmpty() || !BuiltInRegistries.ITEM.containsKey(item)) return;
		String asset = assetOf(item);
		if (asset == null) return;
		List<Shape> found = new ArrayList<>();
		for (Identifier file : files) {
			if (!asset.equals(assetOfFile(file))) continue;
			var picture = MobPaint.canvasFor(file);
			if (picture == null) continue;
			String kind = file.getPath().substring(FOLDER.length(), file.getPath().lastIndexOf('/'));
			boolean worn = kind.equals("humanoid") || kind.equals("humanoid_leggings");
			Shape shape = worn ? Boxes.armor(!kind.equals("humanoid")).shape(file.toString(), picture.width(), picture.height())
					: Shape.flat(file.toString(), picture.width(), picture.height());
			shape.named(kind.equals("humanoid") ? "worn" : worn ? "worn, pants" : kind.replace('_', ' ') + ", laid flat");
			if (kind.equals("humanoid")) {
				found.add(0, shape);
			} else {
				found.add(shape);
			}
		}
		pages.addAll(found);
	}
}
