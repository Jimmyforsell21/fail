package drawyourworld;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/** Messages between the server and the players. */
public final class Payloads {
	private static final int MAX_ID = 256;
	private static final int MAX_BYTES = Picture.MAX_SIZE * Picture.MAX_SIZE * 4 + 2048;

	private Payloads() { }

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(Start.TYPE, Start.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Unlock.TYPE, Unlock.CODEC);
		PayloadTypeRegistry.clientboundPlay().registerLarge(Painted.TYPE, Painted.CODEC, MAX_BYTES);
		PayloadTypeRegistry.serverboundPlay().registerLarge(Submit.TYPE, Submit.CODEC, MAX_BYTES);
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(DrawYourWorld.ID, path);
	}

	private static void writePicture(RegistryFriendlyByteBuf buf, Picture picture) {
		buf.writeInt(picture.width());
		buf.writeInt(picture.height());
		for (int pixel : picture.pixels()) buf.writeInt(pixel);
	}

	private static Picture readPicture(RegistryFriendlyByteBuf buf) {
		int width = buf.readInt(), height = buf.readInt();
		if (!Picture.validSize(width, height)) throw new IllegalArgumentException("Bad drawing size");
		int[] pixels = new int[width * height];
		for (int i = 0; i < pixels.length; i++) pixels[i] = buf.readInt();
		return new Picture(width, height, pixels);
	}

	/** Server to player, on join: this world uses the mod, and these things are already found. */
	public record Start(List<String> unlocked) implements CustomPacketPayload {
		public static final Type<Start> TYPE = new Type<>(id("start"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Start> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Start payload) -> {
					buf.writeInt(payload.unlocked.size());
					for (String block : payload.unlocked) buf.writeUtf(block, MAX_ID);
				},
				(RegistryFriendlyByteBuf buf) -> {
					int count = buf.readInt();
					List<String> blocks = new ArrayList<>();
					for (int i = 0; i < count; i++) blocks.add(buf.readUtf(MAX_ID));
					return new Start(blocks);
				});

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Server to player: something was found. {@code finder} is true for the player who found it.
	 * For mobs, {@code entity} is the one that was beaten. Otherwise it is -1. */
	public record Unlock(String found, boolean finder, int entity) implements CustomPacketPayload {
		public static final Type<Unlock> TYPE = new Type<>(id("unlock"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Unlock> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Unlock payload) -> {
					buf.writeUtf(payload.found, MAX_ID);
					buf.writeBoolean(payload.finder);
					buf.writeInt(payload.entity);
				},
				(RegistryFriendlyByteBuf buf) -> new Unlock(buf.readUtf(MAX_ID), buf.readBoolean(), buf.readInt()));

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Server to player: show this drawing. */
	public record Painted(String texture, Picture picture) implements CustomPacketPayload {
		public static final Type<Painted> TYPE = new Type<>(id("painted"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Painted> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Painted payload) -> {
					buf.writeUtf(payload.texture, MAX_ID);
					writePicture(buf, payload.picture);
				},
				(RegistryFriendlyByteBuf buf) -> new Painted(buf.readUtf(MAX_ID), readPicture(buf)));

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Player to server: I drew this texture for this thing. */
	public record Submit(String found, String texture, Picture picture) implements CustomPacketPayload {
		public static final Type<Submit> TYPE = new Type<>(id("submit"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Submit> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Submit payload) -> {
					buf.writeUtf(payload.found, MAX_ID);
					buf.writeUtf(payload.texture, MAX_ID);
					writePicture(buf, payload.picture);
				},
				(RegistryFriendlyByteBuf buf) -> new Submit(buf.readUtf(MAX_ID), buf.readUtf(MAX_ID), readPicture(buf)));

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}
}
