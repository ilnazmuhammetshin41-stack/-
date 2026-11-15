package ru.watcher;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Татарочка: спутница игрока. Имя меняет только владелец, настроение (0 злая ... 100 добрая) двигают зрители через
 * «+» и «-» в чате, а также удары, подарки и задания. Наверху шкала настроения, справа табличка с командами для зрителей.
 */
final class Mood {

	static final String BAR = "thewatcher:mood";
	static final String SIDE = "wt_side";
	static final String TAG = "wt_tat";
	static final String DEFAULT_NAME = "Татарочка";

	static String name = DEFAULT_NAME;
	static double mood = 50;
	static boolean adult = false;
	static boolean spawned = false;

	private static boolean barUp = false;
	private static boolean dirty = true;
	private static long lastSave = 0;
	private static int votesThisSecond = 0;
	private static long secondStart = 0;
	private static String[] sideLines = new String[0];

	/** Сколько настроения даёт один голос зрителя, и сколько голосов в секунду учитывается всего. */
	static final double VOTE = 0.6;
	static final int MAX_VOTES_PER_SECOND = 8;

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
			mood = clamp(Double.parseDouble(p.getProperty("mood", "50")));
		} catch (NumberFormatException e) {
			mood = 50;
		}
		adult = Boolean.parseBoolean(p.getProperty("adult", "false"));
		spawned = Boolean.parseBoolean(p.getProperty("spawned", "false"));
		barUp = false;
		dirty = true;
	}

	static void save(MinecraftServer s) {
		Properties p = new Properties();
		p.setProperty("name", name);
		p.setProperty("mood", String.valueOf(mood));
		p.setProperty("adult", String.valueOf(adult));
		p.setProperty("spawned", String.valueOf(spawned));
		try {
			Path f = file(s);
			Files.createDirectories(f.getParent());
			try (Writer w = Files.newBufferedWriter(f, StandardCharsets.UTF_8)) {
				p.store(w, "Татарочка: имя, настроение (0 злая, 100 добрая), 18+");
			}
		} catch (IOException e) {
			Util.LOGGER.warn("[watcher] не удалось сохранить Татарочку: {}", e.toString());
		}
	}

	static void reset() {
		barUp = false;
		dirty = true;
	}

	static double clamp(double v) {
		return Math.max(0, Math.min(100, v));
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

	static String label() {
		if (mood < 12) {
			return "в ярости";
		}
		if (mood < 35) {
			return "злая";
		}
		if (mood < 65) {
			return "обычная";
		}
		if (mood < 88) {
			return "добрая";
		}
		return "обожает тебя";
	}

	static String barColor() {
		return mood < 35 ? "red" : mood < 65 ? "yellow" : "green";
	}

	/** Изменить настроение на delta. */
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

	/**
	 * Голос зрителя: «+»/«плюс»/«добрая» делает её добрее, «-»/«минус»/«злая» злее. Возвращает true, если это был голос.
	 * Голоса считаются без ограничений на человека, но не больше MAX_VOTES_PER_SECOND в секунду.
	 */
	static boolean vote(String text) {
		Boolean v = parseVote(text);
		if (v == null) {
			return false;
		}
		if (Util.now - secondStart >= 20) {
			secondStart = Util.now;
			votesThisSecond = 0;
		}
		if (votesThisSecond < MAX_VOTES_PER_SECOND) {
			votesThisSecond++;
			add(v ? VOTE : -VOTE);
		}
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

	// ====== Появление и имя ======

	static Entity find(ServerLevel level) {
		for (Entity e : level.getEntitiesOfClass(Entity.class, new net.minecraft.world.phys.AABB(-30000000, -64, -30000000, 30000000, 400, 30000000),
				x -> x.entityTags().contains(TAG))) {
			return e;
		}
		return null;
	}

	/** Появиться рядом с игроком (старая Татарочка исчезает). */
	static void spawn(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		Util.tryRun(level, p.position(), "kill @e[tag=" + TAG + "]");
		Vec3 look = p.getLookAngle();
		double len = Math.max(0.01, Math.hypot(look.x, look.z));
		Vec3 at = p.position().add(look.x / len * 2.2, 0, look.z / len * 2.2);
		Actors.companion(level, at, name, Actors.yawTo(at, p.position()));
		spawned = true;
		dirty = true;
		save(level.getServer());
	}

	static void rename(ServerLevel level, String raw) {
		name = cleanName(raw);
		Util.tryRun(level, Vec3.ZERO, "data merge entity @e[tag=" + TAG + ",limit=1] {CustomName:\"" + Util.esc(name) + "\"}");
		dirty = true;
		save(level.getServer());
	}

	/** Игрок ударил её: она сердится (и один раз за 10 секунд ворчит). */
	private static long lastHit = 0;

	static void hit(ServerPlayer p) {
		add(-8);
		if (Util.now - lastHit > 200) {
			lastHit = Util.now;
			Util.chat(p, "§c<" + name + "> §fЭй! Ты что делаешь?");
			Util.playHead(p, "minecraft:entity.villager.no", "master", 1.0, 1.3);
		}
	}

	// ====== Шкала и табличка ======

	private static String moodText() {
		return name + ": " + label() + "  (" + (int) Math.round(mood) + " из 100)";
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
		sideLines = new String[0];
	}

	private static void sideBoard(ServerLevel level) {
		String[] lines = {"§6Зрители, пишите в чат:", "§a+  §7добрее", "§c-  §7злее", " ", "§7Настроение: §f" + (int) Math.round(mood),
				adult ? "§d18+ §7вкл" : "§818+ выкл"};
		boolean same = lines.length == sideLines.length;
		for (int i = 0; same && i < lines.length; i++) {
			same = lines[i].equals(sideLines[i]);
		}
		if (same) {
			return;
		}
		Vec3 at = Vec3.ZERO;
		Util.tryRun(level, at, "scoreboard objectives remove " + SIDE);
		Util.run(level, at, "scoreboard objectives add " + SIDE + " dummy {text:\"" + Util.esc(name) + "\",color:\"gold\",bold:true}");
		for (int i = 0; i < lines.length; i++) {
			String entry = lines[i] + "§" + Integer.toHexString(i);          // уникальный хвост, чтобы одинаковые строки не склеились
			Util.run(level, at, "scoreboard players set " + entry + " " + SIDE + " " + (lines.length - i));
		}
		Util.run(level, at, "scoreboard objectives setdisplay sidebar " + SIDE);
		sideLines = lines;
	}

	/** Каждый тик для настоящего игрока. */
	static void tick(MinecraftServer server, ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		if (Util.now % 600 == 0 && mood != 50) {
			mood += mood > 50 ? -0.5 : 0.5;                 // настроение медленно тянется к середине
			dirty = true;
		}
		if (Util.now % 10 == 0 && dirty) {
			dirty = false;
			ensureBar(level);
			Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " name \"" + Util.esc(moodText()) + "\"");
			Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " value " + (int) Math.round(mood));
			Util.run(level, Vec3.ZERO, "bossbar set " + BAR + " color " + barColor());
			sideBoard(level);
		}
		if (Util.now - lastSave > 1200) {
			lastSave = Util.now;
			save(server);
		}
	}

	static UUID idOf(Entity e) {
		return e.getUUID();
	}
}
