package ru.chaos;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Шкала хаоса сверху экрана: заполняется, меняет цвет, в конце обратный отсчёт по центру экрана
 * и ХАОС для всех игроков сразу.
 */
final class ChaosBar {

	/** Раз во сколько тиков шкала заполняется (20*60*3 = 3 минуты). */
	static final int PERIOD_TICKS = 20 * 60 * 3;
	/** За сколько секунд до хаоса начинается обратный отсчёт по центру экрана. */
	static final int COUNTDOWN_SECONDS = 5;

	private static final String ID = "chaosmod:chaos";
	private static final int MAX = 1000;

	private static boolean created = false;
	private static long startAt = -1;

	private ChaosBar() {}

	static void register() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			created = false;
			startAt = -1;
		});
		ServerTickEvents.END_SERVER_TICK.register(ChaosBar::tick);
	}

	private static void tick(MinecraftServer server) {
		ServerLevel level = server.overworld();
		long now = ChaosMod.now;
		if (!created) {
			created = true;
			startAt = now;
			ChaosMod.run(level, Vec3.ZERO, "bossbar remove " + ID);
			ChaosMod.run(level, Vec3.ZERO, "bossbar add " + ID + " \"Шкала хаоса\"");
			ChaosMod.run(level, Vec3.ZERO, "bossbar set " + ID + " max " + MAX);
			ChaosMod.run(level, Vec3.ZERO, "bossbar set " + ID + " style notched_10");
		}

		long elapsed = now - startAt;
		if (elapsed >= PERIOD_TICKS) {
			startAt = now;
			explode(server);
			return;
		}
		// Обратный отсчёт: 5... 4... 3... по центру экрана
		long ticksLeft = PERIOD_TICKS - elapsed;
		if (ticksLeft % 20 == 0 && ticksLeft / 20 <= COUNTDOWN_SECONDS) {
			int sec = (int) (ticksLeft / 20);
			Fx.title(level, "@a", Fx.rainbow(String.valueOf(sec), true),
					Fx.colored("ХАОС БЛИЗКО...", "dark_red", true), 16);
			for (ServerPlayer p : server.getPlayerList().getPlayers()) {
				Fx.soundTo(p, "minecraft:block.note_block.pling", 1, 0.5 + (COUNTDOWN_SECONDS - sec) * 0.25);
				Fx.soundTo(p, "minecraft:block.note_block.basedrum", 1, 0.6);
			}
		}
		if (now % 10 != 0) {
			return;
		}

		double progress = (double) elapsed / PERIOD_TICKS;
		int secondsLeft = (int) Math.ceil((PERIOD_TICKS - elapsed) / 20.0);
		String time = (secondsLeft / 60) + ":" + String.format("%02d", secondsLeft % 60);

		String color;
		String textColor;
		if (secondsLeft <= 10) {
			boolean flash = (now / 10) % 2 == 0;
			color = flash ? "red" : "purple";
			textColor = flash ? "#FF2020" : "#FF40FF";
		} else if (progress < 0.5) {
			color = "green";
			textColor = "#55FF55";
		} else if (progress < 0.8) {
			color = "yellow";
			textColor = "#FFFF55";
		} else {
			color = "red";
			textColor = "#FF5555";
		}

		String name = "[\"\","
				+ Fx.colored("☠ ", "dark_red", true)
				+ "," + (secondsLeft <= 10 ? Fx.rainbow("ШКАЛА ХАОСА", true) : Fx.colored("ШКАЛА ХАОСА", textColor, true))
				+ "," + Fx.colored(" ☠  ", "dark_red", true)
				+ "," + Fx.colored("до безумия: ", "gray", false)
				+ "," + Fx.colored(time, textColor, true)
				+ "]";

		ChaosMod.run(level, Vec3.ZERO, "bossbar set " + ID + " players @a");
		ChaosMod.run(level, Vec3.ZERO, "bossbar set " + ID + " value " + (int) Math.round(progress * MAX));
		ChaosMod.run(level, Vec3.ZERO, "bossbar set " + ID + " color " + color);
		ChaosMod.run(level, Vec3.ZERO, "bossbar set " + ID + " name " + name);

	}

	/** Шкала заполнилась: ХАОС для каждого игрока. */
	static void explode(MinecraftServer server) {
		ServerLevel level = server.overworld();
		Fx.title(level, "@a", Fx.rainbow("ХАОС!!!", true), Fx.rainbow("шкала переполнена", false), 30);
		List<ServerPlayer> players = server.getPlayerList().getPlayers();
		for (ServerPlayer p : players) {
			if (Sabantuy.busy(p)) {
				continue;
			}
			ServerLevel pl = (ServerLevel) p.level();
			Fx.soundTo(p, "minecraft:entity.wither.spawn", 0.6, 1.4);
			Fx.soundTo(p, "minecraft:entity.generic.explode", 1, 0.7);
			Fx.particles(pl, p.position().add(0, 1, 0), "minecraft:explosion", 2.5, 0, 12);
			ChaosMod.fireworkParty(pl, p.position(), 4);
			// сначала даём прочитать "ХАОС!!!", потом само событие
			int delay = 30 + ThreadLocalRandom.current().nextInt(10);
			ChaosMod.later(delay, () -> {
				if (p.isAlive() && !p.isRemoved()) {
					ChaosMod.roulette((ServerLevel) p.level(), p);
				}
			});
		}
		ChaosMod.run(level, Vec3.ZERO, "bossbar set " + ID + " value 0");
	}

	/** Сразу заполнить шкалу (команда /chaos now). */
	static void fillNow() {
		startAt = ChaosMod.now - PERIOD_TICKS + 20 * (COUNTDOWN_SECONDS + 1);
	}
}
