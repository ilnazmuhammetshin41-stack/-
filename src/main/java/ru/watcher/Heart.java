package ru.watcher;

import net.minecraft.server.level.ServerPlayer;

/**
 * Сердцебиение. Чем страшнее (Пугало ближе, давление пещеры выше, стадия глубже), тем чаще и громче.
 * Вдали от опасности тишина.
 */
final class Heart {

	private static long next = 0;
	private static double override = -1;
	private static long overrideUntil = 0;

	private Heart() {}

	/** Принудительный уровень 0..1 на несколько секунд (команда для проверки). */
	static void force(double level, int seconds) {
		override = level;
		overrideUntil = Util.now + 20L * seconds;
	}

	private static double lerp(double a, double b, double t) {
		return a + (b - a) * t;
	}

	/** Раз в 5 тиков. figure: близость Пугала 0..1 (0 нет), stage: стадия страха 0..3. */
	static void tick(ServerPlayer p, double figure, int stage) {
		double level = Math.max(figure, Math.max(Cave.pressureOf(p) * 0.95, stage >= 3 ? 0.18 : stage == 2 ? 0.10 : 0));
		if (override >= 0 && Util.now < overrideUntil) {
			level = override;
		}
		if (level < 0.08 || Util.now < next) {
			return;
		}
		// чем ближе опасность, тем чаще: далеко один удар раз в ~3 секунды, вплотную около 6 ударов в секунду
		next = Util.now + (long) lerp(60, 4, Math.sqrt(level));
		double vol = lerp(0.8, 3.0, level);
		double pitch = lerp(0.8, 1.25, level);
		Util.playHead(p, "minecraft:entity.warden.heartbeat", "master", vol, pitch);
		if (level > 0.35) {                    // громче: тот же звук слоями (громкость выше 1.0 не нарастает)
			Util.playHead(p, "minecraft:entity.warden.heartbeat", "master", vol, pitch * 0.9);
		}
		if (level > 0.7) {
			Util.playHead(p, "minecraft:entity.warden.heartbeat", "master", vol, pitch * 0.8);
			Util.later(2, () -> Util.playHead(p, "minecraft:entity.warden.heartbeat", "master", vol, pitch * 0.95));
		}
	}
}
