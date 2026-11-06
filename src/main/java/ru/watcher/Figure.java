package ru.watcher;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Пугало-преследователь (хаск в тыкве и соломе, без ИИ и звуков). Правила:
 * - пока на него смотришь, оно замирает и не двигается, отвернулся, оно идёт за тобой (на поверхности и в пещере);
 * - от взгляда оно не исчезает и не умирает;
 * - свет его не пускает: оно не заходит туда, где светло, и отступает, если ты стоишь на свету;
 * - если оно дошло до тебя со спины, будет плохо, но не смертельно.
 */
final class Figure {

	static final String TAG = "watcher_figure";

	/** Темнее этого уровня света оно может стоять. Факел даёт 14. */
	private static final int MAX_BRIGHT = 7;
	/** Если ты стоишь на свету не темнее этого, оно отступает. */
	private static final int PLAYER_SAFE_BRIGHT = 10;

	private Figure() {}

	// ====== Появление и исчезновение ======

	static boolean spawn(ServerLevel level, ServerPlayer p, Dread.State s) {
		boolean hunt = Dread.stageOf(s) >= 3;
		Vec3 at;
		if (Cave.inCave(p)) {
			at = Cave.spotOnPath(level, p, 12, 30);
			if (at == null) {
				return false;
			}
		} else {
			BlockPos spot = Util.findSpot(level, p, hunt ? 20 : 26, hunt ? 28 : 38, MAX_BRIGHT, 3, 2);
			if (spot == null) {
				return false;
			}
			at = Vec3.atBottomCenterOf(spot);
		}
		UUID id = Actors.scarecrow(level, at, TAG, 1.45);
		s.figure = id;
		s.hunt = hunt;
		s.born = Util.now;
		s.lastMove = Util.now;
		s.stare = 0;
		s.stuck = 0;
		s.safe = 0;
		face(level, p, id, at);
		return true;
	}

	/** Убирает фигуру и ставит паузу до следующего появления (в тиках). */
	static void remove(ServerLevel level, Dread.State s, int cooldownTicks) {
		if (s.figure == null) {
			return;
		}
		Actors.kill(level, s.figure);
		s.figure = null;
		s.nextFigure = Math.max(s.nextFigure, Util.now + cooldownTicks);
	}

	private static void vanish(ServerLevel level, Entity fig, Dread.State s, boolean smoke) {
		if (smoke) {
			Vec3 at = fig.position().add(0, 1.2, 0);
			Util.run(level, at, "particle minecraft:large_smoke " + Util.n(at.x) + " " + Util.n(at.y) + " "
					+ Util.n(at.z) + " 0.3 0.8 0.3 0.02 25 normal");
		}
		int cd = s.hunt ? Util.rand(100, 200) : Util.rand(150, 270);
		remove(level, s, cd * 20);
	}

	private static void face(ServerLevel level, ServerPlayer p, UUID id, Vec3 at) {
		Actors.tp(level, id, at, Actors.yawTo(at, p.position()));
	}

	/** Близость 0..1 для сердцебиения (0, если фигуры нет или далеко). */
	static double proximity(ServerLevel level, ServerPlayer p, Dread.State s) {
		if (s.figure == null) {
			return 0;
		}
		Entity fig = level.getEntity(s.figure);
		if (fig == null) {
			return 0;
		}
		double d = fig.position().distanceTo(p.position());
		return d >= 40 ? 0 : 1.0 - d / 40.0;
	}

	// ====== Каждые 5 тиков ======

	static void update(ServerLevel level, ServerPlayer p, Dread.State s) {
		long now = Util.now;
		Entity fig = s.figure == null ? null : level.getEntity(s.figure);

		if (fig == null || !fig.isAlive()) {
			if (s.figure != null) {
				s.figure = null;
				s.nextFigure = now + Util.rand(60, 120) * 20L;
			}
			if (now >= s.nextFigure && !spawn(level, p, s)) {
				s.nextFigure = now + 20 * 20L;
			}
			return;
		}

		Vec3 fp = fig.position();
		double dist = fp.distanceTo(p.position());
		Vec3 chest = fp.add(0, 1.8, 0);
		boolean los = p.hasLineOfSight(fig);
		boolean observed = los && Util.isLooking(p, chest, 0.8);

		// рассвет или свет выжигает его
		if (Util.brightness(level, fig.blockPosition()) >= 12) {
			vanish(level, fig, s, true);
			return;
		}
		follow(level, p, s, fig, dist, observed);
	}

	// ====== Погоня: смотришь, оно замирает; отвернулся, идёт за тобой ======

	private static void follow(ServerLevel level, ServerPlayer p, Dread.State s, Entity fig, double dist, boolean observed) {
		long now = Util.now;
		boolean hunt = s.hunt;
		if (hunt && dist < 18 && now >= s.nextDark) {
			Util.runAs(p, "effect give @s minecraft:darkness 6 0 true");
			s.nextDark = now + 60;
		}
		boolean lit = Util.brightness(level, p.blockPosition()) >= PLAYER_SAFE_BRIGHT;
		boolean inCave = Cave.inCave(p);
		if (lit && !inCave) {                           // на свету оно отступает, а если стоять долго, исчезает
			s.safe += 5;
			if (s.safe >= 200) {
				vanish(level, fig, s, true);
				return;
			}
			if (now % 20 == 0) {
				retreat(level, p, fig, 2.0);
			}
		} else {
			s.safe = 0;
		}
		if ((!lit || inCave) && now % 10 == 0) {
			double step = hunt ? 0.72 : 0.52;         // ещё на 20% медленнее (52% от первоначальной скорости)
			if (observed) {
				// смотришь на него: оно застыло (не двигается и не исчезает)
			} else if (inCave ? caveStepPaced(level, p, s, fig, step) : stepToward(level, p, fig, step)) {
				s.stuck = 0;
				s.lastMove = now;
			} else {
				s.stuck += 10;
			}
		}
		if (s.stuck >= 600) {                           // оно застряло и не может подойти: уйдёт и появится в другом месте
			vanish(level, fig, s, false);
			return;
		}
		if (dist <= 3.2 && !observed) {
			caught(level, p, s, fig);
			return;
		}
		if (!observed) {
			face(level, p, fig.getUUID(), fig.position());
		}
	}

