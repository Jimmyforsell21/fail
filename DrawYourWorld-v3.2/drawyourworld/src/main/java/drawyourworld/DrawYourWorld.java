package drawyourworld;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.LevelResource;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

/** The shared half of the mod: it runs on the server, or inside a singleplayer world. */
public class DrawYourWorld implements ModInitializer {
	public static final String ID = "drawyourworld";
	public static final Logger LOGGER = LoggerFactory.getLogger("Draw Your World");

	private static final int INVENTORY_CHECK_TICKS = 10;
	private static final int SAVE_TICKS = 20 * 30;

	private final PaintStore store = new PaintStore();
	private int ticks;

	@Override
	public void onInitialize() {
		Payloads.register();

		ServerLifecycleEvents.SERVER_STARTED.register(this::load);
		ServerLifecycleEvents.SERVER_STOPPING.register(this::save);

		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> {
			ServerPlayer player = listener.player;
			send(player, new Payloads.Start(new ArrayList<>(store.unlocked), new ArrayList<>(store.finished)));
			store.paints.forEach((texture, picture) -> send(player, new Payloads.Painted(texture, picture)));
		});

		PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
			if (player instanceof ServerPlayer serverPlayer) unlock(serverPlayer, blockKey(state.getBlock()), -1);
		});

		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof Mob && source.getEntity() instanceof ServerPlayer player) {
				String key = PaintRules.MOB + BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
				// Sent every time, because the next one may have a different look (such as a cold-biome cow).
				if (!unlock(player, key, entity.getId())) send(player, new Payloads.Unlock(key, true, entity.getId()));
			}
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			ticks++;
			if (ticks % INVENTORY_CHECK_TICKS == 0) {
				for (ServerPlayer player : server.getPlayerList().getPlayers()) checkInventory(player);
			}
			if (ticks % SAVE_TICKS == 0) save(server);
		});

		ServerPlayNetworking.registerGlobalReceiver(Payloads.Submit.TYPE,
				(payload, context) -> receive(context.player(), payload));
	}

	private void checkInventory(ServerPlayer player) {
		if (player.isInWater()) unlock(player, PaintRules.WATER, -1);
		var inventory = player.getInventory();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) continue;
			unlock(player, itemKey(stack.getItem()), -1);
			if (stack.getItem() == Items.WATER_BUCKET) unlock(player, PaintRules.WATER, -1);
			if (stack.getItem() == Items.LAVA_BUCKET) unlock(player, PaintRules.LAVA, -1);
		}
	}

	public static String itemKey(Item item) {
		String block = item instanceof BlockItem blockItem ? blockKey(blockItem.getBlock()) : null;
		return PaintRules.itemKey(BuiltInRegistries.ITEM.getKey(item).toString(), block);
	}

	private static String blockKey(Block block) {
		return BuiltInRegistries.BLOCK.getKey(block).toString();
	}

	/** Returns false if it was already found. */
	private boolean unlock(ServerPlayer player, String key, int entity) {
		if (!store.unlocked.add(key)) return false;
		store.dirty = true;
		for (ServerPlayer other : player.level().getServer().getPlayerList().getPlayers()) {
			send(other, new Payloads.Unlock(key, other == player, entity));
		}
		return true;
	}

	private void receive(ServerPlayer player, Payloads.Submit payload) {
		Picture picture = payload.picture();
		Identifier texture = Identifier.tryParse(payload.texture());
		boolean found = payload.found().equals(PaintRules.SKY) || store.unlocked.contains(payload.found());
		if (!found || texture == null) return;
		if (!PaintRules.mayPaint(payload.found(), texture.getPath(), picture.width(), picture.height())) return;
		String id = texture.toString();
		if (!store.paints.containsKey(id) && store.paints.size() >= PaintStore.MAX_PAINTS) return;

		store.paints.put(id, picture);
		store.dirty = true;
		boolean first = store.finished.add(payload.found());
		for (ServerPlayer other : player.level().getServer().getPlayerList().getPlayers()) {
			send(other, new Payloads.Painted(id, picture));
			if (first) send(other, new Payloads.Finished(payload.found()));
		}
	}

	/** Players without the mod are skipped, so they can still join. */
	private static void send(ServerPlayer player, CustomPacketPayload payload) {
		if (ServerPlayNetworking.canSend(player, payload.type())) ServerPlayNetworking.send(player, payload);
	}

	private static Path file(MinecraftServer server) {
		return server.getWorldPath(LevelResource.DATA).resolve("drawyourworld.dat");
	}

	private void load(MinecraftServer server) {
		Path file = file(server);
		try {
			store.load(file);
		} catch (IOException e) {
			LOGGER.error("Could not read the drawings. Keeping the old file as a backup.", e);
			store.unlocked.clear();
			store.finished.clear();
			store.paints.clear();
			try {
				Files.move(file, file.resolveSibling("drawyourworld-broken-" + System.currentTimeMillis() + ".dat"));
			} catch (IOException moveError) {
				LOGGER.error("Could not back up the old drawings file", moveError);
			}
		}
	}

	private void save(MinecraftServer server) {
		if (!store.dirty) return;
		try {
			store.save(file(server));
		} catch (IOException e) {
			LOGGER.error("Could not save the drawings", e);
		}
	}
}
