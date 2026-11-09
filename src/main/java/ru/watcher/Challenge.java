package ru.watcher;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/**
 * Алмазный челлендж. Игроку сразу выдают полностью зачарованную алмазную броню, меч и кирку, потом спрашивают в чате,
 * сколько алмазов добыть и за сколько минут (0 или «нет»: без ограничения времени). Дальше сверху полоса с числом алмазов
 * и временем. Алмазы считаются по статистике «подобрано» (Stats.ITEM_PICKED_UP), так что считается всё, что игрок поднял.
 */
final class Challenge {

	enum Phase {NONE, ASK_COUNT, ASK_TIME, RUNNING, DONE}

	static final String BAR = "thewatcher:diamonds";
	static final String TBAR = "thewatcher:timer";
	static final int MAX_COUNT = 100000;
	static final int MAX_MINUTES = 100000;

	static Phase phase = Phase.NONE;
	static int target = 0;
	/** 0: без ограничения времени. */
	static int minutes = 0;
	/** Сколько тиков идёт челлендж (пока сервер не на паузе и идёт сама игра). */
	static long elapsed = 0;
	static int baseline = 0;
	static boolean gearGiven = false;
	/** Результат последнего челленджа: 1 успех, 2 время вышло, 0 нет. */
	static int result = 0;
	static int resultCollected = 0;
	static long resultTicks = 0;

	private static boolean barUp = false;
	private static boolean asked = false;
	private static long lastSave = 0;

	private Challenge() {}

	// ====== Состояние в файле мира ======

	private static Path file(MinecraftServer s) {
		return s.getWorldPath(LevelResource.ROOT).resolve("thewatcher_challenge.properties");
	}

	private static int i(Properties p, String k, int d) {
		try {
			return Integer.parseInt(p.getProperty(k, String.valueOf(d)).trim());
		} catch (NumberFormatException e) {
			return d;
		}
	}

	private static long l(Properties p, String k, long d) {
		try {
			return Long.parseLong(p.getProperty(k, String.valueOf(d)).trim());
		} catch (NumberFormatException e) {
			return d;
		}
	}

