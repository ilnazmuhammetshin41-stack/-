package ru.watcher;

import java.util.UUID;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** Бой с Пугалом на поле и финал. Босс: 160 здоровья, медленный и не очень сильный: от него можно уворачиваться. */
final class Boss {

	static final double MAX_HP = 160;

	private static UUID id;
	private static boolean up = false;
	private static boolean introRunning = false;
	private static boolean ending = false;
	private static int thirds = 0;
	private static long respawnAt = 0;
	private static long nextAura = 0;

	private Boss() {}

	static void reset() {
		id = null;
		up = false;
		introRunning = false;
		ending = false;
		thirds = 0;
		respawnAt = 0;
	}

	private static Vec3 spawnSpot() {
		return new Vec3(Field.CX + 0.5, Field.WY, Field.CZ + 8.5);
	}

	private static Vec3 bossSpot() {
		return new Vec3(Field.CX + 0.5, Field.WY, Field.CZ - 16.5);
	}

	/** Начало боя: игрока переносят на поле, точка возрождения ставится туда же, Пугало вступает. */
	static void begin(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		Quest.phase = 3;
		Quest.bossHp = MAX_HP;
		Quest.save(level.getServer());
		reset();
		Field.ensure(level, () -> Field.props(level, false, () -> {       // руки Пугала и опора камеры в бою не нужны
			Vec3 s = spawnSpot();
			World.setDay(level, false);
			placePlayer(p);
			Util.runAs(p, "effect give @s minecraft:night_vision 1200 0 true");
			introRunning = true;
			int t = 40;
			t += Voice.say(p, "F_01") + 14;
			Util.later(t, () -> Voice.say(p, "F_02"));
			t += Lines.get("F_02").ticks() + 30;
			Util.later(t, () -> {
				introRunning = false;
				spawn(p, level, Quest.bossHp);
			});
		}));
	}

	/** Игрок на старт поля лицом к боссу; здесь же точка возрождения (после смерти он возвращается сюда). */
	private static void placePlayer(ServerPlayer p) {
		Vec3 s = spawnSpot();
		Util.runAs(p, "tp @s " + Util.n(s.x) + " " + Util.n(s.y) + " " + Util.n(s.z) + " 180 0");
		Util.runAs(p, "spawnpoint @s " + (int) Math.floor(s.x) + " " + (int) s.y + " " + (int) Math.floor(s.z));
	}

	static void spawn(ServerPlayer p, ServerLevel level, double hp) {
		Vec3 at = bossSpot();
		id = Actors.boss(level, at, MAX_HP);
		Util.run(level, at, "data modify entity " + id + " Health set value " + Util.n(Math.max(1, hp)) + "f");
		up = true;
		Util.tryRun(level, at, "bossbar remove thewatcher:boss");
		Util.run(level, at, "bossbar add thewatcher:boss \"ПУГАЛО\"");
		Util.run(level, at, "bossbar set thewatcher:boss color red");
		Util.run(level, at, "bossbar set thewatcher:boss style notched_10");
		Util.run(level, at, "bossbar set thewatcher:boss max " + (int) MAX_HP);
		Util.run(level, at, "bossbar set thewatcher:boss value " + (int) Math.max(1, hp));
		Util.run(level, at, "bossbar set thewatcher:boss players @a");
	}

	/** Раз в 5 тиков, пока фаза 3. */
	static void tick(ServerPlayer p, ServerLevel level) {
		if (ending || introRunning) {
			return;
		}
		if (!p.isAlive()) {
			playerDown(level);
			return;
		}
		// после смерти игрок должен возродиться на поле; если нет, вернуть его туда и снова поставить точку возрождения
		if (p.getY() < Field.WY - 15 || Math.abs(p.getX() - Field.CX) > Field.R + 8 || Math.abs(p.getZ() - Field.CZ) > Field.R + 8) {
			placePlayer(p);
		}
		if (Util.now % 600 == 0) {
			Util.runAs(p, "effect give @s minecraft:night_vision 1200 0 true");
		}
		if (!up) {
			if (respawnAt == 0) {
				respawnAt = Util.now + 100;
			}
			if (Util.now >= respawnAt) {
				respawnAt = 0;
				if (Quest.bossHp <= 0) {
					victory(p, level);
				} else {
					spawn(p, level, Quest.bossHp);
				}
			}
			return;
		}
		Entity b = level.getEntity(id);
		if (b == null) {
			up = false;
			if (Quest.bossHp <= 25) {
				victory(p, level);
			}
			return;
		}
		if (!(b instanceof LivingEntity le)) {
			return;
		}
		if (le.isDeadOrDying()) {
			victory(p, level);
			return;
		}
		double hp = le.getHealth();
		Quest.bossHp = hp;
		double dist0 = p.position().distanceTo(b.position());
		Heart.tick(p, dist0 >= 32 ? 0 : 1.0 - dist0 / 32.0, 0);
		Util.run(level, b.position(), "bossbar set thewatcher:boss value " + (int) Math.max(1, hp));
		if (b instanceof Mob m && m.getTarget() == null) {
			m.setTarget(p);
		}
		// на 2/3 и на 1/3 здоровья Пугало «моргает» к игроку за спину
		double frac = hp / MAX_HP;
		if ((frac < 0.66 && thirds == 0) || (frac < 0.33 && thirds == 1)) {
			thirds++;
			Vec3 behind = p.position().add(Util.backDir(p).scale(3.0));
			Actors.tp(level, id, behind, Actors.yawTo(behind, p.position()));
			Util.runAs(p, "effect give @s minecraft:darkness 4 0 true");
			Util.playHead(p, "minecraft:entity.warden.heartbeat", "master", 2.0, 0.8);
			Ambient.whisperLine(p);
		}
		// тьма вокруг, пока Пугало рядом
		if (Util.now >= nextAura && p.position().distanceTo(b.position()) < 14) {
			nextAura = Util.now + 80;
			Util.runAs(p, "effect give @s minecraft:darkness 3 0 true");
		}
		// не отпускать далеко от поля
		if (Math.abs(b.getX() - Field.CX) > Field.R || Math.abs(b.getZ() - Field.CZ) > Field.R) {
			Actors.tp(level, id, bossSpot(), 0);
		}
	}

