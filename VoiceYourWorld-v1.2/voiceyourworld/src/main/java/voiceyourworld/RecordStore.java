package voiceyourworld;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/** A world's recordings. Each one gets its own file as soon as it is made, so a crash can't lose the others. */
public final class RecordStore {
	private static final int MAGIC = 0x56595731;
	private static final int MAX_HEARD = 8192;

	public enum Result { SAVED, TAKEN }

	public final Map<String, Recording> recordings = new LinkedHashMap<>();
	/** Sounds someone has come across in this world. */
	public final Set<String> heard = new LinkedHashSet<>();
	/** If true, sounds nobody has recorded are silent. */
	public boolean silence = true;
	/** If true, actions are locked until their sound is recorded. */
	public boolean lock = true;
	private boolean infoChanged;
	private Path folder;

	/** Returns the names of files that could not be read. */
	public List<String> load(Path folder) throws IOException {
		this.folder = folder;
		recordings.clear();
		heard.clear();
		silence = true;
		lock = true;
		List<String> broken = new ArrayList<>();
		Files.createDirectories(folder);
		Path info = folder.resolve("info.txt");
		if (Files.exists(info)) {
			for (String line : Files.readAllLines(info)) {
				if (line.startsWith("silence=")) {
					silence = line.equals("silence=true");
				} else if (line.startsWith("lock=")) {
					lock = line.equals("lock=true");
				} else if (!line.isBlank()) {
					heard.add(line);
				}
			}
		}
		try (Stream<Path> files = Files.list(folder)) {
			for (Path file : files.filter(path -> path.toString().endsWith(".voice")).sorted().toList()) {
				try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
					if (in.readInt() != MAGIC) throw new IOException("Not a recording");
					String sound = in.readUTF(), ownerId = in.readUTF(), ownerName = in.readUTF();
					int length = in.readInt(), bytes = in.readInt();
					if (!Recording.valid(length, bytes)) throw new IOException("Bad length");
					byte[] data = new byte[bytes];
					in.readFully(data);
					recordings.put(sound, new Recording(sound, ownerId, ownerName, length, data));
				} catch (IOException e) {
					broken.add(file.getFileName().toString());
				}
			}
		}
		return broken;
	}

	/** The first player to record a sound keeps it. Only they can record it again. */
	public Result add(Recording recording) throws IOException {
		Recording old = recordings.get(recording.sound());
		if (old != null && !old.ownerId().equals(recording.ownerId())) return Result.TAKEN;
		Path file = file(recording.sound()), temp = file.resolveSibling(file.getFileName() + ".tmp");
		try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(temp))) {
			out.writeInt(MAGIC);
			out.writeUTF(recording.sound());
			out.writeUTF(recording.ownerId());
			out.writeUTF(recording.ownerName());
			out.writeInt(recording.length());
			out.writeInt(recording.data().length);
			out.write(recording.data());
		}
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		recordings.put(recording.sound(), recording);
		hear(recording.sound());
		return Result.SAVED;
	}

	public boolean remove(String sound) throws IOException {
		if (recordings.remove(sound) == null) return false;
		Files.deleteIfExists(file(sound));
		return true;
	}

	/** Returns true if nobody had heard it before. */
	public boolean hear(String sound) {
		if (heard.size() >= MAX_HEARD || !heard.add(sound)) return false;
		infoChanged = true;
		return true;
	}

	public void setSilence(boolean silence) {
		this.silence = silence;
		infoChanged = true;
	}

	public void setLock(boolean lock) {
		this.lock = lock;
		infoChanged = true;
	}

	public void saveInfo() throws IOException {
		if (!infoChanged || folder == null) return;
		List<String> lines = new ArrayList<>(heard);
		lines.add(0, "silence=" + silence);
		lines.add(1, "lock=" + lock);
		Files.write(folder.resolve("info.txt"), lines);
		infoChanged = false;
	}

	/** Sound names can hold characters that files can't, so the file name is made from a code. */
	private Path file(String sound) {
		return folder.resolve(UUID.nameUUIDFromBytes(sound.getBytes(StandardCharsets.UTF_8)) + ".voice");
	}
}
