package ru.watcher;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Команды (в игре /команда или /wt команда, из Twitch !команда только от владельца канала). */
final class Control {

	static final String HELP = String.join("\n",
			"§6Команды пишет только владелец: в чате Twitch с «!» (например !имя Алия), в игре тоже «!» или со слэшем.",
			"§eтат §f позвать   §eимя §fИмя   §eнастроение §f[70 | +10 | -10] (проценты)   §e18 §fвкл|выкл   §eстрим §f новый стрим (табличка с нуля)",
			"§eстой  защищай  готовь  ешь  копай  иди  свети  не-свети §f задания Татарочке (ей можно отдать факелы и еду: ПКМ с предметом)",
			"§eчеллендж §f(статус)   §eчеллендж заново  стоп  задать §fалмазы минуты   §eэкип §f снаряжение",
			"§eскример §fтелефон|лицо|пиво|фигура|обернись|любой   §eшёпот §f[1..6|руслан]   §eголос §fID   §eзвук §fимя   §eсобытие §f[имя]   §eсердце §f0..1",
			"§7Любая обычная команда Майнкрафта тоже работает с «!» вместо слэша: !give @s diamond 5, !time set day, !tp @s 0 100 0",
			"§7Ответы на вопросы челленджа (число алмазов и минут) пиши в чат; из Twitch то же с «!», например !64. Зрители пишут просто + или -");

	private static final java.util.Set<String> QUIET = java.util.Set.of("event", "fx", "voice", "whisper", "scare", "turn", "heart", "gear", "adult", "stream");

	private Control() {}

	/** Ответ в чат игры показываем только для ошибок и справок: эффекты молчат. */
	static boolean show(String body, String res) {
		if (res == null || res.isEmpty()) {
			return false;
		}
		String first = body.trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
		return !QUIET.contains(first) || res.contains("Нет такого") || res.contains("Есть:") || res.contains("Пример");
	}

	/** Русские названия команд и их английские двойники (подсказки Tab и старые привычки остаются). */
	private static final java.util.Map<String, String> ALIAS = java.util.Map.ofEntries(
			java.util.Map.entry("помощь", "help"), java.util.Map.entry("статус", "status"), java.util.Map.entry("челлендж", "challenge"),
			java.util.Map.entry("экип", "gear"), java.util.Map.entry("снаряжение", "gear"), java.util.Map.entry("тат", "tat"),
			java.util.Map.entry("татарочка", "tat"), java.util.Map.entry("позвать", "tat"), java.util.Map.entry("имя", "name"),
			java.util.Map.entry("настроение", "mood"), java.util.Map.entry("18", "adult"), java.util.Map.entry("скример", "scare"),
			java.util.Map.entry("шёпот", "whisper"), java.util.Map.entry("шепот", "whisper"), java.util.Map.entry("голос", "voice"),
			java.util.Map.entry("звук", "fx"), java.util.Map.entry("событие", "event"), java.util.Map.entry("сердце", "heart"),
			java.util.Map.entry("обернись", "turn"), java.util.Map.entry("стрим", "stream"));
	private static final java.util.Map<String, String> SUB = java.util.Map.ofEntries(
			java.util.Map.entry("заново", "restart"), java.util.Map.entry("новый", "restart"), java.util.Map.entry("стоп", "stop"),
			java.util.Map.entry("задать", "set"), java.util.Map.entry("телефон", "phone"), java.util.Map.entry("лицо", "face"),
			java.util.Map.entry("пиво", "beer"), java.util.Map.entry("фигура", "figure"), java.util.Map.entry("любой", "random"),
			java.util.Map.entry("руслан", "ruslan"), java.util.Map.entry("вкл", "on"), java.util.Map.entry("выкл", "off"));

