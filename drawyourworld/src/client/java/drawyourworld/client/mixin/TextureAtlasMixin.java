package drawyourworld.client.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;

import drawyourworld.client.WorldPaint;

@Mixin(TextureAtlas.class)
abstract class TextureAtlasMixin {
	@Shadow
	@Final
	private Identifier location;

	@Inject(method = "upload", at = @At("RETURN"))
	private void drawyourworld$afterUpload(SpriteLoader.Preparations preparations, CallbackInfo ci) {
		if (this.location.equals(TextureAtlas.LOCATION_BLOCKS) || this.location.equals(TextureAtlas.LOCATION_ITEMS)) WorldPaint.onAtlasRebuilt();
	}
}
