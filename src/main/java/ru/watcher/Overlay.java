package ru.watcher;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * Картинка поверх экрана (оверлей камеры, как у тыквы на голове): на время на голову надевается бумага с оверлеем,
 * прежний предмет головы сохраняется и потом возвращается. Картинки: textures/misc/NAME.png (16:9).
 * Так сделаны скримеры, кино-полосы (lb) и плавные затемнения (lb_f1, lb_f2, lb_black).
 */
final class Overlay {

	private static final Map<UUID, ItemStack> SAVED = new HashMap<>();
	private static final Map<UUID, String> CURRENT = new HashMap<>();
	private static final Map<UUID, Long> FLASH_UNTIL = new HashMap<>();
	/** Что вернуть после короткой картинки (например, кино-полосы). */
	private static final Map<UUID, String> BASE = new HashMap<>();

	private Overlay() {}

	static String current(ServerPlayer p) {
		return CURRENT.get(p.getUUID());
	}

	/** Поставить картинку надолго (до clear или следующей show). */
	static void show(ServerPlayer p, String name) {
		UUID id = p.getUUID();
		if (!SAVED.containsKey(id)) {
			SAVED.put(id, p.getItemBySlot(EquipmentSlot.HEAD).copy());
		}
		if (name.equals(CURRENT.get(id))) {
			return;
		}
		CURRENT.put(id, name);
		Util.runAs(p, "item replace entity @s armor.head with minecraft:paper[max_stack_size=1,"
				+ "equippable={slot:\"head\",camera_overlay:\"thewatcher:misc/" + name + "\"}]");
	}

	/** Постоянная картинка под короткими (например, кино-полосы), null: ничего. */
	static void base(ServerPlayer p, String name) {
		if (name == null) {
			BASE.remove(p.getUUID());
		} else {
			BASE.put(p.getUUID(), name);
		}
		if (FLASH_UNTIL.getOrDefault(p.getUUID(), 0L) > Util.now) {
			return;
		}
		if (name == null) {
			clear(p);
		} else {
			show(p, name);
		}
	}

	/** Короткая картинка на ticks тиков, потом вернётся постоянная (или голова как была). */
	static void flash(ServerPlayer p, String name, int ticks) {
		UUID id = p.getUUID();
		long until = Util.now + ticks;
		FLASH_UNTIL.put(id, until);
		show(p, name);
		Util.later(ticks, () -> {
			if (FLASH_UNTIL.getOrDefault(id, 0L) > until) {
				return;
			}
			FLASH_UNTIL.remove(id);
			String b = BASE.get(id);
			if (b != null) {
				show(p, b);
			} else {
				clear(p);
			}
		});
	}

	/** Убрать картинку и вернуть то, что было на голове. */
	static void clear(ServerPlayer p) {
		UUID id = p.getUUID();
		CURRENT.remove(id);
		ItemStack prev = SAVED.remove(id);
		if (prev != null) {
			p.setItemSlot(EquipmentSlot.HEAD, prev);
		}
	}

	static void reset(ServerPlayer p) {
		BASE.remove(p.getUUID());
		FLASH_UNTIL.remove(p.getUUID());
		clear(p);
	}

	/** Сервер останавливается: вернуть всем головы. */
	static void restoreAll(MinecraftServer server) {
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			reset(p);
		}
		SAVED.clear();
		CURRENT.clear();
		BASE.clear();
		FLASH_UNTIL.clear();
	}
}
