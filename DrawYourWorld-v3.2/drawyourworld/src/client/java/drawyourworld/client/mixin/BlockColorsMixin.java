package drawyourworld.client.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import drawyourworld.client.WorldPaint;

/** Stops the game from tinting grass and leaves green, so drawings keep their real colors. Redstone still glows. */
@Mixin(BlockColors.class)
abstract class BlockColorsMixin {
	@Inject(method = "getTintSources", at = @At("HEAD"), cancellable = true)
	private void drawyourworld$noTints(BlockState state, CallbackInfoReturnable<List<BlockTintSource>> cir) {
		if (WorldPaint.isActive() && state.getBlock() != Blocks.REDSTONE_WIRE) cir.setReturnValue(List.of());
	}

	@Inject(method = "getTintSource", at = @At("HEAD"), cancellable = true)
	private void drawyourworld$noTint(BlockState state, int layer, CallbackInfoReturnable<BlockTintSource> cir) {
		if (WorldPaint.isActive() && state.getBlock() != Blocks.REDSTONE_WIRE) cir.setReturnValue(null);
	}
}
