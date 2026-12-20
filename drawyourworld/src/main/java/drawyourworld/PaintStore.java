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

/** Everything the world remembers: which blocks were found, and each painted texture (16x16 ARGB). */
public final class PaintStore {
	public static final int SIZE = 16;
	public static final int PIXELS = SIZE * SIZE;
	public static final int MAX_PAINTS = 8192;
	private static final int MAGIC = 0x44595731;

	public final Set<String> unlocked = new LinkedHashSet<>();
	public final Map<String, int[]> paints = new LinkedHashMap<>();
	public boolean dirty;

	public void load(Path file) throws IOException {
		unlocked.clear();
		paints.clear();
		dirty = false;
		if (!Files.exists(file)) return;

		try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
			if (in.readInt() != MAGIC) throw new IOException("Not a Draw Your World save: " + file);
			int blocks = in.readInt();
			for (int i = 0; i < blocks; i++) unlocked.add(in.readUTF());
			int count = in.readInt();
			for (int i = 0; i < count; i++) {
				String id = in.readUTF();
				int[] pixels = new int[PIXELS];
				for (int p = 0; p < PIXELS; p++) pixels[p] = in.readInt();
				paints.put(id, pixels);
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
			out.writeInt(paints.size());
			for (Map.Entry<String, int[]> entry : paints.entrySet()) {
				out.writeUTF(entry.getKey());
				for (int pixel : entry.getValue()) out.writeInt(pixel);
			}
		}
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		dirty = false;
	}
}
