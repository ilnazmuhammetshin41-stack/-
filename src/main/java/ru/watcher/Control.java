package ru.watcher;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Команды стримера (в игре /wt ... или /команда, из Twitch !команда только от владельца). */
final class Control {

	static final String HELP = String.join("\n",
			"§6Команды: /step, /next, /hint ... (или /wt команда, или !команда в чате; из Twitch то же с «!»)",
			"§estatus §f состояние главы   §estep §f0..11 перейти к шагу   §enext §f пройти текущий шаг   §erestart §f глава заново",
			"§ehint §f подсказка Луны сразу   §evote §f открыть голосование   §ethreshold §fN порог подсказки   §etop §f рейтинг   §eboard §f итоги",
			"§escare §fphone | face | figure | turn | random   §ewhisper §f[1..6 | ruslan]   §evoice §fID   §efx §fимя   §eevent §f[имя]   §eheart §f0..1",
			"§erewards §f награды за баллы   §ereward §fдействие (проверить)   §ecoords §f где локация",
			"§7Зрители (все): «да»/«нет» в чате для подсказки, награды за баллы канала");

	private static final java.util.Set<String> QUIET = java.util.Set.of("event", "fx", "voice", "whisper", "scare", "turn", "heart", "reward");

	private Control() {}

	/** Надписи в чате для эффектов не нужны (они мешают), показываем ответ только для ошибок и справок. */
	static boolean show(String body, String res) {
		if (res == null || res.isEmpty()) {
			return false;
		}
		String first = body.trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
		return !QUIET.contains(first) || res.contains("Нет такого") || res.contains("Есть:") || res.contains("Пример");
	}

	private static String find(String id) {
		for (String key : Lines.ALL.keySet()) {
			if (key.equalsIgnoreCase(id)) {
				return key;
			}
		}
		for (String key : Script1.ALL.keySet()) {
			if (key.equalsIgnoreCase(id)) {
				return key;
			}
		}
		return null;
	}

	static String execute(MinecraftServer server, ServerPlayer p, String body) {
		String[] parts = body.trim().split("\\s+");
		String cmd = parts[0].toLowerCase(Locale.ROOT);
		String a1 = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "";
		String a2 = parts.length > 2 ? parts[2].toLowerCase(Locale.ROOT) : "";
		ServerLevel level = (ServerLevel) p.level();
		switch (cmd) {
			case "", "help" -> {
				return HELP;
			}
			case "status" -> {
				return Ch1.status();
			}
			case "coords" -> {
				return Story.built ? "Центр поля: X " + Story.cx + ", Y " + (Story.gy + 1) + ", Z " + Story.cz : "Локация ещё не построена";
			}
			case "step" -> {
				int n = parseInt(a1, -1);
				if (n < 0 || n > Ch1.DONE || !Story.built) {
					return "step 0.." + Ch1.DONE + (Story.built ? "" : " (локация ещё строится)");
				}
				if (Cine.active(p)) {
					Cine.abort(p);
				}
				Ch1.scripted = false;
				Ch1.enter(p, n);
				return "Шаг " + n;
			}
			case "next" -> {
				if (!Story.built) {
					return "Локация ещё строится";
				}
				Ch1.skip(p);
				return "Шаг пройден, теперь " + Story.step;
			}
			case "restart" -> {
				if (Cine.active(p)) {
					Cine.abort(p);
				}
				Story.restart(server);
				Ch1.reset();
				Util.tryRun(level, p.position(), "kill @e[tag=wt_pillarsym]");
				if (Story.built) {
					Set1.closeGate(level, false);
				}
				Util.runAs(p, "clear @s minecraft:paper");
				return "Глава начнётся заново";
			}
			case "hint" -> {
				Hints.fire(p);
				return "Подсказка";
			}
			case "vote" -> {
				String hid = Story.step < Ch1.HINT.length ? Ch1.HINT[Story.step] : null;
				if (hid == null) {
					return "На этом шаге подсказки нет";
				}
				Hints.openFor(level, Script1.ALL.get(hid).text(), () -> null);
				return "Голосование за подсказку открыто";
			}
			case "threshold" -> {
				int n = parseInt(a1, -1);
				if (n < 1) {
					return "threshold N (сейчас " + Config.hintThreshold + ")";
				}
				Config.hintThreshold = n;
				Util.run(level, p.position(), "bossbar set " + Hints.BAR + " max " + n);
				return "Порог подсказки: " + n;
			}
			case "top" -> {
				return Viewers.line("Добрые", s -> s.yes, "да") + "\n" + Viewers.line("Злые", s -> s.no, "нет") + "\n"
						+ Viewers.line("Активные", s -> s.msgs, "сообщ.");
			}
			case "board" -> {
				Viewers.board(p);
				return "Итоги главы";
			}
			case "rewards" -> {
				return "Награды: новые id сами пишутся в config/thewatcher_rewards.properties (по умолчанию «" + Config.rewardDefault
						+ "»). Действия: " + String.join(", ", Rewards.ACTIONS) + ". Выполнено: " + Rewards.done + ", в очереди: " + Rewards.pending();
			}
			case "reward" -> {
				return Rewards.run(p, a1) ? "Награда " + a1 : "Есть: " + String.join(" ", Rewards.ACTIONS);
			}
			case "scare" -> {
				switch (a1) {
					case "phone" -> Scare.phone(p);
					case "face", "photo" -> Scare.face(p);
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
				String key = find(a1);
				if (key == null) {
					return "Нет такой реплики. Пример: voice C1_05";
				}
				Voice.line(p, key);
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
			if (res != null && (first.equals("coords") || first.equals("status") || first.equals("help") || first.equals("top"))) {
				Util.chat(players.get(0), "§7" + res);
			}
		} catch (Exception e) {
			Util.LOGGER.warn("[watcher] команда из чата «{}» не выполнилась: {}", body, e.toString());
		}
	}
}
