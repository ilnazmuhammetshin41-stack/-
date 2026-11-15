package ru.watcher;

import java.util.List;
import java.util.Locale;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Команды: в игре с «!» (или /wt команда), из Twitch с «!» только от владельца канала. Названия русские. */
final class Control {

	static final String HELP = String.join("\n",
			"§6Татарочка. Команды пишет только владелец: в чате Twitch или игры с «!», например !имя Алия",
			"§eтат §f позвать   §eимя §fИмя   §eнастроение §f[70 | +10 | -10] (проценты)   §e18 §fвкл|выкл   §eстрим §f новый стрим (табличка с нуля)",
			"§eстой  защищай  готовь  ешь  копай  иди  свети  не-свети  состояние §f (то же есть в окне: ПКМ по ней пустой рукой)",
			"§7Любая обычная команда Майнкрафта тоже работает с «!» вместо слэша: !give @s diamond 5, !time set day, !tp @s 0 100 0",
			"§7Зрители пишут просто + или - (без восклицательного знака).");

	private Control() {}

	/** Русские названия команд и их английские двойники. */
	private static final java.util.Map<String, String> ALIAS = java.util.Map.ofEntries(
			java.util.Map.entry("помощь", "help"), java.util.Map.entry("тат", "tat"), java.util.Map.entry("татарочка", "tat"),
			java.util.Map.entry("позвать", "tat"), java.util.Map.entry("имя", "name"), java.util.Map.entry("настроение", "mood"),
			java.util.Map.entry("18", "adult"), java.util.Map.entry("стрим", "stream"), java.util.Map.entry("статус", "status"),
			java.util.Map.entry("состояние", "status"), java.util.Map.entry("где", "status"), java.util.Map.entry("свети", "light"),
			java.util.Map.entry("не-свети", "unlight"), java.util.Map.entry("несвети", "unlight"), java.util.Map.entry("задание", "task"));

	static String execute(MinecraftServer server, ServerPlayer p, String body) {
		body = body.trim();
		if (body.startsWith("/")) {
			body = body.substring(1).trim();
		}
		final String full = body;
		String[] parts = body.split("\\s+");
		String cmd = parts[0].toLowerCase(Locale.ROOT);
		cmd = ALIAS.getOrDefault(cmd, cmd);
		String a1 = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "";
		switch (cmd) {
			case "", "help" -> {
				return HELP;
			}
			case "status" -> {
				return Companion.status();
			}
			case "tat", "spawn" -> {
				Mood.spawn(p);
				return Mood.name + " появилась";
			}
			case "name" -> {
				String nm = body.length() > parts[0].length() ? body.substring(parts[0].length()).trim() : "";
				if (nm.isEmpty()) {
					return "Сейчас её зовут " + Mood.name + ". Новое имя: !имя Алия";
				}
				Mood.rename((ServerLevel) p.level(), nm);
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
				return Companion.setAdult(p, a1.equals("on") || a1.equals("вкл") || a1.equals("1"));
			}
			case "stream" -> {
				Mood.newStream();
				return "Новый стрим №" + Mood.streamNo + ": табличка зрителей с нуля";
			}
			case "light" -> {
				return Companion.setLight(p, true);
			}
			case "unlight" -> {
				return Companion.setLight(p, false);
			}
			case "task" -> {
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
			if (res != null && !res.isEmpty() && (first.equals("помощь") || first.equals("help") || first.equals("состояние") || first.equals("статус")
					|| first.equals("имя") || first.equals("настроение") || first.equals("18") || first.equals("стрим"))) {
				Util.chat(players.get(0), "§7" + res);
			}
		} catch (Exception e) {
			Util.LOGGER.warn("[watcher] команда из чата «{}» не выполнилась: {}", body, e.toString());
		}
	}
}
