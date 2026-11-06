package ru.watcher;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Все команды мода. Одни и те же слова работают и в игре (/watcher слово ...), и из чата Twitch (!слово ...),
 * но из Twitch только от одного ника (по умолчанию ilnazj).
 */
final class Control {

	static final String HELP = String.join("\n",
			"§6Команды пишутся прямо со слэша: /scene 3, /whisper all, /scare phone ...  (или /watcher команда, /wt команда, или !команда в чате; из Twitch то же с «!»)",
			"§escene §f0..6 | all | final   сцены по отдельности; all = все подряд без боя, в конце победа и титры; final = настоящий бой",
			"§escare §fphone | face | figure | turn | random   скримеры (turn: «не оборачивайся»)",
			"§ewhisper §f[1..6 | ruslan | all]   шёпоты; ruslan: реплики с именем; all: послушать все",
			"§ecave §fbuild | tp | start | pressure <минут> | status   пещера",
			"§eeye §f1..3   разбить Глаз (запустит его сцену)   §eboss   §eending   §edie   §ereset",
			"§ecoords §f[eyes]   координаты входа в Нору (и залов с Глазами)   §evoice §fID | all   §efx §fимя | all   §eevent §f[имя | all]   §efigure   §estage §f0..3   §eheart §f0..1   §efield   §estatus   §eoff/on",
			"§eall §f= всё подряд: сцены, шёпоты, события, скримеры, звуки (с титрами); боя нет, в конце победа и титры");

	private static final java.util.Set<String> QUIET = java.util.Set.of("event", "fx", "voice", "whisper", "scare", "turn", "heart");

	/** Надписи в чате для эффектов не нужны (они мешают), показываем ответ только для ошибок и справок. */
	static boolean show(String body, String res) {
		if (res == null || res.isEmpty()) {
			return false;
		}
		String first = body.trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
		return !QUIET.contains(first) || res.contains("Нет такого") || res.contains("Есть:") || res.contains("Пример");
	}

	private Control() {}

	private static String find(String id) {
		for (String key : Lines.ALL.keySet()) {
			if (key.equalsIgnoreCase(id)) {
				return key;
			}
		}
		return null;
	}