	/** Игрок погиб в бою: Пугало уходит, игрок возрождается на поле, бой продолжится с тем же здоровьем босса. */
	static void playerDown(ServerLevel level) {
		if (up) {
			Util.tryRun(level, Vec3.ZERO, "bossbar remove thewatcher:boss");
			Actors.kill(level, id);
			up = false;
		}
		respawnAt = 0;
	}

	// ====== Победа и финал ======

	static void victory(ServerPlayer p, ServerLevel level) {
		if (ending) {
			return;
		}
		ending = true;
		up = false;
		Vec3 where = id == null ? bossSpot() : (level.getEntity(id) == null ? bossSpot() : level.getEntity(id).position());
		Util.tryRun(level, where, "bossbar remove thewatcher:boss");
		Util.run(level, where, "particle minecraft:soul " + Util.n(where.x) + " " + Util.n(where.y + 1.5) + " " + Util.n(where.z)
				+ " 0.6 1.2 0.6 0.05 80 force");
		Actors.kill(level, id);
		Util.playHead(p, "minecraft:block.beacon.deactivate", "master", 1.4, 0.8);
		Quest.phase = 4;
		Quest.save(level.getServer());
		endingSpeech(p, false);
	}

	/**
	 * Предсмертные слова, смех и проклятие, потом титры. demo=true (команды all и scenes): без боя, фаза и сохранение
	 * не трогаются, а в конце игрока возвращает на место.
	 */
	static void endingSpeech(ServerPlayer p, boolean demo) {
		int t = 50;
		Util.later(t, () -> Voice.say(p, "F_03"));
		t += Lines.get("F_03").ticks() + 20;
		Util.later(t, () -> Voice.say(p, "F_04"));
		t += Lines.get("F_04").ticks() + 30;
		Util.later(t, () -> Voice.say(p, "F_A"));
		t += Lines.get("F_A").ticks() + 30;
		Util.later(t, () -> Util.playHead(p, "thewatcher:voice.s0_laugh", "voice", 1.0, 1.0));
		t += Lines.get("S0_laugh").ticks() + 10;
		Util.later(t, () -> Voice.say(p, "F_B"));
		t += Lines.get("F_B").ticks() + 40;
		Util.later(t, () -> finale(p, demo));
	}

	/** Игрок становится новым Пугалом: переносится на его место и остаётся стоять; титры на весь экран. */
	static void finale(ServerPlayer p) {
		finale(p, false);
	}

	static void finale(ServerPlayer p, boolean demo) {
		Cut.start(p, true, false, demo, c -> {
			Util.runAs(p, "effect clear @s minecraft:night_vision");
			c.at(30, () -> Util.title(p, "{text:\"ТЫ ПРОШЁЛ ИГРУ\",color:\"gold\",bold:true}", 10, 80, 20));
			c.at(160, () -> Util.title(p, "{text:\"Спасибо, что смотрел\",color:\"white\",bold:true}", 10, 80, 20));
			c.at(290, () -> Util.title(p, "{text:\"Теперь ты смотришь\",color:\"dark_red\",bold:true}", 10, 90, 20));
			// голосовое-благодарность после победы, потом последняя надпись
			c.at(330, () -> Voice.fx(p, "ending_thanks", 1.0, 1.0));
			int end = 330 + Voice.fxTicks("ending_thanks") + 60;
			c.at(end, () -> Util.title(p, "{text:\"КОНЕЦ\",color:\"gold\",bold:true}", 20, 200, 40));
			if (demo) {
				c.end(end + 280);  // проверочный показ: после титров игрок возвращается
			}
			// настоящий финал: игрок остаётся стоять на месте Пугала (сценка не завершается; /reset снимает её)
		}, null);
	}
}
