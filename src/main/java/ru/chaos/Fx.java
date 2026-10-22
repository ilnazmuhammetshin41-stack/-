package ru.chaos;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Визуальные и звуковые эффекты: разноцветные титры по центру экрана, звуки, частицы, шлейфы.
 * Всё делается обычными командами Minecraft (title, playsound, particle).
 */
final class Fx {

	private Fx() {}

	// ====== Текст ======

	static String esc(String s) {
		return s.replace("\\", "\\\\").replace("\"", "\\\"");
	}

	/** Один цвет: {text:"...",color:"gold",bold:true} */
	static String colored(String text, String color, boolean bold) {
		return "{text:\"" + esc(text) + "\",color:\"" + color + "\"" + (bold ? ",bold:true" : "") + "}";
	}

	/** Радуга: каждая буква своим цветом, начиная со случайного оттенка. */
	static String rainbow(String text, boolean bold) {
		float start = ThreadLocalRandom.current().nextFloat();
		StringBuilder sb = new StringBuilder("[\"\"");
		int len = text.codePointCount(0, text.length());
		int i = 0;
		for (int off = 0; off < text.length(); ) {
			int cp = text.codePointAt(off);
			off += Character.charCount(cp);
			String ch = new String(Character.toChars(cp));
			float hue = (start + (float) i / Math.max(len, 8) * 0.8f) % 1f;
			sb.append(",").append(colored(ch, hex(hue), bold));
			i++;
		}
		return sb.append("]").toString();
	}

	/** Цвет из оттенка (0..1) при полной яркости. */
	static String hex(float hue) {
		float h = hue * 6f;
		int sector = (int) Math.floor(h) % 6;
		float f = h - (float) Math.floor(h);
		float r, g, b;
		switch (sector) {
			case 0 -> { r = 1; g = f; b = 0; }
			case 1 -> { r = 1 - f; g = 1; b = 0; }
			case 2 -> { r = 0; g = 1; b = f; }
			case 3 -> { r = 0; g = 1 - f; b = 1; }
			case 4 -> { r = f; g = 0; b = 1; }
			default -> { r = 1; g = 0; b = 1 - f; }
		}
		return String.format("#%02X%02X%02X", (int) (r * 255), (int) (g * 255), (int) (b * 255));
	}

	// ====== Титры по центру экрана ======

	/** target: UUID игрока или селектор (@a). title/subtitle: готовые текстовые компоненты (subtitle может быть null). */
	static void title(ServerLevel level, String target, String title, String subtitle, int stay) {
		Vec3 at = Vec3.ZERO;
		ChaosMod.run(level, at, "title " + target + " times 4 " + stay + " 12");
		if (subtitle != null) {
			ChaosMod.run(level, at, "title " + target + " subtitle " + subtitle);
		} else {
			ChaosMod.run(level, at, "title " + target + " subtitle \"\"");
		}
		ChaosMod.run(level, at, "title " + target + " title " + title);
	}

	/** Большая радужная надпись игроку + жёлтый подзаголовок. */
	static void bigTitle(ServerPlayer p, String text, String subtitle) {
		ServerLevel level = (ServerLevel) p.level();
		title(level, p.getStringUUID(), rainbow(text, true),
				subtitle == null ? null : colored(subtitle, "yellow", false), 40);
	}

	/** Надпись над хотбаром (для мелочей, чтобы не перебивать титры). */
	static void actionBar(ServerLevel level, String target, String component) {
		ChaosMod.run(level, Vec3.ZERO, "title " + target + " actionbar " + component);
	}

	// ====== Звуки ======

	static void sound(ServerLevel level, Vec3 pos, String sound, double volume, double pitch) {
		soundCat(level, pos, sound, "master", volume, pitch);
	}

	/** category: master, music, voice, ... (у голоса и музыки в настройках звука свои ползунки). */
	static void soundCat(ServerLevel level, Vec3 pos, String sound, String category, double volume, double pitch) {
		ChaosMod.run(level, pos, "playsound " + sound + " " + category + " @a " + ChaosMod.n(pos.x) + " " + ChaosMod.n(pos.y) + " "
				+ ChaosMod.n(pos.z) + " " + ChaosMod.n(volume) + " " + ChaosMod.n(pitch));
	}

	/** Звук прямо в уши одному игроку. */
	static void soundTo(ServerPlayer p, String sound, double volume, double pitch) {
		soundToCat(p, sound, "master", volume, pitch);
	}

	static void soundToCat(ServerPlayer p, String sound, String category, double volume, double pitch) {
		ServerLevel level = (ServerLevel) p.level();
		ChaosMod.run(level, p.position(), "execute as " + p.getStringUUID() + " at @s run playsound " + sound
				+ " " + category + " @s ~ ~ ~ " + ChaosMod.n(volume) + " " + ChaosMod.n(pitch) + " 1");
	}

	// ====== Частицы ======

	static void particles(ServerLevel level, Vec3 pos, String particle, double spread, double speed, int count) {
		String d = ChaosMod.n(spread);
		ChaosMod.run(level, pos, "particle " + particle + " " + ChaosMod.n(pos.x) + " " + ChaosMod.n(pos.y) + " "
				+ ChaosMod.n(pos.z) + " " + d + " " + d + " " + d + " " + ChaosMod.n(speed) + " " + count + " force");
	}

	/** Шлейф частиц за сущностью (по UUID) в течение ticks. */
	static void trail(ServerLevel level, String uuid, String particle, int ticks, int count) {
		for (int t = 0; t < ticks; t += 2) {
			ChaosMod.later(t, () -> ChaosMod.run(level, Vec3.ZERO, "execute as " + uuid
					+ " at @s run particle " + particle + " ~ ~0.5 ~ 0.25 0.25 0.25 0.02 " + count + " force"));
		}
	}

	// ====== Готовые наборы ======

	/** Хорошее событие: тотем, звёздочки, фанфары. */
	static void good(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		Vec3 c = p.position().add(0, 1, 0);
		particles(level, c, "minecraft:totem_of_undying", 1.2, 0.6, 120);
		particles(level, c, "minecraft:happy_villager", 1.5, 0.1, 40);
		soundTo(p, "minecraft:ui.toast.challenge_complete", 1, 1.2);
		soundTo(p, "minecraft:entity.player.levelup", 1, 0.8);
	}

	/** Плохое событие: дым, злые жители, жуткий звук. */
	static void bad(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		Vec3 c = p.position().add(0, 1, 0);
		particles(level, c, "minecraft:angry_villager", 1.2, 0.1, 15);
		particles(level, c, "minecraft:large_smoke", 1.0, 0.05, 40);
		soundTo(p, "minecraft:entity.elder_guardian.curse", 0.7, 1.3);
	}

	/** Странное событие: портал, ведьмины искры, звук эндермена. */
	static void weird(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		Vec3 c = p.position().add(0, 1, 0);
		particles(level, c, "minecraft:portal", 1.5, 0.8, 150);
		particles(level, c, "minecraft:witch", 1.2, 0.1, 40);
		soundTo(p, "minecraft:entity.enderman.teleport", 1, 0.6);
	}
}
