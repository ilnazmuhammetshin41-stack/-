package ru.watcher;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Высокая фигура (Enderman без ИИ и звуков). Правила:
 * - пока ты на неё смотришь, она неподвижна;
 * - отвернулся, она становится ближе;
 * - свет её не пускает: она не заходит туда, где светло, и отступает, если ты стоишь на свету;
 * - если долго смотреть прямо на неё издалека, она исчезает;
 * - если она дошла до тебя со спины, будет плохо (но не смертельно).
 */
final class Figure {

	static final String TAG = "watcher_figure";

	/** Темнее этого уровня света она может стоять. Факел даёт 14. */
	private static final int MAX_BRIGHT = 7;
	/** Если ТЫ стоишь на свету не темнее этого, она отступает. */
	private static final int PLAYER_SAFE_BRIGHT = 10;

	private Figure() {}

	// ====== Появление и исчезновение ======

	static boolean spawn(ServerLevel level, ServerPlayer p, Dread.State s) {
		boolean hunt = s.stage >= 3;
		BlockPos spot = Util.findSpot(level, p, hunt ? 20 : 26, hunt ? 28 : 38, MAX_BRIGHT, 3, 2);
		if (spot == null) {
			return false;
		}
		UUID id = UUID.randomUUID();
		Vec3 at = Vec3.atBottomCenterOf(spot);
		Util.run(level, at, "summon enderman " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {UUID:" + Util.uuidNbt(id) + ",NoAI:1b,Silent:1b,Invulnerable:1b,PersistenceRequired:1b,"
				+ "Tags:[\"" + TAG + "\"]}");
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
		Util.run(level, Vec3.ZERO, "kill " + s.figure);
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
		Util.run(level, at, "tp " + id + " " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " facing entity " + p.getStringUUID() + " eyes");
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
			if (s.stage >= 2 && now >= s.nextFigure) {
				if (!spawn(level, p, s)) {
					s.nextFigure = now + 20 * 20L;
				}
			}
			return;
		}

		Vec3 fp = fig.position();
		Vec3 pp = p.position();
		double dist = fp.distanceTo(pp);
		Vec3 chest = fp.add(0, 1.5, 0);
		boolean los = p.hasLineOfSight(fig);
		boolean observed = los && Util.isLooking(p, chest, 0.8);
		boolean staring = los && Util.isLooking(p, chest, 0.975);

		// Рассвет или свет выжигает её
		if (Util.brightness(level, fig.blockPosition()) >= 12) {
			vanish(level, fig, s, true);
			return;
		}

		if (s.hunt) {
			hunt(level, p, s, fig, dist, observed, staring);
		} else {
			lurk(level, p, s, fig, dist, observed, staring);
		}
	}

	// ====== Стадия 2: стоит вдали и изредка становится ближе ======

	private static void lurk(ServerLevel level, ServerPlayer p, Dread.State s, Entity fig, double dist,
			boolean observed, boolean staring) {
		long now = Util.now;
		s.stare = staring ? s.stare + 5 : 0;
		if (s.stare >= 40 || dist < 10 || now - s.born > 20 * 100) {
			vanish(level, fig, s, false);
			return;
		}
		if (!observed && dist > 15 && now - s.lastMove >= 100) {
			if (stepToward(level, p, s, fig, 3.0)) {
				s.lastMove = now;
				return;
			}
		}
		face(level, p, fig.getUUID(), fig.position());
	}

	// ====== Стадия 3: охота ======

	private static void hunt(ServerLevel level, ServerPlayer p, Dread.State s, Entity fig, double dist,
			boolean observed, boolean staring) {
		long now = Util.now;
		Vec3 pp = p.position();
		int pb = Util.brightness(level, p.blockPosition());

		// Сердце колотится быстрее, чем она ближе
		if (dist < 32 && now >= s.nextBeat) {
			double near = 1.0 - dist / 32.0;
			Util.play(level, p, "entity.warden.heartbeat", "master", pp, 0.8 + near, 0.9 + near * 0.3);
			s.nextBeat = now + (int) Math.max(14, Math.min(60, dist * 2));
		}
		// Мир темнеет
		if (dist < 18 && now >= s.nextDark) {
			Util.run(level, pp, "effect give " + p.getStringUUID() + " minecraft:darkness 6 0 true");
			s.nextDark = now + 60;
		}

		// На свету она не подходит, а потом сдаётся
		boolean lit = pb >= PLAYER_SAFE_BRIGHT;
		if (lit) {
			s.safe += 5;
			if (s.safe >= 200) {
				vanish(level, fig, s, true);
				return;
			}
			if (now % 20 == 0) {
				retreat(level, p, s, fig, 2.0);
			}
		} else {
			s.safe = 0;
		}

		// Двигается только когда на неё не смотрят
		if (!lit && now % 10 == 0) {
			if (observed) {
				s.stuck += 10;
			} else if (stepToward(level, p, s, fig, 1.4)) {
				s.stuck = 0;
				s.lastMove = now;
			} else {
				s.stuck += 10;
			}
		}

		// Выдержать взгляд издалека: она отступает совсем
		s.stare = staring && dist > 10 ? s.stare + 5 : 0;
		if (s.stare >= 60 || s.stuck >= 600) {
			vanish(level, fig, s, false);
			return;
		}

		// Дошла со спины
		if (dist <= 3.2 && !observed) {
			scare(level, p, s, fig);
			return;
		}
		face(level, p, fig.getUUID(), fig.position());
	}

	// ====== Передвижение ======

	private static boolean stepToward(ServerLevel level, ServerPlayer p, Dread.State s, Entity fig, double len) {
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

	private static void retreat(ServerLevel level, ServerPlayer p, Dread.State s, Entity fig, double len) {
		Vec3 fp = fig.position();
		Vec3 pp = p.position();
		double dx = fp.x - pp.x;
		double dz = fp.z - pp.z;
		double hl = Math.hypot(dx, dz);
		if (hl < 0.01) {
			return;
		}
		moveAlong(level, p, fig, dx / hl, dz / hl, len);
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

	// ====== Она дошла ======

	private static void scare(ServerLevel level, ServerPlayer p, Dread.State s, Entity fig) {
		Vec3 pp = p.position();
		String who = p.getStringUUID();
		vanish(level, fig, s, true);
		s.nextFigure = Util.now + Util.rand(240, 420) * 20L;

		Util.run(level, pp, "effect give " + who + " minecraft:blindness 3 0 true");
		Util.run(level, pp, "effect give " + who + " minecraft:darkness 12 0 true");
		Util.run(level, pp, "effect give " + who + " minecraft:slowness 4 2 true");
		Util.play(level, p, "entity.enderman.scream", "master", pp, 1.6, 0.5);
		Util.later(4, () -> Util.play(level, p, "entity.elder_guardian.curse", "master", p.position(), 1.5, 0.6));

		// Больно, но не смертельно: оставляет хотя бы половину сердца
		float dmg = Math.min(6.0f, p.getHealth() - 1.0f);
		if (dmg > 0) {
			Util.run(level, pp, "damage " + who + " " + dmg + " minecraft:magic");
		}
		Util.later(60, () -> {
			if (p.isAlive()) {
				Util.run(level, p.position(), "title " + who
						+ " actionbar {\"text\":\"Он был позади.\",\"color\":\"dark_red\"}");
				Util.play(level, p, "entity.warden.heartbeat", "master", p.position(), 1.2, 0.8);
			}
		});
	}
}
