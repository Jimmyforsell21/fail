package voiceyourworld;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.brigadier.arguments.StringArgumentType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

/** The shared half of the mod: it runs on the server, or inside a singleplayer world. */
public class VoiceYourWorld implements ModInitializer {
	public static final String ID = "voiceyourworld";
	public static final Logger LOGGER = LoggerFactory.getLogger("Voice Your World");
	private static final int SAVE_TICKS = 20 * 30;
	/** A joining player gets this many recordings each tick, so joining does not lag. */
	private static final int SEND_PER_TICK = 3;

	private final RecordStore store = new RecordStore();
	private final Map<UUID, Deque<String>> toSend = new HashMap<>();
	private int ticks;

	@Override
	public void onInitialize() {
		Payloads.register();
		ServerLifecycleEvents.SERVER_STARTED.register(this::load);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> save());

		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> {
			ServerPlayer player = listener.player;
			send(player, new Payloads.Start(store.silence, new ArrayList<>(store.heard)));
			toSend.put(player.getUUID(), new ArrayDeque<>(store.recordings.keySet()));
		});
		ServerPlayConnectionEvents.DISCONNECT.register((listener, server) -> toSend.remove(listener.player.getUUID()));
		ServerTickEvents.END_SERVER_TICK.register(this::tick);

		ServerPlayNetworking.registerGlobalReceiver(Payloads.Submit.TYPE, (payload, context) -> receive(context.player(), payload));
		ServerPlayNetworking.registerGlobalReceiver(Payloads.Heard.TYPE, (payload, context) -> {
			for (String sound : payload.sounds()) {
				if (Identifier.tryParse(sound) != null && SoundNames.canRecord(sound)) store.hear(sound);
			}
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> dispatcher.register(Commands.literal("voice")
				.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
				.then(Commands.literal("silence")
						.then(Commands.literal("on").executes(c -> setSilence(c.getSource(), true)))
						.then(Commands.literal("off").executes(c -> setSilence(c.getSource(), false))))
				.then(Commands.literal("lock")
						.then(Commands.literal("on").executes(c -> setLock(c.getSource(), true)))
						.then(Commands.literal("off").executes(c -> setLock(c.getSource(), false))))
				.then(Commands.literal("reset").then(Commands.argument("sound", StringArgumentType.greedyString())
						.suggests((c, builder) -> {
							store.recordings.keySet().stream().filter(sound -> sound.contains(builder.getRemaining())).forEach(builder::suggest);
							return builder.suggest("all").buildFuture();
						})
						.executes(c -> reset(c.getSource(), StringArgumentType.getString(c, "sound")))))));
	}

	private void tick(MinecraftServer server) {
		if (++ticks % SAVE_TICKS == 0) save();
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			Deque<String> waiting = toSend.get(player.getUUID());
			for (int i = 0; waiting != null && i < SEND_PER_TICK && !waiting.isEmpty(); i++) {
				Recording recording = store.recordings.get(waiting.poll());
				if (recording != null) send(player, recorded(player, recording));
			}
			// Locks wait until everything has arrived, or recorded actions would look locked at first.
			if (waiting != null && waiting.isEmpty()) {
				toSend.remove(player.getUUID());
				send(player, new Payloads.Lock(store.lock));
			}
		}
	}

	private static Payloads.Recorded recorded(ServerPlayer to, Recording recording) {
		boolean mine = recording.ownerId().equals(to.getUUID().toString());
		return new Payloads.Recorded(recording.sound(), recording.ownerName(), mine, recording.length(), recording.data());
	}

	private void receive(ServerPlayer player, Payloads.Submit payload) {
		Identifier id = Identifier.tryParse(payload.sound());
		if (id == null || !SoundNames.canRecord(id.toString())) return;
		String name = player.getGameProfile().name();
		var recording = new Recording(id.toString(), player.getUUID().toString(), name, payload.length(), payload.data());
		try {
			if (store.add(recording) == RecordStore.Result.TAKEN) {
				Recording theirs = store.recordings.get(recording.sound());
				send(player, recorded(player, theirs));
				send(player, new Payloads.Message(theirs.ownerName() + " already recorded " + SoundNames.pretty(theirs.sound()) + ". It's locked!"));
				return;
			}
		} catch (IOException e) {
			LOGGER.error("Could not save a recording", e);
			send(player, new Payloads.Message("Your recording could not be saved. See the log."));
			return;
		}
		for (ServerPlayer other : players(player.level().getServer())) {
			send(other, recorded(other, recording));
			if (other != player) send(other, new Payloads.Message(name + " recorded " + SoundNames.pretty(recording.sound())));
		}
	}

	private int setSilence(CommandSourceStack source, boolean silence) {
		store.setSilence(silence);
		for (ServerPlayer player : players(source.getServer())) {
			send(player, new Payloads.Start(silence, new ArrayList<>(store.heard)));
			toSend.put(player.getUUID(), new ArrayDeque<>(store.recordings.keySet()));
		}
		source.sendSuccess(() -> Component.literal(silence ? "Sounds nobody has recorded are now silent"
				: "Sounds nobody has recorded now play normally"), true);
		return 1;
	}

	private int setLock(CommandSourceStack source, boolean lock) {
		store.setLock(lock);
		for (ServerPlayer player : players(source.getServer())) {
			if (!toSend.containsKey(player.getUUID())) send(player, new Payloads.Lock(lock));
		}
		source.sendSuccess(() -> Component.literal(lock ? "Actions are now locked until their sound is recorded"
				: "Actions are no longer locked"), true);
		return 1;
	}

	private int reset(CommandSourceStack source, String sound) {
		List<String> sounds = sound.equals("all") ? new ArrayList<>(store.recordings.keySet())
				: List.of(sound.contains(":") ? sound : "minecraft:" + sound);
		int removed = 0;
		for (String each : sounds) {
			try {
				if (!store.remove(each)) continue;
			} catch (IOException e) {
				LOGGER.error("Could not delete a recording", e);
			}
			removed++;
			for (ServerPlayer player : players(source.getServer())) send(player, new Payloads.Removed(each));
		}
		int count = removed;
		source.sendSuccess(() -> Component.literal(count == 0 ? "Nobody has recorded that" : "Reset " + count + " sound" + (count == 1 ? "" : "s")), true);
		return count;
	}

	private static List<ServerPlayer> players(MinecraftServer server) {
		return server.getPlayerList().getPlayers();
	}

	/** Players without the mod are skipped, so they can still join. */
	private static void send(ServerPlayer player, CustomPacketPayload payload) {
		if (ServerPlayNetworking.canSend(player, payload.type())) ServerPlayNetworking.send(player, payload);
	}

	private void load(MinecraftServer server) {
		try {
			List<String> broken = store.load(server.getWorldPath(LevelResource.DATA).resolve(ID));
			if (!broken.isEmpty()) LOGGER.warn("These recordings could not be read and were skipped: {}", broken);
		} catch (IOException e) {
			LOGGER.error("Could not read the recordings", e);
		}
	}

	private void save() {
		try {
			store.saveInfo();
		} catch (IOException e) {
			LOGGER.error("Could not save the list of sounds", e);
		}
	}
}
