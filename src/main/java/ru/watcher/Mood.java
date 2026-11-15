package ru.watcher;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Татарочка: спутница игрока. Имя меняет только владелец. Настроение хранится от -1000 (злая) до +1000 (добрая), на экране это
 * проценты. Каждый «+» или «-» зрителя сдвигает настроение ровно на 1; действия стримера (удар, цветы, еда) двигают намного сильнее.
 * Наверху шкала, справа посередине табличка: команды для зрителей, топ-3 активных, самый добрый и самый злой за этот стрим.
 */
final class Mood {

	static final String BAR = "thewatcher:mood";
	static final String SIDE = "wt_side";
	static final String TAG = "wt_tat";
	static final String DEFAULT_NAME = "Татарочка";
	static final int RANGE = 1000;

	static String name = DEFAULT_NAME;
	/** От -1000 (злая) до +1000 (добрая). */
	static double mood = 0;
	static boolean adult = false;
	static boolean spawned = false;
	/** Номер стрима: увеличивается при запуске мира и командой «стрим». Табличка зрителей считается заново на каждый стрим. */
	static int streamNo = 1;
	static UUID companionId = null;

	private static boolean barUp = false;
	private static long seenSince = -1;
	private static boolean greeted = false;
	private static boolean dirty = true;
	private static boolean sideDirty = true;
	private static long lastSave = 0;
	private static long secondStart = 0;
	private static int votesThisSecond = 0;
	private static String[] sideLines = new String[0];

	/** Статистика зрителей за этот стрим: ник → {плюсы, минусы}. */
	private static final Map<String, int[]> VIEWERS = new LinkedHashMap<>();
	private static final Map<String, Long> LAST_VOTE = new HashMap<>();

	/** Сколько настроения даёт один голос зрителя, пауза одного зрителя между голосами (тики) и общий предел голосов в секунду. */
	static final double VOTE = 1;
	static final int VOTE_COOLDOWN = 10;
	static final int MAX_VOTES_PER_SECOND = 30;

	private Mood() {}

	// ====== Состояние ======

	private static Path file(MinecraftServer s) {
		return s.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("thewatcher_tatarochka.properties");
	}

