package ru.watcher;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.ToIntFunction;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Рейтинг зрителей: сообщения, «да» (добрые) и «нет» (злые) за главу и за всё время.
 * Хранится в мире (thewatcher_viewers.properties).
 */
final class Viewers {

	static final class Stat {
		String display;
		int msgs;
		int yes;
		int no;
		int totalMsgs;
		int totalYes;
		int totalNo;
		int buys;
	}

	static final Map<String, Stat> ALL = new HashMap<>();
	private static boolean dirty = false;

	private Viewers() {}

	static Stat of(String login, String display) {
		Stat s = ALL.computeIfAbsent(login.toLowerCase(), k -> new Stat());
		if (display != null && !display.isBlank()) {
			s.display = display;
		}
		if (s.display == null) {
			s.display = login;
		}
		return s;
	}

	static void message(String login, String display) {
		Stat s = of(login, display);
		s.msgs++;
		s.totalMsgs++;
		dirty = true;
	}

	static void vote(String login, String display, boolean yes) {
		Stat s = of(login, display);
		if (yes) {
			s.yes++;
			s.totalYes++;
		} else {
			s.no++;
			s.totalNo++;
		}
		dirty = true;
	}

	static void bought(String login, String display) {
		of(login, display).buys++;
		dirty = true;
	}

	/** Новая глава: счётчики главы с нуля, общие остаются. */
	static void newChapter() {
		for (Stat s : ALL.values()) {
			s.msgs = 0;
			s.yes = 0;
			s.no = 0;
			s.buys = 0;
		}
		dirty = true;
	}

	static List<Stat> top(ToIntFunction<Stat> key, int n) {
		List<Stat> l = new ArrayList<>();
		for (Stat s : ALL.values()) {
			if (key.applyAsInt(s) > 0) {
				l.add(s);
			}
		}
		l.sort(Comparator.comparingInt(key).reversed());
		return l.size() > n ? l.subList(0, n) : l;
	}

	static String line(String title, ToIntFunction<Stat> key, String unit) {
		List<Stat> t = top(key, 3);
		if (t.isEmpty()) {
			return title + ": никого";
		}
		StringBuilder b = new StringBuilder(title).append(": ");
		for (int i = 0; i < t.size(); i++) {
			if (i > 0) {
				b.append(", ");
			}
			b.append(t.get(i).display).append(" (").append(key.applyAsInt(t.get(i))).append(' ').append(unit).append(')');
		}
		return b.toString();
	}

	/** Итоги главы на экране: самый добрый, самый злой, самый активный. */
	static void board(ServerPlayer p) {
		List<Stat> kind = top(s -> s.yes, 1);
		List<Stat> evil = top(s -> s.no, 1);
		List<Stat> act = top(s -> s.msgs, 1);
		String[][] slides = {
				{"Итоги главы", "§7зрители этого стрима"},
				{"§aСамый добрый", kind.isEmpty() ? "§7никого" : "§f" + kind.get(0).display + " §7(" + kind.get(0).yes + " «да»)"},
				{"§cСамый злой", evil.isEmpty() ? "§7никого" : "§f" + evil.get(0).display + " §7(" + evil.get(0).no + " «нет»)"},
				{"§eСамый активный", act.isEmpty() ? "§7никого" : "§f" + act.get(0).display + " §7(" + act.get(0).msgs + " сообщ.)"}};
		int t = 0;
		for (String[] sl : slides) {
			final String a = sl[0];
			final String b = sl[1];
			Util.later(t, () -> {
				Util.runAs(p, "title @s times 10 70 15");
				Util.runAs(p, "title @s subtitle {text:\"" + Util.esc(b) + "\"}");
				Util.runAs(p, "title @s title {text:\"" + Util.esc(a) + "\",bold:true}");
			});
			t += 95;
		}
		Util.later(t, () -> {
			Util.chat(p, "§6=== Итоги главы ===");
			Util.chat(p, "§a" + line("Добрые", s -> s.yes, "да"));
			Util.chat(p, "§c" + line("Злые", s -> s.no, "нет"));
			Util.chat(p, "§e" + line("Активные", s -> s.msgs, "сообщ."));
		});
	}

	private static Path file(MinecraftServer s) {
		return s.getWorldPath(LevelResource.ROOT).resolve("thewatcher_viewers.properties");
	}

	static void load(MinecraftServer server) {
		ALL.clear();
		Path f = file(server);
		if (!Files.exists(f)) {
			return;
		}
		Properties p = new Properties();
		try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
			p.load(r);
		} catch (IOException e) {
			Util.LOGGER.warn("[watcher] не удалось прочитать рейтинг: {}", e.toString());
			return;
		}
		for (String login : p.stringPropertyNames()) {
			String[] v = p.getProperty(login).split("\\|");
			if (v.length < 8) {
				continue;
			}
			Stat s = of(login, v[0]);
			try {
				s.msgs = Integer.parseInt(v[1]);
				s.yes = Integer.parseInt(v[2]);
				s.no = Integer.parseInt(v[3]);
				s.totalMsgs = Integer.parseInt(v[4]);
				s.totalYes = Integer.parseInt(v[5]);
				s.totalNo = Integer.parseInt(v[6]);
				s.buys = Integer.parseInt(v[7]);
			} catch (NumberFormatException ignored) {
				// повреждённая строка: пропустить
			}
		}
	}

	static void save(MinecraftServer server) {
		if (!dirty) {
			return;
		}
		dirty = false;
		Properties p = new Properties();
		for (Map.Entry<String, Stat> e : ALL.entrySet()) {
			Stat s = e.getValue();
			p.setProperty(e.getKey(), s.display.replace("|", "") + "|" + s.msgs + "|" + s.yes + "|" + s.no + "|" + s.totalMsgs + "|"
					+ s.totalYes + "|" + s.totalNo + "|" + s.buys);
		}
		try (Writer w = Files.newBufferedWriter(file(server), StandardCharsets.UTF_8)) {
			p.store(w, "Рейтинг зрителей: ник=имя|сообщ|да|нет|всего_сообщ|всего_да|всего_нет|покупки");
		} catch (IOException e) {
			Util.LOGGER.warn("[watcher] не удалось сохранить рейтинг: {}", e.toString());
		}
	}
}
