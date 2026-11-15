package ru.watcher;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Команды (в игре /команда или /wt команда, из Twitch !команда только от владельца канала). */
final class Control {

	static final String HELP = String.join("\n",
			"§6Алмазный челлендж. Команды: /challenge, /gear, /scare ... (или /wt команда, или !команда в чате Twitch, только владелец)",
			"§etat §f появится   §etat name §fИмя / §ename §fИмя   §emood §f[70 | +10 | -10]   §eadult §fon|off (18+)\n§echallenge §f(статус)   §echallenge restart §f новый челлендж   §echallenge stop §f остановить   §echallenge set §fалмазы минуты   §egear §f выдать снаряжение снова",
			"§escare §fphone | face | beer | figure | turn | random   §ewhisper §f[1..6 | ruslan]   §evoice §fID   §efx §fимя   §eevent §f[имя]   §eheart §f0..1",
			"§7Ответы на вопросы (число алмазов и минут) пиши в чат; из Twitch то же с «!», например !64");

	private static final java.util.Set<String> QUIET = java.util.Set.of("event", "fx", "voice", "whisper", "scare", "turn", "heart", "gear", "adult");

	private Control() {}

	/** Ответ в чат игры показываем только для ошибок и справок: эффекты молчат. */
	static boolean show(String body, String res) {
		if (res == null || res.isEmpty()) {
			return false;
		}
		String first = body.trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
		return !QUIET.contains(first) || res.contains("Нет такого") || res.contains("Есть:") || res.contains("Пример");
	}

	static String execute(MinecraftServer server, ServerPlayer p, String body) {
		String[] parts = body.trim().split("\\s+");
		String cmd = parts[0].toLowerCase(Locale.ROOT);
		String a1 = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "";
		String a2 = parts.length > 2 ? parts[2].toLowerCase(Locale.ROOT) : "";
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
					return Mood.name + ": " + Mood.label() + ", настроение " + (int) Math.round(Mood.mood) + " из 100";
				}
				try {
					double v = Double.parseDouble(a1.replace(',', '.'));
					if (a1.startsWith("+") || a1.startsWith("-")) {
						Mood.add(v);
					} else {
						Mood.set(v);
					}
				} catch (NumberFormatException e) {
					return "mood 70 (поставить), mood +10 или mood -10 (изменить)";
				}
				return Mood.name + ": " + Mood.label() + ", " + (int) Math.round(Mood.mood) + " из 100";
			}
			case "adult" -> {
				Mood.adult = a1.equals("on") || a1.equals("вкл") || a1.equals("1");
				return "18+ " + (Mood.adult ? "включено" : "выключено");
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
			default -> {
				return "Не знаю «" + cmd + "». /wt help";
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
