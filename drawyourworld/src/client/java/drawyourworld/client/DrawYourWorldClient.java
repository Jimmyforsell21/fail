package drawyourworld.client;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingContext;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import drawyourworld.Payloads;

public class DrawYourWorldClient implements ClientModInitializer {
	private static final Set<String> UNLOCKED = new HashSet<>();
	private static final Deque<String> TO_PAINT = new ArrayDeque<>();

	private KeyMapping paintKey;

	@Override
	public void onInitializeClient() {
		paintKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.drawyourworld.paint", InputConstants.KEY_B, KeyMapping.Category.MISC),
				KeyMappingContext.IN_GAME);

		ClientPlayNetworking.registerGlobalReceiver(Payloads.Start.TYPE, (payload, context) -> {
			TO_PAINT.clear();
			UNLOCKED.clear();
			UNLOCKED.addAll(payload.unlocked());
			WorldPaint.start();
			context.client().levelExtractor.allChanged();
		});
		ClientPlayNetworking.registerGlobalReceiver(Payloads.Unlock.TYPE, (payload, context) -> {
			UNLOCKED.add(payload.block());
			if (payload.finder()) TO_PAINT.add(payload.block());
		});
		ClientPlayNetworking.registerGlobalReceiver(Payloads.Painted.TYPE, (payload, context) -> {
			Identifier texture = Identifier.tryParse(payload.texture());
			if (texture != null) WorldPaint.setDrawing(texture, payload.pixels());
		});

		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> client.execute(() -> {
			TO_PAINT.clear();
			UNLOCKED.clear();
			WorldPaint.stop();
		}));
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
	}

	private void tick(Minecraft client) {
		WorldPaint.tick(client);

		while (paintKey.consumeClick()) {
			if (WorldPaint.isActive() && client.player != null) paintTarget(client);
		}

		if (client.player == null || !client.player.isAlive() || client.gui.screen() != null) return;
		while (!TO_PAINT.isEmpty()) {
			String id = TO_PAINT.poll();
			Block block = BuiltInRegistries.BLOCK.getValue(Identifier.parse(id));
			BlockTextures textures = BlockTextures.of(block);
			// Skip blocks with nothing to paint, and ones like stairs that reuse a finished drawing.
			if (textures.all().stream().allMatch(WorldPaint::isDrawn)) continue;
			client.gui.setScreen(new PaintScreen(id, block.getName(), textures));
			return;
		}
	}

	/** The paint key repaints the block you are looking at, or the one in your hand. */
	private static void paintTarget(Minecraft client) {
		Block block = null;
		if (client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
			block = client.level.getBlockState(hit.getBlockPos()).getBlock();
		} else if (client.player.getMainHandItem().getItem() instanceof BlockItem item) {
			block = item.getBlock();
		}
		if (block == null) return;

		String id = BuiltInRegistries.BLOCK.getKey(block).toString();
		BlockTextures textures = BlockTextures.of(block);
		if (!UNLOCKED.contains(id)) {
			client.player.sendOverlayMessage(Component.literal("Mine or pick up this block first"));
		} else if (textures.pages().isEmpty()) {
			client.player.sendOverlayMessage(Component.literal("This block can't be painted"));
		} else {
			client.gui.setScreen(new PaintScreen(id, block.getName(), textures));
		}
	}
}
