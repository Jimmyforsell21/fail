package drawyourworld.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import drawyourworld.PaintRules;
import drawyourworld.Picture;

/**
 * Everything the paint screen needs: the thing's key and name, one 3D shape for each page, the pictures to start from,
 * which of them can be erased to clear, and all of the textures.
 */
public record PaintJob(String key, Component name, List<Shape> pages, Map<String, Picture> pictures, Set<String> seeThrough,
		List<Identifier> textures) {
	private static final int MAX_STATES = 512;
	private static final int MAX_PAGES = 12;

	public boolean finished() {
		return textures.stream().allMatch(PaintJob::isDrawn);
	}

	public static boolean isDrawn(Identifier texture) {
		return WorldPaint.isDrawn(texture) || MobPaint.isDrawn(texture);
	}

	private static PaintJob of(String key, Component name, List<Shape> pages) {
		Map<String, Picture> pictures = new LinkedHashMap<>();
		Set<String> seeThrough = new HashSet<>();
		List<Identifier> textures = new ArrayList<>();
		for (Shape page : pages) {
			for (Shape.Quad quad : page.quads) {
				if (pictures.containsKey(quad.texture())) continue;
				Identifier texture = Identifier.parse(quad.texture());
				textures.add(texture);
				pictures.put(quad.texture(), WorldPaint.canvasFor(texture));
				if (WorldPaint.original(texture).seeThrough()) seeThrough.add(quad.texture());
			}
		}
		return new PaintJob(key, name, pages, pictures, seeThrough, textures);
	}

	public static PaintJob item(Identifier item) {
		List<Shape> pages = new ArrayList<>();
		addItemPages(item, pages);
		Component name = new ItemStack(BuiltInRegistries.ITEM.getValue(item)).getHoverName();
		return of(PaintRules.ITEM + item, name, pages);
	}

	/** Page one is still water or lava, and page two is how it looks when it flows. */
	public static PaintJob fluid(String key) {
		boolean water = key.equals(PaintRules.WATER);
		List<Shape> pages = new ArrayList<>();
		for (String kind : new String[] {"_still", "_flow"}) {
			String[] sides = new String[6];
			Arrays.fill(sides, "minecraft:block/" + (water ? "water" : "lava") + kind);
			if (WorldPaint.original(Identifier.parse(sides[0])) != null) pages.add(Shape.cube(sides, Picture.SIZE));
		}
		return of(key, Component.literal(water ? "Water" : "Lava"), pages);
	}

	private static void addItemPages(Identifier item, List<Shape> pages) {
		for (Identifier texture : ItemTextures.of(item)) {
			if (pages.size() < MAX_PAGES) pages.add(Shape.flat(texture.toString(), Picture.SIZE));
		}
	}

	/** The first page is the block itself. Later pages are extras, such as the lit front of a furnace. */
	public static PaintJob block(Block block) {
		Set<String> all = new LinkedHashSet<>();
		String[] sides = new String[6];
		String inside = read(block.defaultBlockState(), sides, all);
		int states = 0;
		for (BlockState state : block.getStateDefinition().getPossibleStates()) {
			if (states++ >= MAX_STATES) break;
			read(state, new String[6], all);
		}

		List<Shape> pages = new ArrayList<>();
		Identifier id = BuiltInRegistries.BLOCK.getKey(block);
		if (!all.isEmpty()) {
			String fallback = inside;
			for (String side : sides) {
				if (fallback == null) fallback = side;
			}
			if (fallback == null) fallback = all.iterator().next();
			for (int i = 0; i < 6; i++) {
				if (sides[i] == null) sides[i] = fallback;
			}
			pages.add(Shape.cube(sides, Picture.SIZE));
			addItemPages(id, pages);
			Set<String> shown = new HashSet<>(Arrays.asList(sides));
			for (String extra : all) {
				if (shown.contains(extra) || pages.size() >= MAX_PAGES) continue;
				String[] page = new String[6];
				Arrays.fill(page, extra);
				pages.add(Shape.cube(page, Picture.SIZE));
			}
		} else {
			addItemPages(id, pages);
		}
		return of(id.toString(), block.getName(), pages);
	}

	private static String read(BlockState state, String[] sides, Set<String> all) {
		BlockStateModel model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state);
		List<BlockStateModelPart> parts = new ArrayList<>();
		model.collectParts(RandomSource.create(42L), parts);
		String inside = null;
		for (BlockStateModelPart part : parts) {
			for (Direction direction : Direction.values()) {
				for (BakedQuad quad : part.getQuads(direction)) {
					String texture = paintable(quad);
					if (texture == null) continue;
					all.add(texture);
					if (sides[direction.ordinal()] == null) sides[direction.ordinal()] = texture;
				}
			}
			for (BakedQuad quad : part.getQuads(null)) {
				String texture = paintable(quad);
				if (texture == null) continue;
				all.add(texture);
				if (inside == null) inside = texture;
			}
		}
		return inside;
	}

	private static String paintable(BakedQuad quad) {
		Identifier texture = quad.materialInfo().sprite().contents().name();
		boolean ok = PaintRules.isBlockTexture(texture.getPath()) && !PaintRules.isHiddenOverlay(texture.getPath())
				&& WorldPaint.original(texture) != null;
		return ok ? texture.toString() : null;
	}
}
