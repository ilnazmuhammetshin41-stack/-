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
 * "Режиссёр" страха. Стадия растёт со временем игры и сохраняется в тегах игрока
 * (watcher_stage_N), поэтому после перезахода мир не "забывает" тебя.
 *
 * Стадия 0: тишина. Стадия 1: признаки (шаги, звуки, пропавшие факелы).
 * Стадия 2: присутствие (фигура вдали, глаза во тьме, открытые двери, таблички).
 * Стадия 3: охота (фигура подкрадывается, пока ты не смотришь).
 */
final class Dread {

	// ====== НАСТРОЙКИ ТЕМПА (20 тиков = 1 секунда) ======
	/** Сколько времени в мире до стадий 1, 2 и 3 (в тиках, считая с первой секунды игры). */
	static final int STAGE1_TICKS = 20 * 60 * 5;
	static final int STAGE2_TICKS = 20 * 60 * 15;
	static final int STAGE3_TICKS = 20 * 60 * 30;
	/** Тишина после входа в мир, пока ничего не происходит. */
	static final int GRACE_TICKS = 20 * 60 * 3;
	/** Пауза между мелкими событиями, секунды (мин, макс) для стадии 1 и для 2+. */
	static final int[] AMBIENT_GAP_STAGE1 = {90, 240};
	static final int[] AMBIENT_GAP_STAGE2 = {50, 150};

	private static final String TAG_PREFIX = "watcher_stage_";
	private static final Map<UUID, State> STATES = new HashMap<>();

	private Dread() {}

	/** Состояние Наблюдателя для одного игрока. */
	static final class State {
		int stage;
		boolean enabled = true;
		long activeTicks;
		long graceUntil;
		long nextAmbient;
		long nextFigure;
		long nextBeat;
		long nextDark;
		// Фигура
		UUID figure;
		boolean hunt;
		long born;
		long lastMove;
		int stare;
		int stuck;
		int safe;
	}

	static void reset() {
		STATES.clear();
	}

	private static int thresholdFor(int stage) {
		return switch (stage) {
			case 1 -> STAGE1_TICKS;
			case 2 -> STAGE2_TICKS;
			case 3 -> STAGE3_TICKS;
			default -> 0;
		};
	}

	private static int loadStage(ServerPlayer p) {
		int st = 0;
		for (String t : p.entityTags()) {
			if (t.startsWith(TAG_PREFIX)) {
				try {
					st = Math.max(st, Integer.parseInt(t.substring(TAG_PREFIX.length())));
				} catch (NumberFormatException ignored) {
					// чужой тег
				}
			}
		}
		return Math.min(st, 3);
	}

	private static void saveStage(ServerLevel level, ServerPlayer p, int stage) {
		String who = p.getStringUUID();
		for (int k = 0; k <= 3; k++) {
			Util.run(level, p.position(), "tag " + who + " remove " + TAG_PREFIX + k);
		}
		Util.run(level, p.position(), "tag " + who + " add " + TAG_PREFIX + stage);
	}

	private static State newState(ServerPlayer p) {
		State s = new State();
		s.stage = loadStage(p);
		s.activeTicks = thresholdFor(s.stage);
		s.graceUntil = Util.now + GRACE_TICKS;
		s.nextAmbient = s.graceUntil + Util.rand(30, 90) * 20L;
		s.nextFigure = s.graceUntil + 60 * 20L;
		return s;
	}

	private static State stateOf(ServerPlayer p) {
		return STATES.computeIfAbsent(p.getUUID(), id -> newState(p));
	}

	private static int gap(State s) {
		int[] g = s.stage >= 2 ? AMBIENT_GAP_STAGE2 : AMBIENT_GAP_STAGE1;
		return Util.rand(g[0], g[1]) * 20;
	}

	// ====== Главный цикл (раз в 5 тиков) ======

	static void tick(MinecraftServer server) {
		if (Util.now % 5 != 0) {
			return;
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			ServerLevel level = (ServerLevel) p.level();
			State s = stateOf(p);

			// Не в Верхнем мире или мёртв: он не здесь
			if (!p.isAlive() || p.isSpectator() || level.dimension() != Level.OVERWORLD) {
				Figure.remove(level, s, 20 * 60);
				continue;
			}
			if (!s.enabled) {
				continue;
			}

			s.activeTicks += 5;
			int byTime = s.activeTicks >= STAGE3_TICKS ? 3
					: s.activeTicks >= STAGE2_TICKS ? 2
					: s.activeTicks >= STAGE1_TICKS ? 1 : 0;
			if (byTime > s.stage) {
				s.stage = byTime;
				saveStage(level, p, s.stage);
			}

			if (s.stage == 0 || Util.now < s.graceUntil) {
				continue;
			}

			if (Util.now >= s.nextAmbient) {
				s.nextAmbient = Util.now + gap(s);
				Ambient.fire(level, p, s.stage);
			}
			Figure.update(level, p, s);
		}
	}

	// ====== Команды для проверки ======

	static void forceStage(ServerPlayer p, int stage) {
		ServerLevel level = (ServerLevel) p.level();
		State s = stateOf(p);
		Figure.remove(level, s, 0);
		s.enabled = true;
		s.stage = stage;
		s.activeTicks = thresholdFor(stage);
		s.graceUntil = 0;
		s.nextAmbient = Util.now + 100;
		s.nextFigure = Util.now + 200;
		saveStage(level, p, stage);
	}

	static void forceEvent(ServerPlayer p) {
		State s = stateOf(p);
		Ambient.fire((ServerLevel) p.level(), p, Math.max(s.stage, 2));
	}

	static boolean forceFigure(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		State s = stateOf(p);
		s.enabled = true;
		s.graceUntil = 0;
		if (s.stage < 2) {
			s.stage = 2;
			s.activeTicks = STAGE2_TICKS;
			saveStage(level, p, 2);
		}
		Figure.remove(level, s, 0);
		return Figure.spawn(level, p, s);
	}

	static void disable(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		State s = stateOf(p);
		s.enabled = false;
		Figure.remove(level, s, 0);
	}

	static Vec3 behind(ServerPlayer p, double dist) {
		Vec3 look = p.getLookAngle();
		double lx = look.x;
		double lz = look.z;
		double len = Math.hypot(lx, lz);
		if (len < 0.01) {
			lx = 1;
			lz = 0;
			len = 1;
		}
		return p.position().add(-lx / len * dist, 0, -lz / len * dist);
	}
}
