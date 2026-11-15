package ru.watcher;

import java.util.LinkedHashMap;
import java.util.Map;

/** Таблица реплик (создана скриптом из записей): ник для титров, текст, длительность в тиках. */
final class Lines {

	record Line(String id, String nick, String text, int ticks, boolean subtitle) {}

	static final Map<String, Line> ALL = new LinkedHashMap<>();

	/** Длительность звуков из fx/ в тиках. */
	static final Map<String, Integer> FX = new LinkedHashMap<>();

	static {
		add("W_01", "Пугало", "Я вижу тебя... я вижу.", 109, true);
		add("W_02", "Пугало", "Ты смотришь не туда.", 68, true);
		add("W_03", "Пугало", "Обернись... обернись.", 102, true);
		add("W_04", "Пугало", "Почему ты остановился?", 62, true);
		add("W_05", "Пугало", "Они тоже так делали... тоже.", 139, true);
		add("W_06", "Пугало", "Не оборачивайся.", 49, true);
		add("N_01", "Пугало", "Руслан, ты слышишь?", 101, true);
		add("N_02", "Пугало", "Руслан, не смотри туда... Нет, не нужно.", 160, true);
		add("N_03", "Пугало", "Руслан, я здесь. Здесь рядом, очень рядом.", 287, true);
		FX.put("beer", 166);
		FX.put("breath", 130);
		FX.put("cough", 96);
		FX.put("hum", 484);
		FX.put("phone", 118);
		FX.put("rasp", 72);
		FX.put("roar", 104);
		FX.put("scream_face", 72);
		FX.put("scream_loxbster", 52);
		FX.put("scream_madjkl", 13);
		FX.put("scream_shipovnik", 23);
	}

	private static void add(String id, String nick, String text, int ticks, boolean subtitle) {
		ALL.put(id, new Line(id, nick, text, ticks, subtitle));
	}

	static Line get(String id) {
		return ALL.get(id);
	}
}
