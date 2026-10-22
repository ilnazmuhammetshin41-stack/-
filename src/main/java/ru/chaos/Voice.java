package ru.chaos;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Голосовые фразы: звук из мода (assets/chaosmod/sounds/voice) + тот же текст в чат,
 * чтобы было понятно, даже если звук не слышно.
 */
final class Voice {

	/** На каком расстоянии слышно и видно в чате. */
	static final double RADIUS = 64;

	/** Татарские ругательства: ключ звука и текст. */
	static final String[][] SWEARS = {
			{"sw_kutakbash", "Кутак баш!"},
			{"sw_ishak", "Ишәк башы!"},
			{"sw_sasy", "Сасы күт!"},
			{"sw_shaitan", "Шайтан алгыры!"},
			{"sw_anan", "Анаңны сегим!"},
			{"sw_jular", "Җүләр! Тинтәк!"},
			{"kutak", "Кутак калганнарга!"}
	};

	private Voice() {}

	/**
	 * Сказать фразу голосом и написать в чат.
	 * @param key     имя звука без префикса (voice/pig_angry.ogg -> "pig_angry")
	 * @param speaker кто говорит (для чата)
	 * @param color   цвет имени в чате (код §)
	 * @param pitch   высота голоса (1 = как записано)
	 */
	static void say(ServerLevel level, Vec3 pos, String key, String speaker, String color, String text, double pitch) {
		// два раза подряд: громкость складывается, голос перекрывает музыку и шум
		Fx.soundCat(level, pos, "chaosmod:voice." + key, "voice", 4, pitch);
		Fx.soundCat(level, pos, "chaosmod:voice." + key, "voice", 4, pitch);
		chat(level, pos, color + "<" + speaker + "> §f" + text);
	}

	static void say(ServerLevel level, Vec3 pos, String key, String speaker, String color, String text) {
		say(level, pos, key, speaker, color, text, 1);
	}

	/** Случайный татарский мат. */
	static void swear(ServerLevel level, Vec3 pos, String speaker, String color, double pitch) {
		String[] s = SWEARS[ThreadLocalRandom.current().nextInt(SWEARS.length)];
		say(level, pos, s[0], speaker, color, s[1], pitch);
	}

	/** Сообщение в чат всем игрокам рядом. */
	static void chat(ServerLevel level, Vec3 pos, String text) {
		Component msg = Component.literal(text);
		for (ServerPlayer p : level.players()) {
			if (p.position().distanceToSqr(pos) <= RADIUS * RADIUS) {
				p.sendSystemMessage(msg);
			}
		}
	}
}
