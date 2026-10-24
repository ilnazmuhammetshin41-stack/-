package ru.chaos;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import net.fabricmc.loader.api.FabricLoader;

/** Настройки мода: файл config/chaosmod.properties (создаётся сам при первом запуске). */
final class Config {

	/** Канал Twitch, чат которого управляет игрой. */
	static String channel = "rus_landiya";
	/** Включена ли система голосований. */
	static boolean enabled = true;
	/** Показывать сообщения чата Twitch в чате Minecraft (ник, цвет, текст). */
	static boolean liveChat = true;
	/** Не показывать в живом чате сообщения, которые просто голос «!1», «!2», «!3». */
	static boolean liveHideVotes = true;
	/** Вселение в мобов: минимальный уровень опыта, цена в уровнях и максимум секунд в чужом теле. */
	static int possessMinLevel = 8;
	static int possessCostLevels = 5;
	static int possessSeconds = 180;
	/** Первое голосование через столько секунд после старта мира. */
	static int firstVoteSec = 120;
	/** Дальше раз в столько секунд (после конца предыдущего события). */
	static int voteIntervalSec = 300;
	/** Сколько секунд идёт голосование. */
	static int voteDurationSec = 45;
	/** Минимум минут между двумя выпадениями предметов сета. */
	static int gearCooldownMin = 12;

	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("chaosmod.properties");

	private Config() {}

	static void load() {
		Properties p = new Properties();
		if (Files.exists(FILE)) {
			try (Reader r = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
				p.load(r);
			} catch (IOException e) {
				ChaosMod.LOGGER.warn("[chaosmod] не удалось прочитать настройки: {}", e.toString());
			}
		}
		channel = clean(p.getProperty("twitch_channel", channel));
		enabled = Boolean.parseBoolean(p.getProperty("enabled", String.valueOf(enabled)).trim());
		liveChat = Boolean.parseBoolean(p.getProperty("live_chat", String.valueOf(liveChat)).trim());
		liveHideVotes = Boolean.parseBoolean(p.getProperty("live_chat_hide_votes", String.valueOf(liveHideVotes)).trim());
		possessMinLevel = num(p, "possess_min_level", possessMinLevel, 0, 100);
		possessCostLevels = num(p, "possess_cost_levels", possessCostLevels, 0, 100);
		possessSeconds = num(p, "possess_seconds", possessSeconds, 10, 3600);
		firstVoteSec = num(p, "first_vote_seconds", firstVoteSec, 5, 3600);
		voteIntervalSec = num(p, "vote_interval_seconds", voteIntervalSec, 30, 7200);
		voteDurationSec = num(p, "vote_duration_seconds", voteDurationSec, 10, 600);
		gearCooldownMin = num(p, "gear_cooldown_minutes", gearCooldownMin, 0, 600);
		save();
	}

	static void save() {
		Properties p = new Properties();
		p.setProperty("twitch_channel", channel);
		p.setProperty("enabled", String.valueOf(enabled));
		p.setProperty("live_chat", String.valueOf(liveChat));
		p.setProperty("live_chat_hide_votes", String.valueOf(liveHideVotes));
		p.setProperty("possess_min_level", String.valueOf(possessMinLevel));
		p.setProperty("possess_cost_levels", String.valueOf(possessCostLevels));
		p.setProperty("possess_seconds", String.valueOf(possessSeconds));
		p.setProperty("first_vote_seconds", String.valueOf(firstVoteSec));
		p.setProperty("vote_interval_seconds", String.valueOf(voteIntervalSec));
		p.setProperty("vote_duration_seconds", String.valueOf(voteDurationSec));
		p.setProperty("gear_cooldown_minutes", String.valueOf(gearCooldownMin));
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer w = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
				p.store(w, "Chaos Mod: чат Twitch управляет игрой");
			}
		} catch (IOException e) {
			ChaosMod.LOGGER.warn("[chaosmod] не удалось сохранить настройки: {}", e.toString());
		}
	}

	/** Ник канала Twitch: маленькими буквами, без # и пробелов. */
	static String clean(String raw) {
		String s = raw == null ? "" : raw.trim().toLowerCase().replace("#", "");
		return s.matches("[a-z0-9_]{1,25}") ? s : "rus_landiya";
	}

	private static int num(Properties p, String key, int def, int min, int max) {
		try {
			int v = Integer.parseInt(p.getProperty(key, String.valueOf(def)).trim());
			return Math.max(min, Math.min(max, v));
		} catch (NumberFormatException e) {
			return def;
		}
	}
}