	static String execute(MinecraftServer server, ServerPlayer p, String body) {
		body = body.trim();
		if (body.startsWith("/")) {
			body = body.substring(1).trim();
		}
		String[] parts = body.split("\\s+");
		String cmd = parts[0].toLowerCase(Locale.ROOT);
		cmd = ALIAS.getOrDefault(cmd, cmd);
		if (parts.length > 1) {
			parts[1] = SUB.getOrDefault(parts[1].toLowerCase(Locale.ROOT), parts[1]);
		}
		String a1 = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "";
		String a2 = parts.length > 2 ? parts[2].toLowerCase(Locale.ROOT) : "";
		final String full = body;
		// ответ на вопрос челленджа: число или «нет», например !64 из Twitch
		if (Challenge.waiting() && (Challenge.number(body) != null || Challenge.noLimit(body))) {
			String r = Challenge.answer(p, body);
			return r == null || r.isEmpty() ? "" : r;
		}
		switch (cmd) {
			case "", "help" -> {
				return HELP;
			}
			case "status" -> {
				return Challenge.status(p);
			}
			case "challenge", "ch" -> {
				switch (a1) {
					case "restart", "new", "start" -> {
						Challenge.begin(p);
						return "Новый челлендж";
					}
					case "stop" -> {
						Challenge.stop(p);
						return "Челлендж остановлен";
					}
					case "set" -> {
						Integer n = Challenge.number(a2);
						Integer m = parts.length > 3 ? Challenge.number(parts[3]) : Integer.valueOf(0);
						if (n == null || n < 1 || n > Challenge.MAX_COUNT || m == null) {
							return "challenge set АЛМАЗЫ [МИНУТЫ] (минуты 0 или без числа: без ограничения)";
						}
						if (!Challenge.gearGiven) {
							Challenge.giveGear(p);
						}
						Challenge.target = n;
						Challenge.minutes = Math.min(m, Challenge.MAX_MINUTES);
						Challenge.start(p);
						return "Челлендж: " + n + " алмазов, " + (Challenge.minutes == 0 ? "без ограничения времени" : Challenge.minutes + " мин");
					}
					default -> {
						return Challenge.status(p);
					}
				}
			}
			case "tat", "spawn" -> {
				if (a1.equals("name")) {
					String nm = body.trim().substring(body.trim().toLowerCase(Locale.ROOT).indexOf("name") + 4).trim();
					Mood.rename((net.minecraft.server.level.ServerLevel) p.level(), nm);
					return "Её зовут " + Mood.name;
				}
				Mood.spawn(p);
				return Mood.name + " появилась";
			}
			case "name" -> {
				String nm = body.trim().length() > 4 ? body.trim().substring(4).trim() : "";
				if (nm.isEmpty()) {
					return "Сейчас её зовут " + Mood.name + ". Новое имя: name Алия";
				}
				Mood.rename((net.minecraft.server.level.ServerLevel) p.level(), nm);
				return "Её зовут " + Mood.name;
			}
			case "mood" -> {
				if (a1.isEmpty()) {
					return Mood.name + ": " + Mood.label() + ", доброта " + Mood.pct() + "%";
				}
				try {
					double v = Double.parseDouble(a1.replace(',', '.'));
					if (a1.startsWith("+") || a1.startsWith("-")) {
						Mood.addPct(v);
					} else {
						Mood.setPct(v);
					}
				} catch (NumberFormatException e) {
					return "настроение 70 (поставить в процентах), настроение +10 или -10 (изменить)";
				}
				return Mood.name + ": " + Mood.label() + ", " + Mood.pct() + "%";
			}
			case "adult" -> {
				return Companion.setAdult(p, a1.equals("on") || a1.equals("1"));
			}
			case "gear" -> {
				Challenge.giveGear(p);
				return "Снаряжение выдано";
			}
			case "scare" -> {
				switch (a1) {
					case "phone" -> Scare.phone(p);
					case "face", "photo" -> Scare.face(p);
					case "beer", "пиво" -> Scare.beer(p);
					case "figure" -> Scare.figure(p);
					case "turn" -> Scare.dontTurn(p);
					default -> Scare.random(p);
				}
				return "Скример";
			}
			case "turn" -> {
				Scare.dontTurn(p);
				return "Не оборачивайся";
			}
			case "whisper" -> {
				if (a1.equals("ruslan") || a1.equals("руслан")) {
					Voice.say(p, "N_0" + (1 + ThreadLocalRandom.current().nextInt(3)));
					return "Шёпот с именем";
				}
				int n = parseInt(a1, 0);
				Voice.say(p, "W_0" + (n >= 1 && n <= 6 ? n : 1 + ThreadLocalRandom.current().nextInt(5)));
				return "Шёпот";
			}
			case "voice" -> {
				String key = null;
				for (String k : Lines.ALL.keySet()) {
					if (k.equalsIgnoreCase(a1)) {
						key = k;
					}
				}
				if (key == null) {
					return "Нет такой реплики. Пример: voice S3_01";
				}
				Voice.say(p, key);
				return key;
			}
			case "fx" -> {
				if (!Lines.FX.containsKey(a1)) {
					return "Есть: " + String.join(" ", Lines.FX.keySet());
				}
				Voice.fx(p, a1, 1.0, 1.0);
				return a1;
			}
			case "event" -> {
				if (a1.isEmpty()) {
					Ambient.fire(p, 3);
					return "Случайное событие";
				}
				return Ambient.byName(p, a1) ? "Событие " + a1 : "Нет такого. Есть: " + Ambient.NAMES;
			}
			case "heart" -> {
				double v = parseDouble(a1, 0.8);
				Heart.force(Math.max(0, Math.min(1, v)), parseInt(a2, 20));
				return "Сердцебиение " + v;
			}
			case "состояние", "где" -> {
				return Companion.status();
			}
			case "stream" -> {
				Mood.newStream();
				return "Новый стрим №" + Mood.streamNo + ": табличка зрителей с нуля";
			}
			case "light", "свети" -> {
				return Companion.setLight(p, true);
			}
			case "unlight", "не-свети", "несвети" -> {
				return Companion.setLight(p, false);
			}
			case "task", "задание" -> {
				Companion.Task t = Companion.parseTask(a1);
				return t == null ? "Задания: стой, защищай, готовь, ешь, копай, иди" : Companion.assign(p, t);
			}
			default -> {
				Companion.Task t = Companion.parseTask(cmd);
				if (t != null) {
					return Companion.assign(p, t);
				}
				// любая обычная команда Майнкрафта: «!give @s diamond 5» работает как «/give @s diamond 5» от лица игрока
				if (server.getCommands().getDispatcher().getRoot().getChild(cmd) != null) {
					return Util.tryAs(p, full) ? "" : "Команда не сработала: /" + full;
				}
				return "Не знаю «" + cmd + "». !помощь";
			}
		}
	}

	private static int parseInt(String s, int def) {
		try {
			return Integer.parseInt(s.trim());
		} catch (NumberFormatException e) {
			return def;
		}
	}

	private static double parseDouble(String s, double def) {
		try {
			return Double.parseDouble(s.trim().replace(',', '.'));
		} catch (NumberFormatException e) {
			return def;
		}
	}

	/** Сообщение из Twitch от владельца (уже проверено: это его ник и текст начинается с «!»). */
	static void fromTwitch(MinecraftServer server, String text) {
		List<ServerPlayer> players = server.getPlayerList().getPlayers();
		if (players.isEmpty()) {
			return;
		}
		String body = text.substring(1).trim();
		if (body.isEmpty()) {
			return;
		}
		try {
			String res = execute(server, players.get(0), body);
			String first = body.split("\\s+")[0].toLowerCase(Locale.ROOT);
			if (res != null && !res.isEmpty() && (first.equals("status") || first.equals("help") || first.equals("challenge") || first.equals("ch")
					|| Challenge.waiting())) {
				Util.chat(players.get(0), "§7" + res);
			}
		} catch (Exception e) {
			Util.LOGGER.warn("[watcher] команда из чата «{}» не выполнилась: {}", body, e.toString());
		}
	}
}
