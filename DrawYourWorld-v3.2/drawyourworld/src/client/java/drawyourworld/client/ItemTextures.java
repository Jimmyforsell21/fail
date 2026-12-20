package drawyourworld.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/** Matches item textures to items by name: "item/bow_pulling_0" belongs to the bow, as no item is called "bow_pulling". */
public final class ItemTextures {
	private static final Map<Identifier, Optional<Identifier>> OWNERS = new ConcurrentHashMap<>();

	private ItemTextures() { }

	/** The item a texture belongs to, or null. */
	public static Identifier owner(Identifier texture) {
		return OWNERS.computeIfAbsent(texture, ItemTextures::find).orElse(null);
	}

	private static Optional<Identifier> find(Identifier texture) {
		String name = texture.getPath().substring("item/".length());
		while (true) {
			Identifier item = Identifier.fromNamespaceAndPath(texture.getNamespace(), name);
			if (BuiltInRegistries.ITEM.containsKey(item)) return Optional.of(item);
			int cut = name.lastIndexOf('_');
			if (cut < 0) return Optional.empty();
			name = name.substring(0, cut);
		}
	}

	/** All textures of an item, with the main one first. */
	public static List<Identifier> of(Identifier item) {
		List<Identifier> textures = new ArrayList<>();
		for (Identifier texture : WorldPaint.loadedTextures()) {
			if (texture.getPath().startsWith("item/") && WorldPaint.isPaintable(texture) && item.equals(owner(texture))) {
				textures.add(texture);
			}
		}
		textures.sort((a, b) -> a.getPath().length() != b.getPath().length()
				? a.getPath().length() - b.getPath().length() : a.getPath().compareTo(b.getPath()));
		return textures;
	}
}
