package drawyourworld.client;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import drawyourworld.PaintRules;

/**
 * The textures a block uses. Each page is six textures, one for each side of the cube. The first page is the block
 * itself. Later pages are extras, such as the lit front of a furnace.
 */
public record BlockTextures(List<Identifier[]> pages, Set<Identifier> all) {
	private static final int MAX_STATES = 512;
	private static final int MAX_PAGES = 12;

	public static BlockTextures of(Block block) {
		Set<Identifier> all = new LinkedHashSet<>();
		Identifier[] sides = new Identifier[6];
		Identifier inside = read(block.defaultBlockState(), sides, all);
		Set<Identifier> main = new LinkedHashSet<>(all);

		int states = 0;
		for (BlockState state : block.getStateDefinition().getPossibleStates()) {
			if (states++ >= MAX_STATES) break;
			read(state, new Identifier[6], all);
		}

		List<Identifier[]> pages = new ArrayList<>();
		if (!all.isEmpty()) {
			Identifier fallback = inside != null ? inside : all.iterator().next();
			for (Identifier side : sides) {
				if (side != null && inside == null) fallback = side;
			}
			Set<Identifier> shown = new LinkedHashSet<>();
			for (int i = 0; i < 6; i++) {
				if (sides[i] == null) sides[i] = fallback;
				shown.add(sides[i]);
			}
			pages.add(sides);
			main.addAll(all);
			for (Identifier extra : main) {
				if (shown.contains(extra) || pages.size() >= MAX_PAGES) continue;
				Identifier[] page = new Identifier[6];
				java.util.Arrays.fill(page, extra);
				pages.add(page);
			}
		}
		return new BlockTextures(pages, all);
	}

	private static Identifier read(BlockState state, Identifier[] sides, Set<Identifier> all) {
		BlockStateModel model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state);
		List<BlockStateModelPart> parts = new ArrayList<>();
		model.collectParts(RandomSource.create(42L), parts);
		Identifier inside = null;
		for (BlockStateModelPart part : parts) {
			for (Direction direction : Direction.values()) {
				for (BakedQuad quad : part.getQuads(direction)) {
					Identifier texture = paintable(quad);
					if (texture == null) continue;
					all.add(texture);
					if (sides[direction.ordinal()] == null) sides[direction.ordinal()] = texture;
				}
			}
			for (BakedQuad quad : part.getQuads(null)) {
				Identifier texture = paintable(quad);
				if (texture == null) continue;
				all.add(texture);
				if (inside == null) inside = texture;
			}
		}
		return inside;
	}

	private static Identifier paintable(BakedQuad quad) {
		Identifier texture = quad.materialInfo().sprite().contents().name();
		boolean ok = PaintRules.isBlockTexture(texture.getPath()) && !PaintRules.isHiddenOverlay(texture.getPath())
				&& WorldPaint.original(texture) != null;
		return ok ? texture : null;
	}
}
