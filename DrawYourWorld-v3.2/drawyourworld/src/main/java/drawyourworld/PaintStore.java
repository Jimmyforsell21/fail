package drawyourworld;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Everything the world remembers: which blocks were found, and each drawing. */
public final class PaintStore {
	public static final int MAX_PAINTS = 8192;
	/** The first version of the mod only had 16x16 drawings. Its saves can still be opened. */
	private static final int OLD_MAGIC = 0x44595731;
	private static final int SECOND_MAGIC = 0x44595732;
	private static final int MAGIC = 0x44595733;

	public final Set<String> unlocked = new LinkedHashSet<>();
	/** Things someone has finished painting, for the progress book. */
	public final Set<String> finished = new LinkedHashSet<>();
	public final Map<String, Picture> paints = new LinkedHashMap<>();
	public boolean dirty;

	public void load(Path file) throws IOException {
		unlocked.clear();
		finished.clear();
		paints.clear();
		dirty = false;
		if (!Files.exists(file)) return;

		try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
			int magic = in.readInt();
			if (magic != MAGIC && magic != SECOND_MAGIC && magic != OLD_MAGIC) throw new IOException("Not a Draw Your World save: " + file);
			int blocks = in.readInt();
			for (int i = 0; i < blocks; i++) unlocked.add(in.readUTF());
			if (magic == MAGIC) {
				int done = in.readInt();
				for (int i = 0; i < done; i++) finished.add(in.readUTF());
			}
			int count = in.readInt();
			for (int i = 0; i < count; i++) {
				String id = in.readUTF();
				int width = magic == OLD_MAGIC ? 16 : in.readInt();
				int height = magic == OLD_MAGIC ? 16 : in.readInt();
				if (!Picture.validSize(width, height)) throw new IOException("Bad drawing size in " + file);
				int[] pixels = new int[width * height];
				for (int p = 0; p < pixels.length; p++) pixels[p] = in.readInt();
				paints.put(id, new Picture(width, height, pixels));
			}
		}
	}

	/** Writes to a temporary file first, so a crash cannot leave a half-written save. */
	public void save(Path file) throws IOException {
		Files.createDirectories(file.getParent());
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))) {
			out.writeInt(MAGIC);
			out.writeInt(unlocked.size());
			for (String id : unlocked) out.writeUTF(id);
			out.writeInt(finished.size());
			for (String id : finished) out.writeUTF(id);
			out.writeInt(paints.size());
			for (Map.Entry<String, Picture> entry : paints.entrySet()) {
				out.writeUTF(entry.getKey());
				out.writeInt(entry.getValue().width());
				out.writeInt(entry.getValue().height());
				for (int pixel : entry.getValue().pixels()) out.writeInt(pixel);
			}
		}
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		dirty = false;
	}
}
