package voiceyourworld.client.mixin;

import java.util.concurrent.CompletableFuture;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.audio.SoundBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.Identifier;

import voiceyourworld.client.Voices;

/** Gives the game a player's recording when it asks for the file of a sound. */
@Mixin(SoundEngine.class)
abstract class SoundEngineMixin {
	@Unique
	private static final String PLAY =
			"play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;";

	@WrapOperation(method = PLAY, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/sounds/SoundBufferLibrary;getCompleteBuffer(Lnet/minecraft/resources/Identifier;)Ljava/util/concurrent/CompletableFuture;"))
	private CompletableFuture<SoundBuffer> voiceyourworld$shortSound(SoundBufferLibrary library, Identifier file,
			Operation<CompletableFuture<SoundBuffer>> original, @Local(argsOnly = true) SoundInstance instance) {
		CompletableFuture<SoundBuffer> recording = Voices.buffer(instance);
		if (recording != null) return recording;
		Voices.useFile(library, file);
		return original.call(library, file);
	}

	/** Optional, because Fabric changes the same spot. Without it, only a few long sounds keep their normal version. */
	@WrapOperation(method = PLAY, require = 0, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/sounds/SoundBufferLibrary;getStream(Lnet/minecraft/resources/Identifier;Z)Ljava/util/concurrent/CompletableFuture;"))
	private CompletableFuture<AudioStream> voiceyourworld$longSound(SoundBufferLibrary library, Identifier file, boolean looping,
			Operation<CompletableFuture<AudioStream>> original, @Local(argsOnly = true) SoundInstance instance) {
		CompletableFuture<AudioStream> recording = Voices.stream(instance, looping);
		if (recording != null) return recording;
		Voices.useFile(library, file);
		return original.call(library, file, looping);
	}

	@Inject(method = "loadLibrary", at = @At("HEAD"))
	private void voiceyourworld$soundRestarted(CallbackInfo ci) {
		Voices.forgetLoaded();
	}
}
