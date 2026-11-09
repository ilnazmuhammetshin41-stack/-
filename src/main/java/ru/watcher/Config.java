package ru.watcher;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

import net.fabricmc.loader.api.FabricLoader;

/** Настройки мода: файл config/thewatcher.properties (создаётся сам при первом запуске). */
final class Config {

	/** Канал Twitch, чат которого слушает мод. */
	static String channel = "rus_landiya";
	/** Единственный ник, чьи команды принимаются (маленькими буквами). */
	static String owner = "ilnazj";
	/** Включено ли чтение чата Twitch. */
	static boolean twitch = true;
	/** Сколько «да» (минус «нет») нужно набрать в чате для подсказки Луны. */
	static int hintThreshold = 300;
	/** Что делает награда за баллы, которой ещё нет в config/thewatcher_rewards.properties. */
	static String rewardDefault = "phone";

	private Config() {}

	static String clean(String raw, String def) {
		String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT).replace("#", "");
		return s.matches("[a-z0-9_]{1,25}") ? s : def;
	}

	static void load() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("thewatcher.properties");
		Properties p = new Properties();
		if (Files.exists(file)) {
			try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				p.load(r);
			} catch (IOException e) {
				Util.LOGGER.warn("[watcher] не удалось прочитать настройки: {}", e.toString());
			}
		}
		channel = clean(p.getProperty("twitch_channel", channel), "rus_landiya");
		owner = clean(p.getProperty("twitch_owner", owner), "ilnazj");
		twitch = Boolean.parseBoolean(p.getProperty("twitch", String.valueOf(twitch)).trim());
		try {
			hintThreshold = Math.max(1, Integer.parseInt(p.getProperty("hint_threshold", String.valueOf(hintThreshold)).trim()));
		} catch (NumberFormatException e) {
			hintThreshold = 300;
		}
		rewardDefault = p.getProperty("reward_default", rewardDefault).trim().toLowerCase(Locale.ROOT);
		p.setProperty("hint_threshold", String.valueOf(hintThreshold));
		p.setProperty("reward_default", rewardDefault);
		p.setProperty("twitch_channel", channel);
		p.setProperty("twitch_owner", owner);
		p.setProperty("twitch", String.valueOf(twitch));
		try {
			Files.createDirectories(file.getParent());
			try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				p.store(w, "Соломенное сердце: twitch_channel (канал), twitch_owner (кто может писать команды !...), twitch (вкл/выкл), hint_threshold (порог подсказки), reward_default (действие новой награды)");
			}
		} catch (IOException e) {
			Util.LOGGER.warn("[watcher] не удалось сохранить настройки: {}", e.toString());
		}
	}
}
