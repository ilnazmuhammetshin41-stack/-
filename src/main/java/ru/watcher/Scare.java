package ru.watcher;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Скримеры: телефон с песней, фото на весь экран, Пугало в упор. И ловушка «не оборачивайся». */
final class Scare {

	private static final Map<UUID, ItemStack> SAVED_HEAD = new HashMap<>();
	private static final Map<UUID, Long> UNTIL = new HashMap<>();

	private Scare() {}

	/**
	 * Картинка на весь экран: на голову игрока на время надевается предмет с оверлеем камеры (как у тыквы), потом
	 * прежний шлем возвращается. Картинки лежат в assets/thewatcher/textures/misc/NAME.png (16:9).
	 */
	static void overlay(ServerPlayer p, String name, int ticks) {
		UUID id = p.getUUID();
		if (!SAVED_HEAD.containsKey(id)) {
			SAVED_HEAD.put(id, p.getItemBySlot(EquipmentSlot.HEAD).copy());
		}
		Util.runAs(p, "item replace entity @s armor.head with minecraft:paper[max_stack_size=1,"
				+ "equippable={slot:\"head\",camera_overlay:\"thewatcher:misc/" + name + "\"}]");
		long until = Util.now + ticks;
		UNTIL.put(id, until);
		Util.later(ticks, () -> {
			if (UNTIL.getOrDefault(id, 0L) > until) {
				return;                            // за это время включили новую картинку, её уберёт её же таймер
			}
			restore(p);
		});
	}

	private static void restore(ServerPlayer p) {
		UNTIL.remove(p.getUUID());
		ItemStack prev = SAVED_HEAD.remove(p.getUUID());
		if (prev != null) {
			p.setItemSlot(EquipmentSlot.HEAD, prev);
		}
	}

	/** Сервер останавливается или игра сбрасывается: вернуть шлемы, если картинка ещё на экране. */
	static void restoreAll(MinecraftServer server) {
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (SAVED_HEAD.containsKey(p.getUUID())) {
				restore(p);
			}
		}
		SAVED_HEAD.clear();
		UNTIL.clear();
	}

	/** Розовый телефон резко на весь экран и очень громкая песня. */
	static void phone(ServerPlayer p) {
		overlay(p, "phone", 118);        // картинка висит, пока играет вся мелодия
		Voice.fx(p, "phone", 1.0, 1.0);
		Util.chat(p, "§8...");
	}

	/** Фото на весь экран и крик. */
	static void face(ServerPlayer p) {
		overlay(p, "face", 72);
		Voice.fx(p, "scream_face", 1.0, 1.0);
	}

	/** Пугало в упор перед лицом, рык, и пропадает. */
	static void figure(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		Vec3 look = p.getLookAngle();
		double len = Math.max(0.01, Math.hypot(look.x, look.z));
		Vec3 at = p.position().add(look.x / len * 1.6, 0, look.z / len * 1.6);
		UUID id = Actors.scarecrow(level, at, "watcher_actor", 1.45);
		Actors.tp(level, id, at, Actors.yawTo(at, p.position()));
		Voice.fx(p, "roar", 1.0, 1.0);
		Util.runAs(p, "effect give @s minecraft:darkness 3 0 true");
		Util.later(32, () -> Actors.kill(level, id));
	}

	/** Случайный скример: фигура, телефон или фото. */
	static void random(ServerPlayer p) {
		int r = ThreadLocalRandom.current().nextInt(100);
		if (r < 40) {
			figure(p);
		} else if (r < 70) {
			phone(p);
		} else {
			face(p);
		}
	}

	/**
	 * «Не оборачивайся»: голос за спиной. Если игрок обернётся в течение 13 секунд, жёсткий скример.
	 */
	static void dontTurn(ServerPlayer p) {
		Vec3 back = Util.backDir(p);
		Voice.say(p, "W_06", p.position().add(back.scale(3)).add(0, 1, 0));
		boolean[] done = {false};
		for (int t = 20; t <= 260; t += 3) {
			Util.later(t, () -> {
				if (done[0] || !p.isAlive() || Cut.active(p)) {
					return;
				}
				Vec3 look = p.getLookAngle();
				if (look.x * back.x + look.z * back.z > 0.55 * Math.max(0.01, Math.hypot(look.x, look.z))) {
					done[0] = true;
					random(p);
				}
			});
		}
	}
}
