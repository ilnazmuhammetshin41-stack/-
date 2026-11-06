package ru.watcher;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/**
 * Сюжет и состояние игры (сохраняется в файле мира thewatcher.properties).
 * 0 новая игра, 1 поиск входа в Нору, 2 пещера (три Глаза), 3 бой с Пугалом на поле, 4 финал пройден.
 */
final class Quest {

	static int phase = 0;
	/** Время игры в тиках (копится, пока игрок в Верхнем мире) и время в пещере. */
	static long playTicks = 0;
	static long caveTicks = 0;

	static boolean exSet = false;
	static boolean caveBuilt = false;
	static boolean fieldBuilt = false;
	static boolean fieldSet = false;
	static int fieldX = 0;
	static int fieldZ = 0;
	/** Версия поля: 1 было над (1200, 1200), 2 лёгкое у старта. */
	static int fieldVer = 2;
	static boolean flash1 = false;
	static boolean flash2 = false;
	static boolean scene3Done = false;
	static int exX = 0;
	static int exZ = 0;
	static int caveY = 0;
	static int caveSurface = 0;
	static final int[] eyeX = new int[3];
	static final int[] eyeY = new int[3];
	static final int[] eyeZ = new int[3];
	static final boolean[] eyeDone = new boolean[3];
	static final int[] eyeHits = new int[3];

	static boolean cutActive = false;
	static double retX;
	static double retY;
	static double retZ;
	static float retYaw;
	static float retPitch;
	static double bossHp = Boss.MAX_HP;

	private static long lastNearDeath = -100000;
	/** Сколько тиков игрок уже в мире до пролога (первую минуту всё обычно: день и тишина). */
	private static int introTicks = 0;
	static final int INTRO_TICKS = 20 * 60;

	private Quest() {}

	// ====== Сохранение ======

	private static Path file(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("thewatcher.properties");
	}

	private static int i(Properties p, String k, int d) {
		try {
			return Integer.parseInt(p.getProperty(k, String.valueOf(d)).trim());
		} catch (NumberFormatException e) {
			return d;
		}
	}

	private static long l(Properties p, String k, long d) {
		try {
			return Long.parseLong(p.getProperty(k, String.valueOf(d)).trim());
		} catch (NumberFormatException e) {
			return d;
		}
	}

	private static double dd(Properties p, String k, double d) {
		try {
			return Double.parseDouble(p.getProperty(k, String.valueOf(d)).trim());
		} catch (NumberFormatException e) {
			return d;
		}
	}

	private static boolean b(Properties p, String k) {
		return Boolean.parseBoolean(p.getProperty(k, "false").trim());
	}

