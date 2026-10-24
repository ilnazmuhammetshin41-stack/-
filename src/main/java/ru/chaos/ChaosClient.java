package ru.chaos;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * Клавиши вселения (в настройках управления, раздел «Chaos Mod»): V — вселиться в моба, на которого смотришь,
 * а если уже вселён — выйти; R — способность моба. Клавиши просто отправляют серверу команды /possess и /ab,
 * поэтому отдельная сеть не нужна. Любая ошибка здесь только отключает клавиши, игра работает как раньше
 * (команды /possess, /out и /ab остаются).
 */
public class ChaosClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		try {
			KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("chaosmod", "main"));
			KeyMapping possess = KeyMappingHelper.registerKeyMapping(
					new KeyMapping("key.chaosmod.possess", InputConstants.Type.KEYSYM, InputConstants.KEY_V, category));
			KeyMapping ability = KeyMappingHelper.registerKeyMapping(
					new KeyMapping("key.chaosmod.ability", InputConstants.Type.KEYSYM, InputConstants.KEY_R, category));
			ClientTickEvents.END_CLIENT_TICK.register(client -> {
				try {
					while (possess.consumeClick()) {
						send(client, "possess");
					}
					while (ability.consumeClick()) {
						send(client, "ab");
					}
				} catch (Throwable t) {
					ChaosMod.LOGGER.warn("[chaosmod] клавиши вселения: {}", t.toString());
				}
			});
		} catch (Throwable t) {
			ChaosMod.LOGGER.warn("[chaosmod] клавиши вселения не включились (работают команды): {}", t.toString());
		}
	}

	private static void send(Minecraft client, String command) {
		if (client.player != null && client.player.connection != null) {
			client.player.connection.sendCommand(command);
		}
	}
}
