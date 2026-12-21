package voiceyourworld.client;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;

import voiceyourworld.ActionSounds;
import voiceyourworld.SoundNames;

/** Stops an action until somebody has recorded its sound, and opens the recording screen. */
final class Locks {
	/** After you close the screen it stays away this long, so it can't trap you in a fight. */
	private static final long QUIET_MILLIS = 10_000;

	private static final Map<String, Long> CLOSED = new HashMap<>();

	private Locks() { }

	static void register() {
		ClientTickEvents.START_CLIENT_TICK.register(Locks::movement);
		AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
			if (!isMe(player)) return InteractionResult.PASS;
			return check(level.getBlockState(pos).getSounds(level).breakSound().map(sound -> sound.value().location().toString()).orElse(null));
		});
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (!isMe(player)) return InteractionResult.PASS;
			return check(ActionSounds.attack(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString()));
		});
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (!isMe(player)) return InteractionResult.PASS;
			ItemStack stack = player.getItemInHand(hand);
			String block = name(level.getBlockState(hit.getBlockPos()).getBlock());
			// Sneaking with something in your hand uses that instead of the block.
			if (ActionSounds.isClickable(block) && (stack.isEmpty() || !player.isShiftKeyDown())) return check(ActionSounds.useBlock(block));
			if (stack.getItem() instanceof BlockItem item && ActionSounds.useItem("", animation(stack)) == null) {
				BlockState placed = item.getBlock().defaultBlockState();
				return check(placed.getSounds(level).placeSound().map(sound -> sound.value().location().toString()).orElse(null));
			}
			return check(ActionSounds.useItemOnBlock(name(stack)));
		});
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (!isMe(player)) return InteractionResult.PASS;
			ItemStack stack = player.getItemInHand(hand);
			return stack.isEmpty() ? InteractionResult.PASS : check(ActionSounds.useItem(name(stack), animation(stack)));
		});
	}

	/** Walking, jumping and swimming wait for the sound of the block you stand on, or for the swim sound. */
	private static void movement(Minecraft client) {
		Player player = client.player;
		if (player == null || client.level == null || client.gui.screen() != null || player.isSpectator() || player.getAbilities().flying) return;
		KeyMapping[] keys = {client.options.keyUp, client.options.keyDown, client.options.keyLeft, client.options.keyRight, client.options.keyJump};
		boolean moving = false;
		for (KeyMapping key : keys) moving |= key.isDown();
		if (!moving) return;

		String sound = null;
		if (player.isInWater()) {
			sound = "minecraft:entity.player.swim";
		} else if (player.onGround()) {
			sound = client.level.getBlockState(player.blockPosition().below()).getSounds(client.level).stepSound()
					.map(step -> step.value().location().toString()).orElse(null);
		}
		if (check(sound) == InteractionResult.FAIL) {
			// Lets go of the keys. Pressing them again tries again.
			for (KeyMapping key : keys) key.setDown(false);
		}
	}

	/** In singleplayer these events also come from the built-in server. Only the player at the screen counts. */
	private static boolean isMe(Player player) {
		return player == Minecraft.getInstance().player && !player.isSpectator();
	}

	private static String animation(ItemStack stack) {
		return stack.getUseAnimation().name();
	}

	private static String name(Block block) {
		return BuiltInRegistries.BLOCK.getKey(block).toString();
	}

	private static String name(ItemStack stack) {
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
	}

	private static InteractionResult check(String sound) {
		if (sound == null || !Voices.isLocked(sound) || !BuiltInRegistries.SOUND_EVENT.containsKey(Identifier.parse(sound))) {
			return InteractionResult.PASS;
		}
		Voices.want(sound);
		Minecraft client = Minecraft.getInstance();
		if (System.currentTimeMillis() - CLOSED.getOrDefault(sound, 0L) < QUIET_MILLIS) {
			VoiceYourWorldClient.show(client, "Locked! Press N to record " + SoundNames.pretty(sound));
		} else if (client.gui.screen() == null) {
			client.gui.setScreen(new RecordScreen(sound));
		}
		return InteractionResult.FAIL;
	}

	static void closed(String sound) {
		CLOSED.put(sound, System.currentTimeMillis());
	}
}