	/** В пещере шаг только целыми блоками: дробная скорость копится и тратится по блоку. */
	private static boolean caveStepPaced(ServerLevel level, ServerPlayer p, Dread.State s, Entity fig, double step) {
		s.acc += step;
		int n = (int) s.acc;
		if (n <= 0) {
			return true;
		}
		s.acc -= n;
		return caveStep(level, p, fig, n);
	}

	/** В пещере: шаг по ходам лабиринта в сторону игрока (по ломаной линии коридоров), в залах напрямую. */
	private static boolean caveStep(ServerLevel level, ServerPlayer p, Entity fig, double len) {
		java.util.List<Vec3> line = Cave.polyline();
		if (line.isEmpty()) {
			return false;
		}
		int fi = Cave.nearestIndex(fig.position());
		int pi = Cave.nearestIndex(p.position());
		Vec3 to;
		if (Math.abs(fi - pi) <= 2) {
			Vec3 d = p.position().subtract(fig.position());
			double hl = Math.hypot(d.x, d.z);
			if (hl < 2.5) {
				return false;
			}
			to = fig.position().add(d.x / hl * len, 0, d.z / hl * len);
			if (!Util.standable(level, BlockPos.containing(to.x, to.y, to.z), 3)) {
				return false;
			}
		} else {
			int ni = fi + (int) Math.round(Math.signum(pi - fi) * Math.max(1, len));
			ni = Math.max(0, Math.min(line.size() - 1, ni));
			to = line.get(ni);
		}
		Actors.tp(level, fig.getUUID(), to, Actors.yawTo(to, p.position()));
		return true;
	}

	// ====== Передвижение ======

	private static boolean stepToward(ServerLevel level, ServerPlayer p, Entity fig, double len) {
		Vec3 fp = fig.position();
		Vec3 pp = p.position();
		double dx = pp.x - fp.x;
		double dz = pp.z - fp.z;
		double hl = Math.hypot(dx, dz);
		if (hl < 0.01) {
			return false;
		}
		return moveAlong(level, p, fig, dx / hl, dz / hl, len);
	}

	private static void retreat(ServerLevel level, ServerPlayer p, Entity fig, double len) {
		Vec3 fp = fig.position();
		Vec3 pp = p.position();
		double dx = fp.x - pp.x;
		double dz = fp.z - pp.z;
		double hl = Math.hypot(dx, dz);
		if (hl >= 0.01) {
			moveAlong(level, p, fig, dx / hl, dz / hl, len);
		}
	}

	/** Шаг на len блоков в сторону (dx, dz), с обходом препятствий, только в тёмное место. */
	private static boolean moveAlong(ServerLevel level, ServerPlayer p, Entity fig, double dx, double dz, double len) {
		Vec3 fp = fig.position();
		Vec3 pp = p.position();
		int fy = fig.blockPosition().getY();
		for (double ang : new double[] {0, 0.6, -0.6, 1.2, -1.2}) {
			double cx = dx * Math.cos(ang) - dz * Math.sin(ang);
			double cz = dx * Math.sin(ang) + dz * Math.cos(ang);
			double tx = fp.x + cx * len;
			double tz = fp.z + cz * len;
			if (Math.hypot(tx - pp.x, tz - pp.z) < 2.0) {
				continue;
			}
			int bx = (int) Math.floor(tx);
			int bz = (int) Math.floor(tz);
			for (int dy = 0; dy <= 2; dy++) {
				for (int sign = 1; sign >= -1; sign -= 2) {
					BlockPos feet = new BlockPos(bx, fy + dy * sign, bz);
					if (Util.standable(level, feet, 3) && Util.brightness(level, feet) <= MAX_BRIGHT) {
						face(level, p, fig.getUUID(), Vec3.atBottomCenterOf(feet));
						return true;
					}
				}
			}
		}
		return false;
	}

	// ====== Оно дошло ======

	private static void caught(ServerLevel level, ServerPlayer p, Dread.State s, Entity fig) {
		vanish(level, fig, s, true);
		s.nextFigure = Util.now + Util.rand(240, 420) * 20L;
		Util.runAs(p, "effect give @s minecraft:blindness 3 0 true");
		Util.runAs(p, "effect give @s minecraft:darkness 12 0 true");
		Util.runAs(p, "effect give @s minecraft:slowness 4 2 true");
		Voice.fx(p, "roar", 1.0, 0.9);
		float dmg = Math.min(6.0f, p.getHealth() - 1.0f);
		if (dmg > 0) {
			Util.runAs(p, "damage @s " + dmg + " minecraft:magic");
		}
		Util.later(60, () -> {
			if (p.isAlive()) {
				Util.bar(p, "§4Он был позади.");
			}
		});
	}
}