	static void load(MinecraftServer s) {
		Properties p = new Properties();
		Path f = file(s);
		if (Files.exists(f)) {
			try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
				p.load(r);
			} catch (IOException e) {
				Util.LOGGER.warn("[watcher] не удалось прочитать Татарочку: {}", e.toString());
			}
		}
		name = cleanName(p.getProperty("name", DEFAULT_NAME));
		try {
			mood = clamp(Double.parseDouble(p.getProperty("mood2", "0")));
		} catch (NumberFormatException e) {
			mood = 0;
		}
		adult = Boolean.parseBoolean(p.getProperty("adult", "false"));
		spawned = Boolean.parseBoolean(p.getProperty("spawned", "false"));
		try {
			streamNo = Integer.parseInt(p.getProperty("stream", "0")) + 1;     // запуск мира = новый стрим
		} catch (NumberFormatException e) {
			streamNo = 1;
		}
		Companion.load(p);
		VIEWERS.clear();
		LAST_VOTE.clear();
		barUp = false;
		dirty = true;
		sideDirty = true;
	}

	static void save(MinecraftServer s) {
		Properties p = new Properties();
		p.setProperty("name", name);
		p.setProperty("mood2", String.valueOf(mood));
		p.setProperty("adult", String.valueOf(adult));
		p.setProperty("spawned", String.valueOf(spawned));
		p.setProperty("stream", String.valueOf(streamNo));
		Companion.save(p);
		try {
			Path f = file(s);
			Files.createDirectories(f.getParent());
			try (Writer w = Files.newBufferedWriter(f, StandardCharsets.UTF_8)) {
				p.store(w, "Татарочка: имя, настроение (-1000 злая ... 1000 добрая), 18+, запасы и задание");
			}
		} catch (IOException e) {
			Util.LOGGER.warn("[watcher] не удалось сохранить Татарочку: {}", e.toString());
		}
	}

	static void reset() {
		barUp = false;
		dirty = true;
		sideDirty = true;
		companionId = null;
		seenSince = -1;
		greeted = false;
		VIEWERS.clear();
		LAST_VOTE.clear();
		Companion.reset();
	}

	static double clamp(double v) {
		return Math.max(-RANGE, Math.min(RANGE, v));
	}

	/** Имя: до 24 символов, без служебных знаков (так нельзя сломать команды). */
	static String cleanName(String raw) {
		if (raw == null) {
			return DEFAULT_NAME;
		}
		String s = raw.replaceAll("[\\p{Cntrl}\"\\\\{}\\[\\]<>$§]", "").trim().replaceAll("\\s+", " ");
		if (s.length() > 24) {
			s = s.substring(0, 24).trim();
		}
		return s.isEmpty() ? DEFAULT_NAME : s;
	}

	// ====== Настроение ======

	/** Доброта в процентах: 0 (в ярости) ... 100 (обожает). Именно её видят зрители. */
	static int pct() {
		return (int) Math.round((mood + RANGE) / (2.0 * RANGE) * 100.0);
	}

	/** Доброта от 0 до 1. */
	static double kind() {
		return (mood + RANGE) / (2.0 * RANGE);
	}

	static String label() {
		int p = pct();
		if (p < 12) {
			return "в ярости";
		}
		if (p < 35) {
			return "злая";
		}
		if (p < 65) {
			return "обычная";
		}
		if (p < 88) {
			return "добрая";
		}
		return "обожает тебя";
	}

	static String barColor() {
		int p = pct();
		return p < 35 ? "red" : p < 65 ? "yellow" : "green";
	}

	/** Изменить настроение на delta (в единицах шкалы, всего их 2000). */
	static void add(double delta) {
		double nv = clamp(mood + delta);
		if (nv != mood) {
			mood = nv;
			dirty = true;
		}
	}

	static void set(double v) {
		mood = clamp(v);
		dirty = true;
	}

	/** Для владельца: задать в процентах (0..100) или сдвинуть на столько-то процентных пунктов. */
	static void setPct(double pct) {
		set(Math.max(0, Math.min(100, pct)) * 20 - RANGE);
	}

	static void addPct(double pct) {
		add(pct * 20);
	}

	// ====== Голоса зрителей и статистика стрима ======

	/**
	 * Голос зрителя: «+»/«плюс»/«добрая» добавляет 1, «-»/«минус»/«злая» убирает 1. Возвращает true, если это был голос.
	 * Зритель может голосовать не чаще, чем раз в полсекунды, всего учитывается не больше MAX_VOTES_PER_SECOND в секунду.
	 */
	static boolean vote(String user, String text) {
		Boolean v = parseVote(text);
		if (v == null) {
			return false;
		}
		String who = (user == null || user.isBlank() ? "зритель" : user.trim()).toLowerCase(Locale.ROOT);
		if (Util.now - secondStart >= 20) {
			secondStart = Util.now;
			votesThisSecond = 0;
		}
		Long last = LAST_VOTE.get(who);
		if (last != null && Util.now - last < VOTE_COOLDOWN) {
			return true;
		}
		if (votesThisSecond >= MAX_VOTES_PER_SECOND) {
			return true;
		}
		votesThisSecond++;
		LAST_VOTE.put(who, Util.now);
		int[] st = VIEWERS.computeIfAbsent(who, k -> new int[2]);
		st[v ? 0 : 1]++;
		add(v ? VOTE : -VOTE);
		sideDirty = true;
		return true;
	}

	static Boolean parseVote(String raw) {
		if (raw == null) {
			return null;
		}
		String s = raw.trim().toLowerCase(Locale.ROOT).replace("ё", "е");
		s = s.replaceAll("^[!./]+", "").replaceAll("[!?.,)]+$", "").trim();
		return switch (s) {
			case "+", "++", "+++", "плюс", "добрая", "добрее", "добро" -> Boolean.TRUE;
			case "-", "--", "---", "–", "—", "минус", "злая", "злее", "зло" -> Boolean.FALSE;
			default -> null;
		};
	}

	/** Новый стрим: счётчики зрителей обнуляются, настроение, имя, запасы и задание остаются. */
	static void newStream() {
		streamNo++;
		VIEWERS.clear();
		LAST_VOTE.clear();
		sideDirty = true;
	}

	/** Зрители по убыванию активности (плюсы + минусы). */
	static List<Map.Entry<String, int[]>> top() {
		List<Map.Entry<String, int[]>> l = new ArrayList<>(VIEWERS.entrySet());
		l.sort((a, b) -> Integer.compare(b.getValue()[0] + b.getValue()[1], a.getValue()[0] + a.getValue()[1]));
		return l;
	}

	// ====== Появление и имя ======

	static Entity find(ServerLevel level) {
		if (companionId != null) {
			Entity e = level.getEntity(companionId);
			if (e != null && e.isAlive()) {
				return e;
			}
		}
		for (Entity e : level.getAllEntities()) {
			if (e.entityTags().contains(TAG)) {
				companionId = e.getUUID();
				return e;
			}
		}
		return null;
	}

	/** Появиться рядом с игроком (старая Татарочка исчезает). */
	static void spawn(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		Util.tryRun(level, p.position(), "kill @e[tag=" + TAG + "]");
		Util.tryRun(level, p.position(), "kill @e[tag=wt_brain]");
		Vec3 look = p.getLookAngle();
		double len = Math.max(0.01, Math.hypot(look.x, look.z));
		Vec3 at = p.position().add(look.x / len * 2.2, 0, look.z / len * 2.2);
		companionId = Actors.companion(level, at, name, Actors.yawTo(at, p.position()));
		Companion.spawnBrain(level, at);
		spawned = true;
		dirty = true;
		save(level.getServer());
	}

	static void rename(ServerLevel level, String raw) {
		name = cleanName(raw);
		Util.tryRun(level, Vec3.ZERO, "data merge entity @e[tag=" + TAG + ",limit=1] {CustomName:\"" + Util.esc(name) + "\"}");
		dirty = true;
		sideDirty = true;
		save(level.getServer());
	}

	/** Стример ударил её: она злится (-30), а при повторном ударе или если и так злая бросается в погоню. */
	static void hit(ServerPlayer p) {
		add(-30);
		Companion.onHit(p);
	}

	// ====== Шкала и табличка ======

	private static String moodText() {
		return name + ": " + label() + " " + pct() + "%";
	}

	private static void ensureBar(ServerLevel level) {
		if (barUp) {
			return;
		}
		Util.tryRun(level, Vec3.ZERO, "bossbar remove " + BAR);
		Util.run(level, Vec3.ZERO, "bossbar add " + BAR + " \"" + Util.esc(moodText()) + "\"");
		Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " style notched_20");
		Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " max 100");
		Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " players @a");
		barUp = true;
		dirty = true;
		sideDirty = true;
		sideLines = new String[0];
	}

	private static String clip(String nick) {
		return nick.length() > 14 ? nick.substring(0, 14) : nick;
	}

	/** Строки таблички сверху вниз. Пробелы внутри строки заменяются неразрывными: иначе команда scoreboard их не примет. */
	static String[] boardLines() {
		List<String> l = new ArrayList<>();
		l.add("§a+ §7= подобрить");
		l.add("§c- §7= разозлить");
		l.add(" ");
		l.add("§eСамые активные:");
		List<Map.Entry<String, int[]>> top = top();
		for (int i = 0; i < 3; i++) {
			if (i < top.size()) {
				Map.Entry<String, int[]> e = top.get(i);
				l.add("§f" + (i + 1) + ". " + clip(e.getKey()) + " §7" + (e.getValue()[0] + e.getValue()[1]));
			} else {
				l.add("§8" + (i + 1) + ". ---");
			}
		}
		String kind = null;
		String evil = null;
		int kb = 0;
		int eb = 0;
		for (Map.Entry<String, int[]> e : VIEWERS.entrySet()) {
			if (e.getValue()[0] > kb) {
				kb = e.getValue()[0];
				kind = e.getKey();
			}
			if (e.getValue()[1] > eb) {
				eb = e.getValue()[1];
				evil = e.getKey();
			}
		}
		l.add("§aДобрый: §f" + (kind == null ? "---" : clip(kind) + " §7" + kb));
		l.add("§cЗлой: §f" + (evil == null ? "---" : clip(evil) + " §7" + eb));
		l.add("§7Стрим №" + streamNo + (adult ? "  §d18+" : ""));
		return l.toArray(new String[0]);
	}

	private static void sideBoard(ServerLevel level) {
		String[] lines = boardLines();
		boolean same = lines.length == sideLines.length;
		for (int i = 0; same && i < lines.length; i++) {
			same = lines[i].equals(sideLines[i]);
		}
		if (same) {
			return;
		}
		Vec3 at = Vec3.ZERO;
		Util.tryRun(level, at, "scoreboard objectives remove " + SIDE);
		Util.run(level, at, "scoreboard objectives add " + SIDE + " dummy {text:\"" + Util.esc(name) + " " + pct() + "%\",color:\"gold\",bold:true}");
		Util.tryRun(level, at, "scoreboard objectives modify " + SIDE + " numberformat blank");
		for (int i = 0; i < lines.length; i++) {
			String entry = (lines[i] + "§" + Integer.toHexString(i)).replace(' ', ' ');   // хвост §N: одинаковые строки не склеиваются
			Util.run(level, at, "scoreboard players set " + entry + " " + SIDE + " " + (lines.length - i));
		}
		Util.run(level, at, "scoreboard objectives setdisplay sidebar " + SIDE);
		sideLines = lines;
	}

	/** Каждый тик для настоящего игрока. */
	static void tick(MinecraftServer server, ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		if (seenSince < 0) {
			seenSince = Util.now;
		}
		if (!greeted && Util.now - seenSince >= 100) {                  // через 5 секунд после захода: она появляется и здоровается
			greeted = true;
			Companion.greet(p);
		}
		if (Util.now % 1200 == 0 && mood != 0) {
			mood += mood > 0 ? -5 : 5;                      // настроение медленно тянется к середине
			dirty = true;
		}
		if (Util.now % 10 == 0 && (dirty || sideDirty)) {
			boolean d = dirty;
			dirty = false;
			sideDirty = false;
			ensureBar(level);
			if (d) {
				Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " name \"" + Util.esc(moodText()) + "\"");
				Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " value " + pct());
				Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " color " + barColor());
			}
			sideBoard(level);
		}
		Companion.tick(server, p);
		if (Util.now - lastSave > 1200) {
			lastSave = Util.now;
			save(server);
		}
	}

	static void markDirty() {
		dirty = true;
		sideDirty = true;
	}
}
