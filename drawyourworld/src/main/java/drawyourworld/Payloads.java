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

	private Payloads() { }

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(Start.TYPE, Start.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Unlock.TYPE, Unlock.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Painted.TYPE, Painted.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Submit.TYPE, Submit.CODEC);
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(DrawYourWorld.ID, path);
	}

	private static void writePixels(RegistryFriendlyByteBuf buf, int[] pixels) {
		for (int i = 0; i < PaintStore.PIXELS; i++) buf.writeInt(pixels[i]);
	}

	private static int[] readPixels(RegistryFriendlyByteBuf buf) {
		int[] pixels = new int[PaintStore.PIXELS];
		for (int i = 0; i < pixels.length; i++) pixels[i] = buf.readInt();
		return pixels;
	}

	/** Server to player, on join: this world uses the mod, and these blocks are already found. */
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

	/** Server to player: a block was found. {@code finder} is true for the player who found it. */
	public record Unlock(String block, boolean finder) implements CustomPacketPayload {
		public static final Type<Unlock> TYPE = new Type<>(id("unlock"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Unlock> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Unlock payload) -> {
					buf.writeUtf(payload.block, MAX_ID);
					buf.writeBoolean(payload.finder);
				},
				(RegistryFriendlyByteBuf buf) -> new Unlock(buf.readUtf(MAX_ID), buf.readBoolean()));

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Server to player: show this drawing. */
	public record Painted(String texture, int[] pixels) implements CustomPacketPayload {
		public static final Type<Painted> TYPE = new Type<>(id("painted"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Painted> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Painted payload) -> {
					buf.writeUtf(payload.texture, MAX_ID);
					writePixels(buf, payload.pixels);
				},
				(RegistryFriendlyByteBuf buf) -> new Painted(buf.readUtf(MAX_ID), readPixels(buf)));

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Player to server: I drew this texture for this block. */
	public record Submit(String block, String texture, int[] pixels) implements CustomPacketPayload {
		public static final Type<Submit> TYPE = new Type<>(id("submit"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Submit> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Submit payload) -> {
					buf.writeUtf(payload.block, MAX_ID);
					buf.writeUtf(payload.texture, MAX_ID);
					writePixels(buf, payload.pixels);
				},
				(RegistryFriendlyByteBuf buf) -> new Submit(buf.readUtf(MAX_ID), buf.readUtf(MAX_ID), readPixels(buf)));

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}
}
