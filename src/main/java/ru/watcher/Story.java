package ru.watcher;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/** Состояние истории (файл мира thewatcher_story.properties): где построена локация и на каком шаге глава. */
final class Story {

	static boolean centerSet = false;
	static boolean built = false;
	static int cx;
	static int gy;
	static int cz;
	static int step = 0;
	/** Предметы, которые уже выданы (чтобы не выдать дважды), через запятую. */
	static String given = "";
	/** Мельница: цвета кончиков лопастей (верх, право, низ, лево); 0 красный, 1 жёлтый, 2 синий, 3 зелёный. */
	static final int[] mill = {2, 3, 0, 1};
	static int pillars = 0;
	static int wards = 0;

	/** Игрок был в кино-сцене, когда сервер выключился: при входе вернуть его. */
	static boolean cine = false;
	static double retX;
	static double retY;
	static double retZ;

	private Story() {}

	static Vec3 at(double dx, double dy, double dz) {
		return new Vec3(cx + dx, gy + dy, cz + dz);
	}

	static BlockPos bp(int dx, int dy, int dz) {
		return new BlockPos(cx + dx, gy + dy, cz + dz);
	}

	static boolean wasGiven(String id) {
		return ("," + given + ",").contains("," + id + ",");
	}

	static void markGiven(String id) {
		given = given.isEmpty() ? id : given + "," + id;
	}

	private static Path file(MinecraftServer s) {
		return s.getWorldPath(LevelResource.ROOT).resolve("thewatcher_story.properties");
	}

	private static int i(Properties p, String k, int d) {
		try {
			return Integer.parseInt(p.getProperty(k, String.valueOf(d)).trim());
		} catch (NumberFormatException e) {
			return d;
		}
	}

	private static double d(Properties p, String k) {
		try {
			return Double.parseDouble(p.getProperty(k, "0").trim());
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	static void load(MinecraftServer s) {
		Properties p = new Properties();
		Path f = file(s);
		if (Files.exists(f)) {
			try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
				p.load(r);
			} catch (IOException e) {
				Util.LOGGER.warn("[watcher] не удалось прочитать историю: {}", e.toString());
			}
		}
		centerSet = Boolean.parseBoolean(p.getProperty("centerSet", "false"));
		built = Boolean.parseBoolean(p.getProperty("built", "false"));
		cx = i(p, "cx", 0);
		gy = i(p, "gy", 64);
		cz = i(p, "cz", 0);
		step = i(p, "step", 0);
		given = p.getProperty("given", "");
		String[] m = p.getProperty("mill", "2,3,0,1").split(",");
		for (int k = 0; k < 4 && k < m.length; k++) {
			try {
				mill[k] = Integer.parseInt(m[k].trim()) & 3;
			} catch (NumberFormatException ignored) {
				// оставить как было
			}
		}
		pillars = i(p, "pillars", 0);
		wards = i(p, "wards", 0);
		cine = Boolean.parseBoolean(p.getProperty("cine", "false"));
		retX = d(p, "retX");
		retY = d(p, "retY");
		retZ = d(p, "retZ");
	}

	static void save(MinecraftServer s) {
		Properties p = new Properties();
		p.setProperty("centerSet", String.valueOf(centerSet));
		p.setProperty("built", String.valueOf(built));
		p.setProperty("cx", String.valueOf(cx));
		p.setProperty("gy", String.valueOf(gy));
		p.setProperty("cz", String.valueOf(cz));
		p.setProperty("step", String.valueOf(step));
		p.setProperty("given", given);
		p.setProperty("mill", mill[0] + "," + mill[1] + "," + mill[2] + "," + mill[3]);
		p.setProperty("pillars", String.valueOf(pillars));
		p.setProperty("wards", String.valueOf(wards));
		p.setProperty("cine", String.valueOf(cine));
		p.setProperty("retX", String.valueOf(retX));
		p.setProperty("retY", String.valueOf(retY));
		p.setProperty("retZ", String.valueOf(retZ));
		try {
			Path f = file(s);
			Files.createDirectories(f.getParent());
			try (Writer w = Files.newBufferedWriter(f, StandardCharsets.UTF_8)) {
				p.store(w, "Соломенное сердце: состояние истории");
			}
		} catch (IOException e) {
			Util.LOGGER.warn("[watcher] не удалось сохранить историю: {}", e.toString());
		}
	}

	/** Начать главу заново (локация остаётся построенной). */
	static void restart(MinecraftServer s) {
		step = 0;
		given = "";
		mill[0] = 2;
		mill[1] = 3;
		mill[2] = 0;
		mill[3] = 1;
		pillars = 0;
		wards = 0;
		cine = false;
		save(s);
	}
}
