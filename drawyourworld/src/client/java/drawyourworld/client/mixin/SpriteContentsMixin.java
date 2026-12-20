package drawyourworld.client.mixin;

import java.util.List;
import java.util.Optional;

import com.mojang.blaze3d.platform.NativeImage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.metadata.MetadataSectionType;

import drawyourworld.client.WorldPaint;

/** Sees each texture as it loads: keeps a copy, enlarges it for 32x32 drawings, and paints it if a world is open. */
@Mixin(SpriteContents.class)
abstract class SpriteContentsMixin {
	@Unique
	private static final String LOAD = "<init>(Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/resources/metadata/animation/FrameSize;Lcom/mojang/blaze3d/platform/NativeImage;Ljava/util/Optional;Ljava/util/List;Ljava/util/Optional;)V";

	@ModifyVariable(method = LOAD, at = @At("HEAD"), argsOnly = true)
	private static FrameSize drawyourworld$changeSize(FrameSize sameSize, Identifier name, FrameSize size, NativeImage image,
			Optional<AnimationMetadataSection> animation, List<MetadataSectionType.WithValue<?>> metadata,
			Optional<TextureMetadataSection> texture) {
		return WorldPaint.onTextureLoaded(name, size, image).newSize();
	}

	@ModifyVariable(method = LOAD, at = @At("HEAD"), argsOnly = true)
	private static NativeImage drawyourworld$changeImage(NativeImage sameImage, Identifier name, FrameSize size, NativeImage image,
			Optional<AnimationMetadataSection> animation, List<MetadataSectionType.WithValue<?>> metadata,
			Optional<TextureMetadataSection> texture) {
		return WorldPaint.onTextureLoaded(name, size, image).newImage();
	}
}