	/** Выполнить команду. Возвращает ответ игроку (из Twitch ответ не показывается). */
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
			case "coords" -> {
				return Cave.coords(a1.equals("eyes") || a1.equals("глаза"));
			}
			case "status" -> {
				return Quest.status() + ", стадия страха " + Dread.stageOf(Dread.state(p));
			}
			case "stage" -> {
				int n = parseInt(a1, -1);
				if (n < 0 || n > 3) {
					return "stage 0..3";
				}
				Dread.forceStage(p, n);
				return "Стадия страха: " + n;
			}
			case "event" -> {
				if (a1.equals("all")) {
					return "Все события по очереди, около " + (eventAll(p) / 20) + " с";
				}
				if (a1.isEmpty()) {
					Ambient.fire(p, 3);
					return "Случайное событие";
				}
				return Ambient.byName(p, a1) ? "Событие " + a1 : "Нет такого. Есть: " + Ambient.NAMES;
			}
			case "figure" -> {
				return Dread.forceFigure(p) ? "Пугало где-то там." : "Не нашлось тёмного места. Встань в темноте или в пещере.";
			}
			case "scare" -> {
				if (a1.equals("all")) {
					return "Все скримеры по очереди, около " + (scareAll(p) / 20) + " с";
				}
				switch (a1) {
					case "phone" -> Scare.phone(p);
					case "face" -> Scare.face(p);
					case "figure" -> Scare.figure(p);
					case "turn" -> Scare.dontTurn(p);
					case "", "random" -> Scare.random(p);
					default -> {
						return "scare phone | face | figure | turn | random";
					}
				}
				return "Скример";
			}
			case "turn" -> {
				Scare.dontTurn(p);
				return "Не оборачивайся";
			}
			case "whisper" -> {
				return whisper(p, a1);
			}
			case "all" -> {
				return all(p);
			}
			case "voice" -> {
				if (a1.equals("all")) {
					return "Все реплики по очереди с титрами, около " + (voiceAll(p) / 20) + " с";
				}
				String key = find(a1);
				if (key == null) {
					return "Нет такой реплики. Пример: voice S3_01";
				}
				Voice.say(p, key);
				return key;
			}
			case "fx" -> {
				if (a1.equals("all")) {
					return "Все звуки по очереди (без гула и благодарности), около " + (fxAll(p) / 20) + " с";
				}
				if (!Lines.FX.containsKey(a1)) {
					return "Есть: " + String.join(" ", Lines.FX.keySet());
				}
				Voice.fx(p, a1, 1.0, 1.0);
				return a1;
			}
			case "heart" -> {
				double v = parseDouble(a1, 0.8);
				Heart.force(Math.max(0, Math.min(1, v)), parseInt(a2, 20));
				return "Сердцебиение " + v;
			}
			case "scene", "scenes" -> {
				String id = cmd.equals("scenes") ? "all" : a1;
				if (id.equals("all")) {
					Scenes.playAll(p, 0, () -> Boss.endingSpeech(p, true));
					return "Все сцены подряд, без боя; в конце сразу победа и титры";
				}
				if (id.equals("final")) {
					Boss.begin(p);
					return "Бой с Пугалом";
				}
				if (!Scenes.exists(id)) {
					return "scene 0..6 | all | final";
				}
				return Scenes.play(p, id, true, null) ? "Сцена " + id : "Сейчас уже идёт другая сцена";
			}
			case "cave" -> {
				return cave(p, level, a1, a2);
			}
			case "eye" -> {
				int n = parseInt(a1, 0);
				if (n < 1 || n > 3) {
					return "eye 1..3";
				}
				int idx = n - 1;
				Vec3 at = Quest.caveBuilt ? new Vec3(Quest.eyeX[idx] + 0.5, Quest.eyeY[idx] + 2, Quest.eyeZ[idx] + 0.5) : p.position();
				Cave.destroy(p, idx, level, at);
				return "Глаз " + n + " разбит";
			}
			case "boss" -> {
				Boss.begin(p);
				return "Бой с Пугалом";
			}
			case "ending" -> {
				Quest.phase = 4;
				Boss.finale(p);
				return "Финал";
			}
			case "die" -> {
				Quest.onNearDeath(p);
				return "Полсердца, но живой";
			}
			case "phase" -> {
				int n = parseInt(a1, -2);
				if (n < 0 || n > 4) {
					return "phase 0..4";
				}
				Quest.phase = n;
				Quest.save(server);
				return "Фаза " + n;
			}
			case "field" -> {
				Field.ensure(level, () -> Util.bar(p, "Поле готово"));
				return "Строю поле";
			}
			case "reset" -> {
				Cut.abort(p);
				Quest.resetGame(server);
				Dread.reset();
				Boss.reset();
				return "Игра начнётся заново (пролог, потом всё остальное)";
			}
			case "off" -> {
				Dread.disable(p);
				return "Страх выключен";
			}
			case "on" -> {
				Dread.forceStage(p, Dread.stageOf(Dread.state(p)));
				return "Страх включён";
			}
			default -> {
				return "Не знаю «" + cmd + "». /watcher help";
			}
		}
	}


	// ====== «Всё подряд»: каждая функция ставит задачи в очередь и возвращает длительность в тиках ======

	private static int whisperAll(ServerPlayer p) {
		int t = 0;
		for (String id : List.of("W_01", "W_02", "W_03", "W_04", "W_05", "W_06", "N_01", "N_02", "N_03")) {
			final String fid = id;
			Util.later(t, () -> Voice.say(p, fid));
			t += Lines.get(id).ticks() + 30;
		}
		return t;
	}

	private static int voiceAll(ServerPlayer p) {
		int t = 0;
		for (Lines.Line l : Lines.ALL.values()) {
			final String id = l.id();
			Util.later(t, () -> Voice.say(p, id));
			t += l.ticks() + 20;
		}
		return t;
	}

	private static int fxAll(ServerPlayer p) {
		int t = 0;
		for (String k : Lines.FX.keySet()) {
			if (k.equals("ending_thanks") || k.equals("hum")) {
				continue;
			}
			final String fk = k;
			Util.later(t, () -> {
				Voice.fx(p, fk, 1.0, 1.0);
			});
			t += Lines.FX.get(k) + 25;
		}
		return t;
	}

	private static int eventAll(ServerPlayer p) {
		int t = 0;
		for (String n : Ambient.NAMES.split(" ")) {
			final String fn = n;
			Util.later(t, () -> {
				Ambient.byName(p, fn);
			});
			t += 20 * 14;
		}
		return t;
	}

	private static int scareAll(ServerPlayer p) {
		int t = 0;
		for (String n : new String[] {"phone", "face", "figure"}) {
			final String fn = n;
			Util.later(t, () -> {
				switch (fn) {
					case "phone" -> Scare.phone(p);
					case "face" -> Scare.face(p);
					default -> Scare.figure(p);
				}
			});
			t += 20 * 10;
		}
		return t;
	}

	/** Всё подряд: все сцены с титрами, потом шёпоты, события, скримеры и звуки. */
	private static String all(ServerPlayer p) {
		boolean started = Cut.active(p);
		if (started) {
			return "Сейчас идёт сцена, подожди";
		}
		Scenes.playAll(p, 0, () -> {
			int t1 = whisperAll(p) + 60;
			Util.later(t1, () -> {
				int t2 = eventAll(p) + 60;
				Util.later(t2, () -> {
					int t3 = scareAll(p) + 60;
					Util.later(t3, () -> {
						int t4 = fxAll(p) + 60;
						Util.later(t4, () -> Boss.endingSpeech(p, true));
					});
				});
			});
		});
		return "Всё подряд: сцены, шёпоты, события, скримеры, звуки; в конце сразу победа и титры (без боя)";
	}

	private static String whisper(ServerPlayer p, String a) {
		List<String> all = List.of("W_01", "W_02", "W_03", "W_04", "W_05", "W_06", "N_01", "N_02", "N_03");
		if (a.equals("all")) {
			return "Все шёпоты по очереди, около " + (whisperAll(p) / 20) + " с";
		}
		if (a.equals("ruslan") || a.equals("руслан")) {
			Voice.say(p, "N_0" + (1 + ThreadLocalRandom.current().nextInt(3)));
			return "Шёпот с именем";
		}
		int n = parseInt(a, 0);
		if (n >= 1 && n <= 6) {
			Voice.say(p, "W_0" + n);
			return "Шёпот " + n;
		}
		Voice.say(p, "W_0" + (1 + ThreadLocalRandom.current().nextInt(5)));
		return "Шёпот";
	}

	private static String cave(ServerPlayer p, ServerLevel level, String a1, String a2) {
		switch (a1) {
			case "build" -> {
				Vec3 look = p.getLookAngle();
				double len = Math.max(0.01, Math.hypot(look.x, look.z));
				Quest.exX = (int) Math.floor(p.getX() + look.x / len * 25);
				Quest.exZ = (int) Math.floor(p.getZ() + look.z / len * 25);
				Quest.exSet = true;
				Quest.caveBuilt = false;
				Cave.build(level);
				return "Строю пещеру впереди (на 25 блоков), это займёт несколько секунд";
			}
			case "tp" -> {
				if (!Quest.caveBuilt) {
					return "Пещера ещё не построена (cave build)";
				}
				Util.runAs(p, "tp @s " + Util.n(Quest.exX + 0.5) + " " + (Quest.caveSurface + 1) + " " + Util.n(Quest.exZ + 0.5));
				return "Ты у входа в Нору";
			}
			case "start" -> {
				Quest.phase = 2;
				return "Фаза: пещера (сцена у входа пропущена)";
			}
			case "pressure" -> {
				Quest.phase = 2;
				Quest.caveTicks = (long) (parseDouble(a2, 10) * 1200);
				return "Давление как на " + (Quest.caveTicks / 1200) + "-й минуте (нужно быть внутри пещеры)";
			}
			case "status", "" -> {
				return Quest.status();
			}
			default -> {
				return "cave build | tp | start | pressure <минут> | status";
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

	/** Сообщение из Twitch (уже проверено: это ник владельца и текст начинается с «!»). Ответ не показывается. */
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
			// эти команды из Twitch показывают ответ в игре (например, координаты входа для подсказки стримеру)
			String first = body.split("\\s+")[0].toLowerCase();
			if (res != null && (first.equals("coords") || first.equals("status") || first.equals("help"))) {
				Util.chat(players.get(0), "§7" + res);
			}
		} catch (Exception e) {
			Util.LOGGER.warn("[watcher] команда из чата «{}» не выполнилась: {}", body, e.toString());
		}
	}
}
