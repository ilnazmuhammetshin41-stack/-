package ru.watcher;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Properties;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

/**
 * Награды за баллы канала. Мод узнаёт покупку по служебной метке custom-reward-id, которую ставит сам Twitch (подделать
 * сообщением нельзя). Какая награда что делает, записано в config/thewatcher_rewards.properties: id=действие.
 * Новые id сами дописываются туда с действием по умолчанию (phone), их можно поменять.
 * Покупки ждут в очереди, пока идёт кино-сцена, и срабатывают по одной с промежутком.
 */
final class Rewards {

	record Buy(String login, String display, String id) {}

	static final String[] ACTIONS = {"phone", "face", "figure", "random", "turn", "whisper", "breath", "cough", "footsteps",
			"dark", "heal"};

	private static final ArrayDeque<Buy> QUEUE = new ArrayDeque<>();
	private static final Properties MAP = new Properties();
	private static long next = 0;
	static int done = 0;

	private Rewards() {}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("thewatcher_rewards.properties");
	}

	static void load() {
		MAP.clear();
		Path f = file();
		if (Files.exists(f)) {
			try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
				MAP.load(r);
			} catch (IOException e) {
				Util.LOGGER.warn("[watcher] не удалось прочитать награды: {}", e.toString());
			}
		}
	}

	private static void save() {
		try {
			Files.createDirectories(file().getParent());
			try (Writer w = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) {
				MAP.store(w, "Награды за баллы канала: id=действие. Действия: " + String.join(", ", ACTIONS));
			}
		} catch (IOException e) {
			Util.LOGGER.warn("[watcher] не удалось сохранить награды: {}", e.toString());
		}
	}

	static String actionOf(String id) {
		String a = MAP.getProperty(id);
		if (a == null) {
			a = Config.rewardDefault;
			MAP.setProperty(id, a);
			save();
			Util.LOGGER.info("[watcher] новая награда {} -> {} (поменять можно в config/thewatcher_rewards.properties)", id, a);
		}
		return a.trim().toLowerCase();
	}

	static void add(String login, String display, String id) {
		Viewers.bought(login, display);
		QUEUE.add(new Buy(login, display, id));
	}

	static int pending() {
		return QUEUE.size();
	}

	static void clear() {
		QUEUE.clear();
	}

	static String label(String a) {
		return switch (a) {
			case "phone" -> "Телефон";
			case "face" -> "Фото";
			case "figure" -> "Пугало в лицо";
			case "random" -> "Случайный скример";
			case "turn" -> "«Не оборачивайся»";
			case "whisper" -> "Шёпот";
			case "breath" -> "Дыхание за спиной";
			case "cough" -> "Кашель за спиной";
			case "footsteps" -> "Шаги";
			case "dark" -> "Тьма";
			case "heal" -> "Лечение";
			default -> a;
		};
	}

	/** Выполнить действие (true, если такое есть). */
	static boolean run(ServerPlayer p, String a) {
		switch (a) {
			case "phone" -> Scare.phone(p);
			case "face" -> Scare.face(p);
			case "figure" -> Scare.figure(p);
			case "random" -> Scare.random(p);
			case "turn" -> Scare.dontTurn(p);
			case "whisper" -> Ambient.whisperLine(p);
			case "breath" -> Ambient.breathBehind(p);
			case "cough" -> Ambient.coughBehind(p);
			case "footsteps" -> Ambient.footsteps(p);
			case "dark" -> Util.runAs(p, "effect give @s minecraft:darkness 8 0 true");
			case "heal" -> {
				Util.runAs(p, "effect give @s minecraft:instant_health 1 1 true");
				Util.runAs(p, "effect give @s minecraft:regeneration 8 1 true");
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	/** Каждый тик: если можно, выполнить следующую покупку. */
	static void tick(ServerPlayer p) {
		if (QUEUE.isEmpty() || Util.now < next || Cine.active(p) || !p.isAlive()) {
			return;
		}
		Buy b = QUEUE.poll();
		String a = actionOf(b.id());
		next = Util.now + 20L * 6;
		if (run(p, a)) {
			done++;
			Util.bar(p, "§d" + b.display() + " §7купил: §f" + label(a));
		}
	}
}
