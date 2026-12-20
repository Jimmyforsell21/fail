package drawyourworld.client;

import net.minecraft.resources.Identifier;

import drawyourworld.PaintRules;
import drawyourworld.Picture;

/** Sends each drawing to the part of the mod that shows it. */
public final class Drawings {
	private Drawings() { }

	/** The drawing for a texture, or null. */
	public static Picture get(Identifier texture) {
		if (PaintRules.isMobTexture(texture.getPath())) return MobPaint.drawing(texture);
		if (texture.equals(CloudPaint.TEXTURE)) return CloudPaint.drawing();
		return WorldPaint.drawing(texture);
	}

	/** Null goes back to white. */
	public static void set(Identifier texture, Picture picture) {
		if (PaintRules.isMobTexture(texture.getPath())) {
			MobPaint.setDrawing(texture, picture);
		} else if (texture.equals(CloudPaint.TEXTURE)) {
			CloudPaint.setDrawing(picture);
		} else {
			WorldPaint.setDrawing(texture, picture);
		}
	}

	public static Picture canvasFor(Identifier texture) {
		if (PaintRules.isMobTexture(texture.getPath())) return MobPaint.canvasFor(texture);
		if (texture.equals(CloudPaint.TEXTURE)) return CloudPaint.canvas();
		return WorldPaint.canvasFor(texture);
	}

	public static boolean canErase(Identifier texture) {
		if (PaintRules.isMobTexture(texture.getPath())) return PaintRules.isEquipmentTexture(texture.getPath());
		if (PaintRules.isChestTexture(texture.getPath()) || PaintRules.isPaintingTexture(texture.getPath())) return false;
		return texture.equals(CloudPaint.TEXTURE) || WorldPaint.original(texture).seeThrough();
	}
}
