package drawyourworld.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.FluidModel;

import drawyourworld.client.WorldPaint;

/** Stops the game from tinting water blue, so drawings keep their real colors. */
@Mixin(FluidModel.class)
abstract class FluidModelMixin {
	@Inject(method = "tintSource", at = @At("HEAD"), cancellable = true)
	private void drawyourworld$noTint(CallbackInfoReturnable<BlockTintSource> cir) {
		if (WorldPaint.isActive()) cir.setReturnValue(null);
	}
}
