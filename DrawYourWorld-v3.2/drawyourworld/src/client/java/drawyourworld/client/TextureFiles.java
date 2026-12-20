package drawyourworld.client;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import drawyourworld.DrawYourWorld;
import drawyourworld.Picture;

/** Reads pictures straight from the game and resource packs. */
public final class TextureFiles {
	private TextureFiles() { }

	public static List<Identifier> list(String folder) {
		return new ArrayList<>(Minecraft.getInstance().getResourceManager()
				.listResources(folder, id -> id.getPath().endsWith(".png")).keySet());
	}

	/** Null if there is no such file, or it is too big to paint. */
	public static TexturePixels.Original read(Identifier file) {
		var resource = Minecraft.getInstance().getResourceManager().getResource(file);
		if (resource.isEmpty()) return null;
		try (InputStream in = resource.get().open(); NativeImage image = NativeImage.read(in)) {
			int width = image.getWidth(), height = image.getHeight();
			if (!Picture.validSize(width, height)) return null;
			int[] pixels = new int[width * height];
			for (int i = 0; i < pixels.length; i++) pixels[i] = image.getPixel(i % width, i / width);
			return new TexturePixels.Original(width, height, width, height, pixels, true);
		} catch (IOException e) {
			DrawYourWorld.LOGGER.warn("Could not read " + file, e);
			return null;
		}
	}
}
