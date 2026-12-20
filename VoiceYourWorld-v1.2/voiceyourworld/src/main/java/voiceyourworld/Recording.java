package voiceyourworld;

/** One finished sound: who made it, and the squeezed sound itself. */
public record Recording(String sound, String ownerId, String ownerName, int length, byte[] data) {
	/** Samples each second. Plenty for voices, and small enough to share. */
	public static final int RATE = 24000;
	public static final int MAX_SECONDS = 6;
	public static final int MAX_LENGTH = RATE * MAX_SECONDS;

	public static boolean valid(int length, int bytes) {
		return length > 0 && length <= MAX_LENGTH && bytes == (length + 1) / 2;
	}
}
