package drawyourworld.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.renderer.texture.SpriteContents;

import drawyourworld.client.WorldPaint;

/** Pauses the animation of painted textures, which would otherwise draw the original over the player's drawing. */
@Mixin(SpriteContents.AnimationState.class)
abstract class AnimationStateMixin {
	@Unique
	private SpriteContents drawyourworld$owner;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void drawyourworld$rememberOwner(CallbackInfo ci, @Local(argsOnly = true) SpriteContents owner) {
		this.drawyourworld$owner = owner;
	}

	@Inject(method = "needsToDraw", at = @At("HEAD"), cancellable = true)
	private void drawyourworld$pause(CallbackInfoReturnable<Boolean> cir) {
		if (WorldPaint.controls(this.drawyourworld$owner.name())) cir.setReturnValue(false);
	}
}
