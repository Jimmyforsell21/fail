package drawyourworld.client;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingContext;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import drawyourworld.DrawYourWorld;
import drawyourworld.PaintRules;
import drawyourworld.Payloads;

public class DrawYourWorldClient implements ClientModInitializer {
	private static final Set<String> UNLOCKED = new HashSet<>();
	private static final Set<String> FINISHED = new HashSet<>();
	/** Mob textures the player already chose to paint later, so beating the same mob again does not ask again. */
	private static final Set<String> ASKED = new HashSet<>();
	private static final Deque<PaintJob> TO_PAINT = new ArrayDeque<>();

	private static final Pattern PAINTING = Pattern.compile("assetId=([a-z0-9_.:/-]+)");

	private KeyMapping paintKey;
	private KeyMapping bookKey;

	@Override
	public void onInitializeClient() {
		paintKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.drawyourworld.paint", InputConstants.KEY_B, KeyMapping.Category.MISC),
				KeyMappingContext.IN_GAME);
		bookKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.drawyourworld.book", InputConstants.KEY_J, KeyMapping.Category.MISC),
				KeyMappingContext.IN_GAME);

		ClientPlayNetworking.registerGlobalReceiver(Payloads.Start.TYPE, (payload, context) -> {
			TO_PAINT.clear();
			UNLOCKED.clear();
			ASKED.clear();
			UNLOCKED.addAll(payload.unlocked());
			FINISHED.clear();
			FINISHED.addAll(payload.finished());
			CloudPaint.setDrawing(null);
			WorldPaint.start();
			MobPaint.start();
			context.client().levelExtractor.allChanged();
		});
		ClientPlayNetworking.registerGlobalReceiver(Payloads.Finished.TYPE, (payload, context) -> FINISHED.add(payload.found()));
		ClientPlayNetworking.registerGlobalReceiver(Payloads.Unlock.TYPE, (payload, context) -> {
			UNLOCKED.add(payload.found());
			if (!payload.finder()) return;
			PaintJob job = job(context.client(), payload.found(), payload.entity());
			// Skips things with nothing to paint, and ones like stairs that reuse a finished drawing.
			if (job == null || job.finished()) return;
			if (payload.found().startsWith(PaintRules.MOB) && !ASKED.add(job.textures().toString())) return;
			TO_PAINT.add(job);
		});
		ClientPlayNetworking.registerGlobalReceiver(Payloads.Painted.TYPE, (payload, context) -> {
			Identifier texture = Identifier.tryParse(payload.texture());
			if (texture != null) Drawings.set(texture, payload.picture());
		});

		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> client.execute(() -> {
			TO_PAINT.clear();
			UNLOCKED.clear();
			WorldPaint.stop();
			MobPaint.stop();
			CloudPaint.setDrawing(null);
		}));
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
	}

	private void tick(Minecraft client) {
		WorldPaint.tick(client);
		MobPaint.tick(client);
		CloudPaint.tick(client);
		ItemIcons.tick(client);

		while (paintKey.consumeClick()) {
			if (WorldPaint.isActive() && client.player != null) paintTarget(client);
		}

		while (bookKey.consumeClick()) {
			if (WorldPaint.isActive() && client.player != null) client.gui.setScreen(new BookScreen(UNLOCKED, FINISHED));
		}

		if (client.player == null || !client.player.isAlive() || client.gui.screen() != null) return;
		while (!TO_PAINT.isEmpty()) {
			PaintJob job = TO_PAINT.poll();
			// A friend may have painted some of it while it was waiting, so look again. A beaten mob is gone by now.
			if (!job.key().startsWith(PaintRules.MOB)) job = job(client, job.key(), -1);
			if (job.finished()) continue;
			open(client, job);
			return;
		}
	}

	private static void open(Minecraft client, PaintJob job) {
		client.gui.setScreen(new PaintScreen(job, TO_PAINT.size(), TO_PAINT::clear));
	}

	/** Mobs are not around when you click them in the book, so a new one is made just to look at. */
	static void paintFromBook(String key) {
		Minecraft client = Minecraft.getInstance();
		PaintJob job;
		if (key.startsWith(PaintRules.MOB)) {
			var type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(key.substring(PaintRules.MOB.length())));
			Entity entity = type.create(client.level, EntitySpawnReason.SPAWN_ITEM_USE);
			job = entity == null ? null : MobPaint.job(key, entity);
		} else {
			job = job(client, key, -1);
		}
		if (job != null && !job.pages().isEmpty()) client.gui.setScreen(new PaintScreen(job, 0, () -> { }));
	}

	/** The painting you are looking at, read from its description, or null. */
	private static PaintJob paintingInView(Minecraft client, Entity entity) {
		if (!BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath().equals("painting")) return null;
		try {
			Object holder = entity.getClass().getMethod("getVariant").invoke(entity);
			Matcher matcher = PAINTING.matcher(String.valueOf(holder));
			if (!matcher.find()) return null;
			Identifier asset = Identifier.parse(matcher.group(1));
			return PaintJob.painting(Identifier.fromNamespaceAndPath(asset.getNamespace(), "painting/" + asset.getPath()));
		} catch (ReflectiveOperationException e) {
			DrawYourWorld.LOGGER.warn("Could not read this painting", e);
			return null;
		}
	}

	private static PaintJob job(Minecraft client, String key, int entityId) {
		if (key.equals(PaintRules.SKY)) return PaintJob.sky();
		if (key.startsWith(PaintRules.MOB)) {
			Entity entity = client.level == null ? null : client.level.getEntity(entityId);
			return entity == null ? null : MobPaint.job(key, entity);
		}
		if (key.startsWith(PaintRules.ITEM)) return PaintJob.item(Identifier.parse(key.substring(PaintRules.ITEM.length())));
		if (key.equals(PaintRules.WATER) || key.equals(PaintRules.LAVA)) return PaintJob.fluid(key);
		return PaintJob.block(BuiltInRegistries.BLOCK.getValue(Identifier.parse(key)));
	}

	/** The water or lava you are looking at, or null. Ignored underwater, so you can still pick blocks down there. */
	private static String fluidInView(Minecraft client) {
		if (client.player.isUnderWater()) return null;
		if (!(client.player.pick(5, 1, true) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
		Block block = client.level.getBlockState(hit.getBlockPos()).getBlock();
		return block == Blocks.WATER ? PaintRules.WATER : block == Blocks.LAVA ? PaintRules.LAVA : null;
	}

	/** The paint key repaints the mob, water, lava or block you are looking at. If there is none, it repaints what you are holding. */
	private static void paintTarget(Minecraft client) {
		String key = null;
		int entityId = -1;
		ItemStack held = client.player.getMainHandItem();
		if (client.hitResult instanceof EntityHitResult hit && paintingInView(client, hit.getEntity()) instanceof PaintJob painting) {
			if (UNLOCKED.contains(painting.key())) {
				open(client, painting);
			} else {
				client.player.sendOverlayMessage(Component.literal("Pick up a painting first"));
			}
			return;
		}
		if (client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof Mob mob) {
			key = PaintRules.MOB + BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
			entityId = mob.getId();
		} else if (fluidInView(client) != null) {
			key = fluidInView(client);
		} else if (client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
			key = BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(hit.getBlockPos()).getBlock()).toString();
		} else if (!held.isEmpty()) {
			key = DrawYourWorld.itemKey(held.getItem());
		}
		// With an empty hand and nothing in front of you, paint the sky.
		if (key == null) key = PaintRules.SKY;

		if (!key.equals(PaintRules.SKY) && !UNLOCKED.contains(key)) {
			client.player.sendOverlayMessage(Component.literal(entityId >= 0
					? "Beat one of these first"
					: key.startsWith("fluid/") ? "Fill a bucket with this first" : "Mine or pick this up first"));
			return;
		}
		PaintJob job = job(client, key, entityId);
		if (job == null || job.pages().isEmpty()) {
			client.player.sendOverlayMessage(Component.literal("This can't be painted"));
		} else {
			open(client, job);
		}
	}
}
