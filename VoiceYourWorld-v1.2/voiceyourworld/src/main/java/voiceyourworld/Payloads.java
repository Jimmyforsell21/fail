package voiceyourworld;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/** Messages between the server and the players. */
public final class Payloads {
	private static final int MAX_TEXT = 256;
	private static final int MAX_BYTES = Recording.MAX_LENGTH / 2 + 2048;
	private static final int MAX_LIST = 9000;

	private Payloads() { }

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(Start.TYPE, Start.CODEC);
		PayloadTypeRegistry.clientboundPlay().registerLarge(Recorded.TYPE, Recorded.CODEC, MAX_BYTES);
		PayloadTypeRegistry.clientboundPlay().register(Removed.TYPE, Removed.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Lock.TYPE, Lock.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Message.TYPE, Message.CODEC);
		PayloadTypeRegistry.serverboundPlay().registerLarge(Submit.TYPE, Submit.CODEC, MAX_BYTES);
		PayloadTypeRegistry.serverboundPlay().register(Heard.TYPE, Heard.CODEC);
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(VoiceYourWorld.ID, path);
	}

	private static void writeNames(RegistryFriendlyByteBuf buf, List<String> names) {
		buf.writeInt(names.size());
		for (String name : names) buf.writeUtf(name, MAX_TEXT);
	}

	private static List<String> readNames(RegistryFriendlyByteBuf buf) {
		int count = buf.readInt();
		if (count < 0 || count > MAX_LIST) throw new IllegalArgumentException("Too many sounds");
		List<String> names = new ArrayList<>();
		for (int i = 0; i < count; i++) names.add(buf.readUtf(MAX_TEXT));
		return names;
	}

	private static void writeSound(RegistryFriendlyByteBuf buf, int length, byte[] data) {
		buf.writeInt(length);
		buf.writeInt(data.length);
		buf.writeBytes(data);
	}

	private static byte[] readSound(RegistryFriendlyByteBuf buf, int length) {
		int bytes = buf.readInt();
		if (!Recording.valid(length, bytes)) throw new IllegalArgumentException("Bad recording");
		byte[] data = new byte[bytes];
		buf.readBytes(data);
		return data;
	}

	/** Server to player, on join. The recordings follow one by one. */
	public record Start(boolean silence, List<String> heard) implements CustomPacketPayload {
		public static final Type<Start> TYPE = new Type<>(id("start"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Start> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Start payload) -> {
					buf.writeBoolean(payload.silence);
					writeNames(buf, payload.heard);
				},
				(RegistryFriendlyByteBuf buf) -> new Start(buf.readBoolean(), readNames(buf)));

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Server to player: use this recording. {@code mine} is true for the player who made it. */
	public record Recorded(String sound, String owner, boolean mine, int length, byte[] data) implements CustomPacketPayload {
		public static final Type<Recorded> TYPE = new Type<>(id("recorded"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Recorded> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Recorded payload) -> {
					buf.writeUtf(payload.sound, MAX_TEXT);
					buf.writeUtf(payload.owner, MAX_TEXT);
					buf.writeBoolean(payload.mine);
					writeSound(buf, payload.length, payload.data);
				},
				(RegistryFriendlyByteBuf buf) -> {
					String sound = buf.readUtf(MAX_TEXT), owner = buf.readUtf(MAX_TEXT);
					boolean mine = buf.readBoolean();
					int length = buf.readInt();
					return new Recorded(sound, owner, mine, length, readSound(buf, length));
				});

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Server to player: this recording was deleted, so the sound is open again. */
	public record Removed(String sound) implements CustomPacketPayload {
		public static final Type<Removed> TYPE = new Type<>(id("removed"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Removed> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Removed payload) -> buf.writeUtf(payload.sound, MAX_TEXT),
				(RegistryFriendlyByteBuf buf) -> new Removed(buf.readUtf(MAX_TEXT)));

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Server to player, once every recording has been sent: whether actions without a recording are locked. */
	public record Lock(boolean on) implements CustomPacketPayload {
		public static final Type<Lock> TYPE = new Type<>(id("lock"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Lock> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Lock payload) -> buf.writeBoolean(payload.on),
				(RegistryFriendlyByteBuf buf) -> new Lock(buf.readBoolean()));

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Server to player: a short note to show above the hotbar. */
	public record Message(String text) implements CustomPacketPayload {
		public static final Type<Message> TYPE = new Type<>(id("message"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Message> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Message payload) -> buf.writeUtf(payload.text, MAX_TEXT),
				(RegistryFriendlyByteBuf buf) -> new Message(buf.readUtf(MAX_TEXT)));

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Player to server: I recorded this. */
	public record Submit(String sound, int length, byte[] data) implements CustomPacketPayload {
		public static final Type<Submit> TYPE = new Type<>(id("submit"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Submit> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Submit payload) -> {
					buf.writeUtf(payload.sound, MAX_TEXT);
					writeSound(buf, payload.length, payload.data);
				},
				(RegistryFriendlyByteBuf buf) -> {
					String sound = buf.readUtf(MAX_TEXT);
					int length = buf.readInt();
					return new Submit(sound, length, readSound(buf, length));
				});

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Player to server: I came across these sounds. */
	public record Heard(List<String> sounds) implements CustomPacketPayload {
		public static final Type<Heard> TYPE = new Type<>(id("heard"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Heard> CODEC = StreamCodec.of(
				(RegistryFriendlyByteBuf buf, Heard payload) -> writeNames(buf, payload.sounds),
				(RegistryFriendlyByteBuf buf) -> new Heard(readNames(buf)));

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}
}
