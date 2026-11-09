package ru.watcher;

import java.util.Locale;
import java.util.function.Supplier;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Подсказка Луны по голосованию чата: пока идёт шаг, наверху шкала. Каждое «да» её заполняет, каждое «нет» уменьшает.
 * Набрали порог: Луна подсказывает (призрак рядом, реплика, светящаяся нить к цели). Подсказка только для текущего шага:
 * шаг пройден, голосование закрыто, на следующий шаг ничего не переносится.
 */
final class Hints {

	static final String BAR = "thewatcher:hint";

	static boolean open = false;
	static int yes = 0;
	static int no = 0;
	private static String text = "";
	private static Supplier<Vec3> target = null;
	private static long threadUntil = 0;
	private static boolean barUp = false;
	private static boolean changed = false;

	private Hints() {}

	/** «да», «Да!», «!да», «нет»... true да, false нет, null: это не голос. */
	static Boolean parse(String raw) {
		if (raw == null) {
			return null;
		}
		String s = raw.trim().toLowerCase(Locale.ROOT).replace("ё", "е");
		s = s.replaceAll("^[!./]+", "").replaceAll("[!?.,)]+$", "").trim();
		return switch (s) {
			case "да", "da", "yes", "+" -> Boolean.TRUE;
			case "нет", "net", "no", "-" -> Boolean.FALSE;
			default -> null;
		};
	}

	static int progress() {
		return Math.max(0, yes - no);
	}

	/** Открыть голосование за подсказку текущего шага. */
	static void openFor(ServerLevel level, String hint, Supplier<Vec3> where) {
		close(level);
		open = true;
		yes = 0;
		no = 0;
		text = hint;
		target = where;
		changed = true;
		Util.tryRun(level, Vec3.ZERO, "bossbar remove " + BAR);
		Util.run(level, Vec3.ZERO, "bossbar add " + BAR + " \"Подсказка Луны\"");
		Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " color pink");
		Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " style notched_10");
		Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " max " + Math.max(1, Config.hintThreshold));
		Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " value 0");
		Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " players @a");
		barUp = true;
	}

	static void close(ServerLevel level) {
		open = false;
		threadUntil = 0;
		if (barUp) {
			Util.tryRun(level, Vec3.ZERO, "bossbar remove " + BAR);
			barUp = false;
		}
	}

	static void vote(String login, String display, boolean v) {
		Viewers.vote(login, display, v);
		if (!open) {
			return;
		}
		if (v) {
			yes++;
		} else {
			no++;
		}
		changed = true;
	}

	/** Подсказка сразу (команда hint или порог набран). */
	static void fire(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		String t = text;
		Supplier<Vec3> where = target;
		close(level);
		if (t == null || t.isEmpty()) {
			return;
		}
		target = where;
		threadUntil = Util.now + 20 * 40;
		Vec3 back = p.position().add(Util.backDir(p).scale(-2.2));
		java.util.UUID g = Actors.ghost(level, back, "luna", "wt_hintghost", Cine.yaw(back, p.position()));
		Util.play(p, "minecraft:block.amethyst_block.chime", "master", back, 1.2, 0.7);
		Voice.subtitle(p, Voice.LUNA, t);
		Util.later(100, () -> {
			Vec3 at = back.add(0, 1, 0);
			Util.run(level, at, "particle minecraft:soul " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z) + " 0.3 0.7 0.3 0.02 20 normal");
			Actors.kill(level, g);
		});
	}

	static void tick(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		if (open && changed && Util.now % 4 == 0) {
			changed = false;
			int need = Math.max(1, Config.hintThreshold);
			Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " value " + Math.min(need, progress()));
			Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " name \"Подсказка Луны: напиши да или нет   да " + yes + " | нет " + no
					+ "   " + Math.min(need, progress()) + "/" + need + "\"");
			if (progress() >= need) {
				fire(p);
			}
		}
		// светящаяся нить к цели
		if (threadUntil > Util.now && target != null && Util.now % 8 == 0 && !Cine.active(p)) {
			Vec3 to = target.get();
			if (to == null) {
				return;
			}
			Vec3 from = p.position().add(0, 1.0, 0);
			Vec3 d = to.subtract(from);
			double len = d.length();
			if (len < 1.5) {
				return;
			}
			Vec3 step = d.scale(1.0 / len);
			for (double k = 1.5; k < Math.min(len, 14); k += 1.1) {
				Vec3 q = from.add(step.scale(k));
				Util.run(level, q, "particle minecraft:end_rod " + Util.n(q.x) + " " + Util.n(q.y) + " " + Util.n(q.z) + " 0 0 0 0 1 force");
			}
		}
	}
}
