package ru.watcher;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * «Режиссёр» страха. Стадия растёт со временем игры:
 * 1 признаки (шаги, дыхание, пропавшие факелы), 2 присутствие (фигура вдали, глаза, скримеры),
 * 3 охота (Пугало подкрадывается, пока не смотришь). В пещере всё чаще по мере давления.
 */
final class Dread {

	static final long STAGE1_TICKS = 20L * 45;
	static final long STAGE2_TICKS = 20L * 60 * 3;
	static final long STAGE3_TICKS = 20L * 60 * 6;

	private static final Map<UUID, State> STATES = new HashMap<>();

	private Dread() {}

	/** Состояние для одного игрока. */
	static final class State {
		boolean enabled = true;
		boolean wasAlive = true;
		boolean recovered = false;
		int forced = -1;
		long nextAmbient = Util.now + 20L * 25;
		long nextKnock = 0;
		long nextFigure = Util.now + 20L * 45;
		long nextDark = 0;
		UUID figure;
		boolean hunt;
		long born;
		long lastMove;
		int stare;
		int stuck;
		int safe;
		double acc;
	}

	static void reset() {
		STATES.clear();
	}

	static State state(ServerPlayer p) {
		return STATES.computeIfAbsent(p.getUUID(), id -> new State());
	}

	static int stageOf(State s) {
		if (s.forced >= 0) {
			return s.forced;
		}
		long t = Quest.playTicks;
		return t >= STAGE3_TICKS ? 3 : t >= STAGE2_TICKS ? 2 : t >= STAGE1_TICKS ? 1 : 0;
	}

	private static long gap(int stage, double pressure) {
		int lo = stage >= 3 ? 18 : stage == 2 ? 30 : 50;
		int hi = stage >= 3 ? 50 : stage == 2 ? 80 : 120;
		double f = 1.0 - 0.85 * pressure;
		return Math.max(50L, (long) (20 * Util.rand(lo, hi) * f * 0.65));
	}

	// ====== Команды для проверки ======

	static void forceStage(ServerPlayer p, int stage) {
		State s = state(p);
		s.forced = stage;
		s.enabled = true;
		s.nextAmbient = Util.now + 100;
		s.nextFigure = Util.now + 200;
		Figure.remove((ServerLevel) p.level(), s, 0);
	}

	static boolean forceFigure(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		State s = state(p);
		s.enabled = true;
		if (s.forced < 2) {
			s.forced = 2;
		}
		Figure.remove(level, s, 0);
		return Figure.spawn(level, p, s);
	}

	static void disable(ServerPlayer p) {
		State s = state(p);
		s.enabled = false;
		Figure.remove((ServerLevel) p.level(), s, 0);
	}

	// ====== Главный цикл (раз в 5 тиков) ======

	static void tick(MinecraftServer server) {
		if (Util.now % 5 != 0) {
			return;
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			ServerLevel level = (ServerLevel) p.level();
			State s = state(p);
			boolean alive = p.isAlive();
			if (s.wasAlive && !alive) {
				onDeath(level, p);
			}
			s.wasAlive = alive;
			if (!alive) {
				if (Quest.phase == 3) {
					Boss.playerDown(level);
				}
				Figure.remove(level, s, 0);
				continue;
			}
			if (level.dimension() != Level.OVERWORLD) {
				Figure.remove(level, s, 0);
				continue;
			}
			if (!s.recovered) {
				s.recovered = true;
				Cut.recover(p);
			}
			Quest.tick(server, p, level);
			if (Cut.active(p) || Quest.phase < 1 || Quest.phase > 2) {
				Figure.remove(level, s, 20 * 30);
				continue;
			}
			if (!s.enabled) {
				continue;
			}
			int stage = stageOf(s);
			double pressure = Cave.pressureOf(p);
			if (stage >= 1 && Util.now >= s.nextAmbient) {
				s.nextAmbient = Util.now + gap(stage, pressure);
				Ambient.fire(p, stage);
			}
			if (p.isSleeping() && stage >= 1 && Util.now >= s.nextKnock) {
				s.nextKnock = Util.now + 20L * Util.rand(40, 120);
				Ambient.knock(p);
			}
			if (stage >= 2) {
				Figure.update(level, p, s);
			}
			Heart.tick(p, Figure.proximity(level, p, s), stage);
		}
	}

	/** Игрок погиб: вещи лежат дольше обычного, на месте гибели светящийся столб (возвращайся за вещами). */
	static void onDeath(ServerLevel level, ServerPlayer p) {
		Vec3 pos = p.position();
		Util.later(6, () -> Util.run(level, pos, "execute as @e[type=item,distance=..10] run data modify entity @s Age set value -24000s"));
		for (int t = 0; t < 20 * 60 * 6; t += 40) {
			Util.later(t + 10, () -> Util.run(level, pos, "particle minecraft:end_rod ~ ~0.5 ~ 0.15 6 0.15 0.01 40 force"));
		}
	}
}
