package ru.watcher;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Скримеры: телефон с песней, фото на весь экран, Пугало в упор. И ловушка «не оборачивайся». */
final class Scare {

	/** Символы шрифта thewatcher:scare (картинки на весь экран). */
	static final String PHONE_GLYPH = "";
	static final String FACE_GLYPH = "";

	private Scare() {}

	private static String glyph(String ch) {
		return "{text:\"" + ch + "\",font:\"thewatcher:scare\"}";
	}

	/** Розовый телефон резко на весь экран и очень громкая песня. */
	static void phone(ServerPlayer p) {
		Util.title(p, glyph(PHONE_GLYPH), 0, 50, 6);
		Voice.fx(p, "phone", 1.0, 1.0);
		Util.runAs(p, "effect give @s minecraft:darkness 3 0 true");
		Util.chat(p, "§8...");
	}

	/** Фото на весь экран и крик. */
	static void face(ServerPlayer p) {
		Util.title(p, glyph(FACE_GLYPH), 0, 45, 6);
		Voice.fx(p, "scream_face", 1.0, 1.0);
		Util.runAs(p, "effect give @s minecraft:darkness 3 0 true");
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
