package ru.chaos;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.phys.Vec3;

/**
 * Шкала позора: растёт от смертей, падений, лавы, огня и утоплений, медленно остывает.
 * Когда заполнится, чат голосует: наказать игрока или помиловать.
 */
final class Shame {

	static final int MAX = 100;
	private static final String BAR = "chaosmod:shame";

	private static int value = 0;
	private static boolean full = false;
	private static boolean shown = false;
	private static int lastShown = -1;

	private Shame() {}

	static int value() {
		return value;
	}

	static boolean isFull() {
		return full;
	}

	/** Обнулить после голосования о наказании. */
	static void reset() {
		value = 0;
		full = false;
		shown = false;
		lastShown = -1;
	}

	static void add(int amount, String why) {
		if (full || amount <= 0) {
			return;
		}
		value = Math.min(MAX, value + amount);
		if (value >= MAX) {
			full = true;
		}
		ChaosMod.LOGGER.info("[chaosmod] шкала позора +{} ({}), теперь {}", amount, why, value);
	}

	static void register() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> reset());

		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
			if (!(entity instanceof ServerPlayer) || damageTaken <= 0) {
				return;
			}
			if (source.is(DamageTypes.FALL)) {
				add(damageTaken >= 4 ? 10 : 4, "падение");
			} else if (isFireOrLava(source)) {
				add(8, "огонь или лава");
			} else if (source.is(DamageTypes.DROWN)) {
				add(8, "утопление");
			} else if (damageTaken >= 6) {
				add(4, "сильный удар");
			}
		});

		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer) {
				add(30, "смерть");
			}
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			try {
				tick(server);
			} catch (Exception e) {
				ChaosMod.LOGGER.warn("[chaosmod] ошибка шкалы позора: {}", e.toString());
			}
		});
	}

	private static boolean isFireOrLava(DamageSource s) {
		return s.is(DamageTypes.LAVA) || s.is(DamageTypes.IN_FIRE) || s.is(DamageTypes.ON_FIRE);
	}

	private static void tick(MinecraftServer server) {
		long now = ChaosMod.now;
		// остывает на 1 раз в 20 секунд
		if (!full && value > 0 && now % 400 == 0) {
			value--;
		}
		if (now % 20 != 0) {
			return;
		}
		if (value > 0 && !shown) {
			ChaosMod.run(server.overworld(), Vec3.ZERO, "bossbar remove " + BAR);
			ChaosMod.run(server.overworld(), Vec3.ZERO, "bossbar add " + BAR + " \"Шкала позора\"");
			ChaosMod.run(server.overworld(), Vec3.ZERO, "bossbar set " + BAR + " color red");
			ChaosMod.run(server.overworld(), Vec3.ZERO, "bossbar set " + BAR + " style notched_10");
			shown = true;
		}
		if (shown) {
			Vec3 z = Vec3.ZERO;
			ChaosMod.run(server.overworld(), z, "bossbar set " + BAR + " players @a");
			if (value != lastShown) {
				lastShown = value;
				ChaosMod.run(server.overworld(), z, "bossbar set " + BAR + " value " + value);
				ChaosMod.run(server.overworld(), z, "bossbar set " + BAR + " name "
						+ Fx.colored("Шкала позора " + value + "%", "red", true));
			}
			if (value <= 0) {
				ChaosMod.run(server.overworld(), z, "bossbar remove " + BAR);
				shown = false;
				lastShown = -1;
			}
		}
	}

	/** Убрать шкалу с экрана (вызывается при выключении и после голосования). */
	static void hide(MinecraftServer server) {
		ChaosMod.run(server.overworld(), Vec3.ZERO, "bossbar remove " + BAR);
		shown = false;
	}
}
