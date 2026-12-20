package drawyourworld.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.joml.Vector3fc;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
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
		return Drawings.get(texture) != null;
	}

	static PaintJob of(String key, Component name, List<Shape> pages) {
		Map<String, Picture> pictures = new LinkedHashMap<>();
		Set<String> seeThrough = new HashSet<>();
		List<Identifier> textures = new ArrayList<>();
		for (Shape page : pages) {
			for (Shape.Quad quad : page.quads) {
				if (pictures.containsKey(quad.texture())) continue;
				Identifier texture = Identifier.parse(quad.texture());
				textures.add(texture);
				pictures.put(quad.texture(), Drawings.canvasFor(texture));
				if (Drawings.canErase(texture)) seeThrough.add(quad.texture());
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

	/** A quick look at whether a block can be painted, and which textures its normal form uses. */
	static Set<Identifier> mainTextures(Block block) {
		Set<String> names = new LinkedHashSet<>();
		List<Shape> chest = new ArrayList<>();
		Chests.addPages(BuiltInRegistries.BLOCK.getKey(block), chest);
		for (Shape page : chest) page.quads.forEach(quad -> names.add(quad.texture()));
		if (chest.isEmpty()) faces(block.defaultBlockState()).forEach(face -> names.add(face.texture()));
		Set<Identifier> textures = new LinkedHashSet<>();
		for (String name : names) textures.add(Identifier.parse(name));
		return textures;
	}

	/** A painting on the wall. */
	public static PaintJob painting(Identifier texture) {
		TexturePixels.Original original = WorldPaint.original(texture);
		if (original == null) return null;
		String name = texture.getPath().substring("painting/".length()).replace('_', ' ');
		Shape shape = Shape.flat(texture.toString(), original.frameWidth(), original.frameHeight());
		return of(PaintRules.ITEM + "minecraft:painting", Component.literal("Painting: " + name), List.of(shape));
	}

	/** The sun, each shape of the moon, and the clouds. */
	public static PaintJob sky() {
		List<Shape> pages = new ArrayList<>();
		List<Identifier> textures = new ArrayList<>();
		for (Identifier texture : WorldPaint.loadedTextures()) {
			if (PaintRules.isSkyTexture(texture.getPath())) textures.add(texture);
		}
		// The sun first, then the full moon, then the rest.
		textures.sort(java.util.Comparator.comparing((Identifier t) -> t.getPath().contains("sun") ? 0 : t.getPath().contains("full") ? 1 : 2)
				.thenComparing(Identifier::getPath));
		for (Identifier texture : textures) {
			String path = texture.getPath();
			TexturePixels.Original original = WorldPaint.original(texture);
			pages.add(Shape.flat(texture.toString(), original.frameWidth(), original.frameHeight())
					.named(path.substring(path.lastIndexOf('/') + 1).replace('_', ' ')));
		}
		if (CloudPaint.works()) pages.add(Shape.flat(CloudPaint.TEXTURE.toString(), Picture.SIZE, Picture.SIZE).named("clouds"));
		return of(PaintRules.SKY, Component.literal("Sky"), pages);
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
			int[] size = WorldPaint.canvasSize(texture);
			if (pages.size() < MAX_PAGES) pages.add(Shape.flat(texture.toString(), size[0], size[1]));
		}
		Equipment.addPages(item, pages);
	}

	/**
	 * The first page is the block itself, in its real shape. Later pages show its other forms if they have new textures,
	 * such as a lit furnace or each size of a growing crop.
	 */
	public static PaintJob block(Block block) {
		List<Shape> pages = new ArrayList<>();
		Identifier id = BuiltInRegistries.BLOCK.getKey(block);
		Chests.addPages(id, pages);
		Map<String, BlockState> states = new LinkedHashMap<>();
		states.put(block.defaultBlockState().toString(), block.defaultBlockState());
		for (BlockState state : block.getStateDefinition().getPossibleStates()) {
			if (states.size() < MAX_STATES) states.put(state.toString(), state);
		}

		Set<String> shown = new HashSet<>();
		boolean first = pages.isEmpty();
		for (Map.Entry<String, BlockState> entry : states.entrySet()) {
			List<BlockShape.Face> faces = faces(entry.getValue());
			if (faces.isEmpty() || pages.size() >= MAX_PAGES || faces.stream().allMatch(face -> shown.contains(face.texture()))) continue;
			Object[] other = BlockShape.otherHalf(entry.getKey());
			if (other != null && states.get((String) other[0]) != null) {
				for (BlockShape.Face face : faces(states.get((String) other[0]))) faces.add(face.moved((float[]) other[1]));
			}
			faces.forEach(face -> shown.add(face.texture()));
			pages.add(BlockShape.of(faces, texture -> WorldPaint.canvasSize(Identifier.parse(texture))));
			if (first) addOwnItem(block, id, pages);
			first = false;
		}
		if (first || shown.isEmpty()) addOwnItem(block, id, pages);
		return of(id.toString(), block.getName(), pages);
	}

	/** The wheat crop and the wheat item share a name but are different things, so this checks that they belong together. */
	private static void addOwnItem(Block block, Identifier id, List<Shape> pages) {
		if (BuiltInRegistries.ITEM.getValue(id) instanceof BlockItem item && item.getBlock() == block) addItemPages(id, pages);
	}

	private static List<BlockShape.Face> faces(BlockState state) {
		BlockStateModel model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state);
		List<BlockStateModelPart> parts = new ArrayList<>();
		model.collectParts(RandomSource.create(42L), parts);
		List<BlockShape.Face> faces = new ArrayList<>();
		for (BlockStateModelPart part : parts) {
			for (Direction direction : Direction.values()) addFaces(part.getQuads(direction), faces);
			addFaces(part.getQuads(null), faces);
		}
		return faces;
	}

	private static void addFaces(List<BakedQuad> quads, List<BlockShape.Face> faces) {
		for (BakedQuad quad : quads) {
			TextureAtlasSprite sprite = quad.materialInfo().sprite();
			Identifier texture = sprite.contents().name();
			if (!PaintRules.isBlockTexture(texture.getPath()) || PaintRules.isHiddenOverlay(texture.getPath())
					|| WorldPaint.original(texture) == null) continue;
			float[][] corners = new float[4][];
			for (int i = 0; i < 4; i++) {
				Vector3fc at = quad.position(i);
				long uv = quad.packedUV(i);
				corners[i] = new float[] {at.x(), at.y(), at.z(),
					(UVPair.unpackU(uv) - sprite.getU0()) / (sprite.getU1() - sprite.getU0()),
					(UVPair.unpackV(uv) - sprite.getV0()) / (sprite.getV1() - sprite.getV0())};
			}
			faces.add(new BlockShape.Face(texture.toString(), quad.direction().ordinal(), corners));
		}
	}
}