	static void load(MinecraftServer server) {
		Properties p = new Properties();
		Path f = file(server);
		if (Files.exists(f)) {
			try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
				p.load(r);
			} catch (IOException e) {
				Util.LOGGER.warn("[watcher] не удалось прочитать сохранение: {}", e.toString());
			}
		}
		phase = i(p, "phase", 0);
		playTicks = l(p, "playTicks", 0);
		caveTicks = l(p, "caveTicks", 0);
		exSet = b(p, "exSet");
		caveBuilt = b(p, "caveBuilt");
		fieldBuilt = b(p, "fieldBuilt");
		fieldSet = b(p, "fieldSet");
		fieldX = i(p, "fieldX", 0);
		fieldZ = i(p, "fieldZ", 0);
		if (i(p, "fieldVer", 1) < 2) {            // старое тяжёлое поле не используем
			fieldBuilt = false;
			fieldSet = false;
		}
		flash1 = b(p, "flash1");
		flash2 = b(p, "flash2");
		scene3Done = b(p, "scene3Done");
		exX = i(p, "exX", 0);
		exZ = i(p, "exZ", 0);
		caveY = i(p, "caveY", 0);
		caveSurface = i(p, "caveSurface", 0);
		for (int k = 0; k < 3; k++) {
			eyeX[k] = i(p, "eyeX" + k, 0);
			eyeY[k] = i(p, "eyeY" + k, 0);
			eyeZ[k] = i(p, "eyeZ" + k, 0);
			eyeDone[k] = b(p, "eyeDone" + k);
			eyeHits[k] = i(p, "eyeHits" + k, 0);
		}
		cutActive = b(p, "cutActive");
		retX = dd(p, "retX", 0);
		retY = dd(p, "retY", 0);
		retZ = dd(p, "retZ", 0);
		retYaw = (float) dd(p, "retYaw", 0);
		retPitch = (float) dd(p, "retPitch", 0);
		bossHp = dd(p, "bossHp", Boss.MAX_HP);
	}

	static void save(MinecraftServer server) {
		Properties p = new Properties();
		p.setProperty("phase", String.valueOf(phase));
		p.setProperty("playTicks", String.valueOf(playTicks));
		p.setProperty("caveTicks", String.valueOf(caveTicks));
		p.setProperty("exSet", String.valueOf(exSet));
		p.setProperty("caveBuilt", String.valueOf(caveBuilt));
		p.setProperty("fieldBuilt", String.valueOf(fieldBuilt));
		p.setProperty("fieldSet", String.valueOf(fieldSet));
		p.setProperty("fieldX", String.valueOf(fieldX));
		p.setProperty("fieldZ", String.valueOf(fieldZ));
		p.setProperty("fieldVer", String.valueOf(fieldVer));
		p.setProperty("flash1", String.valueOf(flash1));
		p.setProperty("flash2", String.valueOf(flash2));
		p.setProperty("scene3Done", String.valueOf(scene3Done));
		p.setProperty("exX", String.valueOf(exX));
		p.setProperty("exZ", String.valueOf(exZ));
		p.setProperty("caveY", String.valueOf(caveY));
		p.setProperty("caveSurface", String.valueOf(caveSurface));
		for (int k = 0; k < 3; k++) {
			p.setProperty("eyeX" + k, String.valueOf(eyeX[k]));
			p.setProperty("eyeY" + k, String.valueOf(eyeY[k]));
			p.setProperty("eyeZ" + k, String.valueOf(eyeZ[k]));
			p.setProperty("eyeDone" + k, String.valueOf(eyeDone[k]));
			p.setProperty("eyeHits" + k, String.valueOf(eyeHits[k]));
		}
		p.setProperty("cutActive", String.valueOf(cutActive));
		p.setProperty("retX", String.valueOf(retX));
		p.setProperty("retY", String.valueOf(retY));
		p.setProperty("retZ", String.valueOf(retZ));
		p.setProperty("retYaw", String.valueOf(retYaw));
		p.setProperty("retPitch", String.valueOf(retPitch));
		p.setProperty("bossHp", String.valueOf(bossHp));
		try {
			Path f = file(server);
			Files.createDirectories(f.getParent());
			try (Writer w = Files.newBufferedWriter(f, StandardCharsets.UTF_8)) {
				p.store(w, "The Watcher: состояние игры");
			}
		} catch (IOException e) {
			Util.LOGGER.warn("[watcher] не удалось сохранить: {}", e.toString());
		}
	}

	/** Начать всё заново (структуры в мире остаются, поле и пещера используются снова). */
	static void resetGame(MinecraftServer server) {
		phase = 0;
		introTicks = 0;
		playTicks = 0;
		caveTicks = 0;
		exSet = false;
		flash1 = false;
		flash2 = false;
		scene3Done = false;
		for (int k = 0; k < 3; k++) {
			eyeDone[k] = false;
			eyeHits[k] = 0;
		}
		caveBuilt = false;
		cutActive = false;
		bossHp = Boss.MAX_HP;
		save(server);
	}

	// ====== Смерть ======

	/** До боя с Пугалом умереть нельзя (остаётся полсердца). */
	static boolean deathProtected(ServerPlayer p) {
		return phase < 3;
	}

	/** Игрок «умер бы»: голос Пугала. */
	static void onNearDeath(ServerPlayer p) {
		Util.runAs(p, "effect give @s minecraft:darkness 6 0 true");
		Util.playHead(p, "minecraft:entity.warden.heartbeat", "master", 1.6, 0.8);
		if (Util.now - lastNearDeath > 20 * 25) {
			lastNearDeath = Util.now;
			Voice.say(p, "NO_DIE");
		}
	}

	// ====== Главный цикл сюжета (раз в 5 тиков для игрока) ======

	static void tick(MinecraftServer server, ServerPlayer p, ServerLevel level) {
		if (Cut.active(p)) {
			return;
		}
		if (phase == 0) {
			introTicks += 5;
			if (!World.dayScene) {
				World.setDay(level, true);          // первая минута: обычный день
			}
			if (introTicks == 100) {
				Field.chooseIfNeeded(p);
				Field.ensure(level, null);          // поле строится заранее, понемногу
			}
			if (introTicks == 400) {
				Cave.prebuild(p, level);            // пещера тоже
			}
			if (introTicks == INTRO_TICKS - 100) {
				Util.bar(p, "§8Клонит в сон...");
			}
			if (introTicks < INTRO_TICKS) {
				return;
			}
			if (Scenes.play(p, "0", false, () -> {
				phase = 1;
				save(server);
			})) {
				phase = -1;           // пролог идёт; после него станет 1
			}
			return;
		}
		if (phase == -1) {
			phase = 0;                // пролог не стартовал: пробуем снова
			return;
		}
		if (phase == 1 || phase == 2) {
			playTicks += 5;
			if (playTicks % 600 == 0) {
				save(server);
			}
		}
		if (phase == 1) {
			if (!exSet || !caveBuilt) {
				Cave.prebuild(p, level);
			}
			Field.chooseIfNeeded(p);
			if (!fieldBuilt) {
				Field.ensure(level, null);
			}
			Cave.guidance(p, level);
			// ночью видно хуже (короткие затемнения раз в полминуты), но между ними столб света над входом виден издалека
			if (playTicks % 600 == 0 && !Cave.inCave(p)) {
				Util.runAs(p, "effect give @s minecraft:darkness 5 0 true");
			}
			Cave.beam(level, !scene3Done);
			if (!(flash1 && flash2) && playTicks >= 20L * 60 * 5 && !Cave.inCave(p)) {
				playFlashes(p, server, null);        // через 5 минут сразу две сцены подряд: «Поле» и «Пуговицы»
				return;
			}
			if (caveBuilt && Cave.atShaft(p)) {
				enterCave(p);
			}
		} else if (phase == 2) {
			Cave.tick(p, level);
		} else if (phase == 3) {
			Boss.tick(p, level);
		}
	}

	private static void enterCave(ServerPlayer p) {
		MinecraftServer server = ((ServerLevel) p.level()).getServer();
		Cave.beam((ServerLevel) p.level(), false);
		if (!scene3Done) {
			scene3Done = true;
			// если игрок спустился раньше пятой минуты, сначала досматриваются сцены 1 и 2, и только потом 3
			playFlashes(p, server, () -> {
				if (!Scenes.play(p, "3", true, () -> {
					phase = 2;
					save(server);
				})) {
					phase = 2;
				}
			});
		} else {
			phase = 2;
		}
	}

	/** Сцены 1 и 2 подряд (те из них, что ещё не показаны); потом then (если задан). */
	static void playFlashes(ServerPlayer p, MinecraftServer server, Runnable then) {
		boolean need1 = !flash1;
		boolean need2 = !flash2;
		Runnable done = () -> {
			save(server);
			if (then != null) {
				then.run();
			}
		};
		Runnable second = () -> {
			if (need2 && Scenes.play(p, "2", true, done)) {
				flash2 = true;
			} else {
				done.run();
			}
		};
		if (need1) {
			if (Scenes.play(p, "1", true, second)) {
				flash1 = true;
			} else if (then != null) {
				then.run();
			}
		} else {
			second.run();
		}
	}

	/** Игрок разбил Глаз номер idx (0..2): сцена-воспоминание; после третьего бой. */
	static void eyeDestroyed(ServerPlayer p, int idx) {
		if (idx < 0 || idx > 2 || eyeDone[idx]) {
			return;
		}
		eyeDone[idx] = true;
		MinecraftServer server = ((ServerLevel) p.level()).getServer();
		save(server);
		// сцена зависит от того, какой по счёту глаз закрыт, а не от зала: бой начинается только после третьего
		int count = (eyeDone[0] ? 1 : 0) + (eyeDone[1] ? 1 : 0) + (eyeDone[2] ? 1 : 0);
		boolean last = count >= 3;
		boolean ok = Scenes.play(p, String.valueOf(3 + count), !last, () -> {
			if (last) {
				Boss.begin(p);
			} else {
				Util.bar(p, "§4Глаз закрыт. Осталось: " + (3 - count));
			}
		});
		if (!ok) {
			Util.bar(p, "Сейчас идёт сцена");
			if (last) {
				Boss.begin(p);
			}
		}
	}

	static String status() {
		return "фаза " + phase + ", время игры " + (playTicks / 1200) + " мин, в пещере " + (caveTicks / 1200) + " мин, "
				+ "глаз закрыто " + ((eyeDone[0] ? 1 : 0) + (eyeDone[1] ? 1 : 0) + (eyeDone[2] ? 1 : 0))
				+ ", вход " + (exSet ? exX + " " + exZ : "не выбран") + ", пещера " + (caveBuilt ? "построена" : "нет")
				+ ", поле " + (fieldBuilt ? "построено" : "нет");
	}

	static Vec3 entrance(ServerPlayer p) {
		return new Vec3(exX + 0.5, p.getY(), exZ + 0.5);
	}
}
