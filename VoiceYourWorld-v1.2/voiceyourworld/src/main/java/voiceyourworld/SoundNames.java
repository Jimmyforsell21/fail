package voiceyourworld;

/** Which sounds the mod changes, and how to show their names. */
public final class SoundNames {
	private SoundNames() { }

	/** Music and music discs are left alone. */
	public static boolean canRecord(String sound) {
		String path = sound.substring(sound.indexOf(':') + 1);
		return !path.startsWith("music") && !path.equals("intentionally_empty");
	}

	/** "minecraft:entity.zombie_villager.ambient" becomes "Zombie villager: ambient". */
	public static String pretty(String sound) {
		String path = sound.substring(sound.indexOf(':') + 1);
		String[] parts = path.split("[./]");
		int start = parts.length > 2 ? 1 : 0;
		StringBuilder name = new StringBuilder();
		for (int i = start; i < parts.length; i++) {
			if (i > start) name.append(i == start + 1 ? ": " : " ");
			name.append(parts[i].replace('_', ' '));
		}
		if (!name.isEmpty()) name.setCharAt(0, Character.toUpperCase(name.charAt(0)));
		return name.toString();
	}
}
