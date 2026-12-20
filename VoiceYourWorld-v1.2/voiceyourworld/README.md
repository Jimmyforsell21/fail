# Voice Your World (Minecraft 26.4, Fabric)

The world is silent until you and your friends record every sound yourselves.
The first player to record a sound keeps it. Nobody else can change it.

Breaking, placing, opening, hitting, eating and throwing are locked until somebody records the sound.
The score is just for fun. Any sound can be saved.

- **N** records the newest sound that still needs one
- **K** opens the sound book

Commands (need cheats or operator):

- `/voice silence off` lets sounds nobody has recorded play normally. `/voice silence on` makes them silent again.
- `/voice lock off` lets you do things before their sound is recorded. `/voice lock on` locks them again.
- `/voice reset entity.cow.ambient` opens one sound up again. `/voice reset all` resets everything.

Every player and the server need this mod and Fabric API.
Remove Sound Mimic first, because both mods change the same sounds.
Recordings are saved in the world's `data/voiceyourworld` folder.