	static void load(MinecraftServer s) {
		Properties p = new Properties();
		Path f = file(s);
		if (Files.exists(f)) {
			try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
				p.load(r);
			} catch (IOException e) {
				Util.LOGGER.warn("[watcher] не удалось прочитать челлендж: {}", e.toString());
			}
		}
		int ph = i(p, "phase", 0);
		phase = ph >= 0 && ph < Phase.values().length ? Phase.values()[ph] : Phase.NONE;
		target = i(p, "target", 0);
		minutes = i(p, "minutes", 0);
		elapsed = l(p, "elapsed", 0);
		baseline = i(p, "baseline", 0);
		gearGiven = Boolean.parseBoolean(p.getProperty("gearGiven", "false"));
		result = i(p, "result", 0);
		resultCollected = i(p, "resultCollected", 0);
		resultTicks = l(p, "resultTicks", 0);
		asked = false;
	}

	static void save(MinecraftServer s) {
		Properties p = new Properties();
		p.setProperty("phase", String.valueOf(phase.ordinal()));
		p.setProperty("target", String.valueOf(target));
		p.setProperty("minutes", String.valueOf(minutes));
		p.setProperty("elapsed", String.valueOf(elapsed));
		p.setProperty("baseline", String.valueOf(baseline));
		p.setProperty("gearGiven", String.valueOf(gearGiven));
		p.setProperty("result", String.valueOf(result));
		p.setProperty("resultCollected", String.valueOf(resultCollected));
		p.setProperty("resultTicks", String.valueOf(resultTicks));
		try {
			Path f = file(s);
			Files.createDirectories(f.getParent());
			try (Writer w = Files.newBufferedWriter(f, StandardCharsets.UTF_8)) {
				p.store(w, "Алмазный челлендж: состояние");
			}
		} catch (IOException e) {
			Util.LOGGER.warn("[watcher] не удалось сохранить челлендж: {}", e.toString());
		}
	}

	static void reset() {
		phase = Phase.NONE;
		barUp = false;
		asked = false;
	}

	// ====== Снаряжение ======

	private static String ench(String... pairs) {
		StringBuilder b = new StringBuilder("[enchantments={");
		for (int k = 0; k < pairs.length; k += 2) {
			if (k > 0) {
				b.append(',');
			}
			b.append("\"minecraft:").append(pairs[k]).append("\":").append(pairs[k + 1]);
		}
		return b.append("}]").toString();
	}

	/** Выдать полностью зачарованную алмазную броню, меч и кирку (меч и кирка в хотбар, броня надета). */
	static void giveGear(ServerPlayer p) {
		Util.runAs(p, "item replace entity @s armor.head with minecraft:diamond_helmet"
				+ ench("protection", "4", "unbreaking", "3", "mending", "1", "respiration", "3", "aqua_affinity", "1", "thorns", "3"));
		Util.runAs(p, "item replace entity @s armor.chest with minecraft:diamond_chestplate"
				+ ench("protection", "4", "unbreaking", "3", "mending", "1", "thorns", "3"));
		Util.runAs(p, "item replace entity @s armor.legs with minecraft:diamond_leggings"
				+ ench("protection", "4", "unbreaking", "3", "mending", "1", "swift_sneak", "3"));
		Util.runAs(p, "item replace entity @s armor.feet with minecraft:diamond_boots"
				+ ench("protection", "4", "unbreaking", "3", "mending", "1", "feather_falling", "4", "depth_strider", "3"));
		Util.runAs(p, "item replace entity @s hotbar.0 with minecraft:diamond_sword"
				+ ench("sharpness", "5", "unbreaking", "3", "mending", "1", "looting", "3", "fire_aspect", "2", "sweeping_edge", "3"));
		Util.runAs(p, "item replace entity @s hotbar.1 with minecraft:diamond_pickaxe"
				+ ench("efficiency", "5", "unbreaking", "3", "mending", "1", "fortune", "3"));
		gearGiven = true;
	}

	// ====== Вопросы и ответы ======

	static boolean waiting() {
		return phase == Phase.ASK_COUNT || phase == Phase.ASK_TIME;
	}

	private static void ask(ServerPlayer p) {
		asked = true;
		if (phase == Phase.ASK_COUNT) {
			Util.runAs(p, "title @s times 10 90 20");
			Util.runAs(p, "title @s subtitle {text:\"Напиши число в чат\",color:\"gray\"}");
			Util.runAs(p, "title @s title {text:\"Сколько алмазов добыть?\",color:\"aqua\",bold:true}");
			Util.chat(p, "§bСколько алмазов ты хочешь добыть? §7Напиши число в чат, например 64.");
		} else if (phase == Phase.ASK_TIME) {
			Util.runAs(p, "title @s times 10 90 20");
			Util.runAs(p, "title @s subtitle {text:\"Число минут, или 0 / «нет» без ограничения\",color:\"gray\"}");
			Util.runAs(p, "title @s title {text:\"За сколько минут?\",color:\"aqua\",bold:true}");
			Util.chat(p, "§bЗа сколько минут? §7Напиши число минут. Если «0» или «нет», времени ограничения не будет.");
		}
	}

	/** Выдать снаряжение и задать первый вопрос. */
	static void begin(ServerPlayer p) {
		if (!gearGiven) {
			giveGear(p);
			Util.chat(p, "§aТебе выдана полностью зачарованная алмазная броня, меч и кирка.");
		}
		phase = Phase.ASK_COUNT;
		target = 0;
		minutes = 0;
		elapsed = 0;
		clearBar(p);
		ask(p);
		save(((ServerLevel) p.level()).getServer());
	}

	static Integer number(String raw) {
		if (raw == null) {
			return null;
		}
		String s = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s,.!?]+", "");
		if (s.isEmpty() || s.length() > 7 || !s.matches("[0-9]+")) {
			return null;
		}
		return Integer.parseInt(s);
	}

	static boolean noLimit(String raw) {
		if (raw == null) {
			return false;
		}
		String s = raw.trim().toLowerCase(Locale.ROOT).replace("ё", "е");
		return s.matches("(0|нет|без|безлимит|безлимитно|бесконечно|неограниченно|-|inf|no|нет\\s*времени|без\\s*минут|без\\s*времени|без\\s*ограничени[яй])");
	}

	/**
	 * Ответ игрока на вопрос (из игрового чата или от владельца из Twitch). Возвращает текст для игрока или null, если
	 * сейчас вопроса нет или это не ответ.
	 */
	static String answer(ServerPlayer p, String text) {
		if (!waiting()) {
			return null;
		}
		if (phase == Phase.ASK_COUNT) {
			Integer n = number(text);
			if (n == null || n < 1 || n > MAX_COUNT) {
				return "Напиши число алмазов от 1 до " + MAX_COUNT + ", например 64.";
			}
			target = n;
			phase = Phase.ASK_TIME;
			asked = false;
			Util.chat(p, "§aАлмазов: §f" + n);
			ask(p);
			save(((ServerLevel) p.level()).getServer());
			return "";
		}
		if (noLimit(text)) {
			minutes = 0;
		} else {
			Integer m = number(text);
			if (m == null || m > MAX_MINUTES) {
				return "Напиши число минут, или 0 / «нет», если время не ограничено.";
			}
			minutes = m;
		}
		start(p);
		return "";
	}

	/** Начать отсчёт: 3-2-1, потом время пошло. */
	static void start(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		Util.chat(p, "§aВремя: §f" + (minutes == 0 ? "без ограничения" : minutes + " мин"));
		phase = Phase.RUNNING;
		elapsed = -60;                          // три секунды на «3-2-1» не считаются
		baseline = pickups(p);
		result = 0;
		for (int k = 0; k < 3; k++) {
			final int n = 3 - k;
			Util.later(k * 20, () -> {
				Util.runAs(p, "title @s times 0 25 5");
				Util.runAs(p, "title @s title {text:\"" + n + "\",color:\"gold\",bold:true}");
				Util.playHead(p, "minecraft:block.note_block.hat", "master", 1.0, 1.0 + 0.2 * (3 - n));
			});
		}
		Util.later(60, () -> {
			Util.runAs(p, "title @s times 0 40 10");
			Util.runAs(p, "title @s title {text:\"Копай!\",color:\"aqua\",bold:true}");
			Util.playHead(p, "minecraft:entity.ender_dragon.growl", "master", 0.6, 1.4);
		});
		barUp = false;
		update(level, p, true);
		save(level.getServer());
	}

	// ====== Подсчёт, полоса, итог ======

	static int pickups(ServerPlayer p) {
		return p.getStats().getValue(Stats.ITEM_PICKED_UP.get(Items.DIAMOND));
	}

	static int collected(ServerPlayer p) {
		return Math.max(0, pickups(p) - baseline);
	}

	static String clock(long ticks) {
		long s = Math.max(0, ticks) / 20;
		long h = s / 3600;
		long m = (s % 3600) / 60;
		return (h > 0 ? h + ":" + String.format(Locale.ROOT, "%02d", m) : String.valueOf(m)) + ":" + String.format(Locale.ROOT, "%02d", s % 60);
	}

	static long leftTicks() {
		return minutes <= 0 ? Long.MAX_VALUE : minutes * 1200L - Math.max(0, elapsed);
	}

	private static void clearBar(ServerPlayer p) {
		if (barUp) {
			Util.tryRun((ServerLevel) p.level(), Vec3.ZERO, "bossbar remove " + BAR);
			Util.tryRun((ServerLevel) p.level(), Vec3.ZERO, "bossbar remove " + TBAR);
			barUp = false;
		}
	}

	/** Раз в секунду: обновить полосу и проверить, не пора ли заканчивать. */
	private static void update(ServerLevel level, ServerPlayer p, boolean force) {
		if (phase != Phase.RUNNING) {
			return;
		}
		int c = collected(p);
		long left = leftTicks();
		if (c >= target) {
			finish(p, true, c);
			return;
		}
		if (minutes > 0 && left <= 0) {
			finish(p, false, c);
			return;
		}
		String name = "Алмазы: " + c + " из " + target;
		String tname = minutes > 0 ? "Время: осталось " + clock(left) : "Время: прошло " + clock(elapsed);
		if (!barUp) {
			Util.tryRun(level, Vec3.ZERO, "bossbar remove " + BAR);
			Util.tryRun(level, Vec3.ZERO, "bossbar remove " + TBAR);
			Util.run(level, Vec3.ZERO, "bossbar add " + BAR + " \"" + name + "\"");
			Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " style notched_10");
			Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " color blue");
			Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " max " + Math.max(1, target));
			Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " players @a");
			Util.run(level, Vec3.ZERO, "bossbar add " + TBAR + " \"" + tname + "\"");
			Util.run(level, Vec3.ZERO, "bossbar set " + TBAR + " style progress");
			Util.run(level, Vec3.ZERO, "bossbar set " + TBAR + " max " + (minutes > 0 ? minutes * 60 : 1));
			Util.run(level, Vec3.ZERO, "bossbar set " + TBAR + " players @a");
			barUp = true;
		}
		Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " name \"" + name + "\"");
		Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " value " + Math.min(target, c));
		Util.run(level, Vec3.ZERO, "bossbar set " + TBAR + " name \"" + tname + "\"");
		if (minutes > 0) {
			long sec = Math.max(0, left) / 20;
			Util.run(level, Vec3.ZERO, "bossbar set " + TBAR + " value " + sec);
			Util.run(level, Vec3.ZERO, "bossbar set " + TBAR + " color " + (sec * 3 < minutes * 60 ? (sec * 10 < minutes * 60 ? "red" : "yellow") : "green"));
		} else {
			Util.run(level, Vec3.ZERO, "bossbar set " + TBAR + " value 1");
			Util.run(level, Vec3.ZERO, "bossbar set " + TBAR + " color white");
		}
	}

	static void finish(ServerPlayer p, boolean ok, int c) {
		ServerLevel level = (ServerLevel) p.level();
		phase = Phase.DONE;
		result = ok ? 1 : 2;
		resultCollected = c;
		resultTicks = Math.max(0, elapsed);
		clearBar(p);
		if (ok) {
			Util.runAs(p, "title @s times 10 100 30");
			Util.runAs(p, "title @s subtitle {text:\"" + c + " алмазов за " + clock(elapsed) + "\",color:\"aqua\"}");
			Util.runAs(p, "title @s title {text:\"Челлендж пройден!\",color:\"gold\",bold:true}");
			Util.playHead(p, "minecraft:ui.toast.challenge_complete", "master", 1.0, 1.0);
			Vec3 at = p.position().add(0, 1, 0);
			Util.run(level, at, "particle minecraft:totem_of_undying " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z) + " 0.6 1 0.6 0.4 120 force");
			Util.chat(p, "§6Готово! §fДобыто алмазов: " + c + " за " + clock(elapsed) + ".");
		} else {
			Util.runAs(p, "title @s times 10 100 30");
			Util.runAs(p, "title @s subtitle {text:\"Добыто " + c + " из " + target + "\",color:\"gray\"}");
			Util.runAs(p, "title @s title {text:\"Время вышло\",color:\"red\",bold:true}");
			Util.playHead(p, "minecraft:entity.wither.spawn", "master", 0.6, 1.2);
			Util.chat(p, "§cВремя вышло. §fДобыто алмазов: " + c + " из " + target + ".");
		}
		Util.chat(p, "§7Новый челлендж: /challenge restart");
		save(level.getServer());
	}

	/** Остановить текущий челлендж без результата. */
	static void stop(ServerPlayer p) {
		clearBar(p);
		phase = Phase.NONE;
		asked = true;                           // не начинать заново сам
		save(((ServerLevel) p.level()).getServer());
	}

	static String status(ServerPlayer p) {
		return switch (phase) {
			case NONE -> "Челлендж не идёт. /challenge restart чтобы начать";
			case ASK_COUNT -> "Жду число алмазов в чате";
			case ASK_TIME -> "Алмазов: " + target + ". Жду число минут (0 или «нет» без ограничения)";
			case RUNNING -> "Алмазов " + collected(p) + " из " + target + ", " + (minutes > 0 ? "осталось " + clock(leftTicks()) : "прошло " + clock(elapsed));
			case DONE -> (result == 1 ? "Пройден: " : "Не пройден: ") + resultCollected + " алмазов" + (result == 1 ? " за " + clock(resultTicks) : "");
		};
	}

	/** Каждый тик для настоящего игрока. */
	static void tick(MinecraftServer server, ServerPlayer p) {
		if (!p.isAlive()) {
			return;
		}
		switch (phase) {
			case NONE -> {
				if (!asked && !gearGiven) {
					begin(p);
				}
			}
			case ASK_COUNT, ASK_TIME -> {
				if (!asked) {
					ask(p);
				}
			}
			case RUNNING -> {
				elapsed++;
				if (Util.now % 20 == 0) {
					update((ServerLevel) p.level(), p, false);
				}
				if (Util.now - lastSave > 1200) {
					lastSave = Util.now;
					save(server);
				}
			}
			default -> {
			}
		}
	}

	/** Игрок зашёл в игру: полоса создаётся заново. */
	static void onJoin(ServerPlayer p) {
		barUp = false;
		asked = false;
	}

	/** Для автотеста: прогнать тики без реального игрока. */
	static void tickFor(ServerPlayer p, int ticks) {
		for (int k = 0; k < ticks; k++) {
			if (phase == Phase.RUNNING) {
				elapsed++;
				if (k % 20 == 0) {
					update((ServerLevel) p.level(), p, false);
				}
			}
		}
		update((ServerLevel) p.level(), p, true);
	}
}
