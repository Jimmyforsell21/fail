package voiceyourworld.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingContext;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import voiceyourworld.Codec;
import voiceyourworld.Payloads;
import voiceyourworld.SoundNames;

public class VoiceYourWorldClient implements ClientModInitializer {
	private static final int SEND_TICKS = 40;

	private final List<String> toSend = new ArrayList<>();
	private KeyMapping recordKey;
	private KeyMapping bookKey;
	private int ticks;

	@Override
	public void onInitializeClient() {
		recordKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.voiceyourworld.record", InputConstants.KEY_N, KeyMapping.Category.MISC), KeyMappingContext.IN_GAME);
		bookKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.voiceyourworld.book", InputConstants.KEY_K, KeyMapping.Category.MISC), KeyMappingContext.IN_GAME);

		ClientPlayNetworking.registerGlobalReceiver(Payloads.Start.TYPE, (payload, context) -> Voices.start(payload.silence(), payload.heard()));
		ClientPlayNetworking.registerGlobalReceiver(Payloads.Recorded.TYPE, (payload, context) -> Voices.put(payload.sound(),
				new Voices.Voice(payload.owner(), payload.mine(), Codec.decode(payload.data(), payload.length()))));
		ClientPlayNetworking.registerGlobalReceiver(Payloads.Removed.TYPE, (payload, context) -> Voices.remove(payload.sound()));
		ClientPlayNetworking.registerGlobalReceiver(Payloads.Lock.TYPE, (payload, context) -> Voices.setLocks(payload.on()));
		ClientPlayNetworking.registerGlobalReceiver(Payloads.Message.TYPE, (payload, context) -> show(context.client(), payload.text()));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> client.execute(() -> {
			toSend.clear();
			Voices.stop();
		}));
		Locks.register();
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
	}

	private void tick(Minecraft client) {
		if (client.player == null || !Voices.isActive()) return;

		List<String> fresh = Voices.takeNew();
		toSend.addAll(fresh);
		if (!fresh.isEmpty() && client.gui.screen() == null) {
			String more = fresh.size() > 1 ? " (and " + (fresh.size() - 1) + " more)" : "";
			show(client, "New sound: " + SoundNames.pretty(fresh.get(fresh.size() - 1)) + more + " - press N to record it");
		}
		if (++ticks % SEND_TICKS == 0 && !toSend.isEmpty()) {
			ClientPlayNetworking.send(new Payloads.Heard(new ArrayList<>(toSend)));
			toSend.clear();
		}

		while (recordKey.consumeClick()) {
			String sound = Voices.newestMissing();
			if (sound != null) {
				openRecorder(sound);
			} else {
				show(client, "Every sound you've heard is recorded!");
			}
		}
		while (bookKey.consumeClick()) openBook();
	}

	static void show(Minecraft client, String text) {
		if (client.player != null) client.player.sendOverlayMessage(Component.literal(text));
	}

	static void openRecorder(String sound) {
		Minecraft.getInstance().gui.setScreen(new RecordScreen(sound));
	}

	static void openBook() {
		Minecraft.getInstance().gui.setScreen(new SoundBookScreen());
	}
}
