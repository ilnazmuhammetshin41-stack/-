package ru.watcher;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Реплики и звуки: звук из мода + титры в чате как «<ник> текст» (ники ровно как заданы). */
final class Voice {

	static final String PUGALO = "Пугало";
	static final String LUNA = "1lUUUNA";
	static final String PROHOR = "shipovnik";
	static final String STEPAN = "loxbster";
	static final String IGNAT = "madjkl";

	private Voice() {}

	static String color(String nick) {
		return switch (nick) {
			case PUGALO -> "§4";
			case LUNA -> "§d";
			case PROHOR -> "§6";
			case STEPAN -> "§b";
			case IGNAT -> "§a";
			case "Жнец" -> "§8";
			default -> "§7";
		};
	}

	/** Титр в чате: <ник> текст. */
	static void subtitle(ServerPlayer p, String nick, String text) {
		Util.chat(p, color(nick) + "<" + nick + "> §f" + text);
	}

	/** Сказать реплику из таблицы голосом и написать в чат. Возвращает длительность в тиках. */
	static int say(ServerPlayer p, String id, Vec3 at) {
		Lines.Line l = Lines.get(id);
		if (l == null) {
			Util.LOGGER.warn("[watcher] нет реплики {}", id);
			Util.failures++;
			return 0;
		}
		Util.play(p, "thewatcher:voice." + id.toLowerCase(), "voice", at == null ? p.position() : at, 1.0, 1.0);
		if (l.subtitle() && !l.nick().isEmpty()) {
			subtitle(p, l.nick(), l.text());
		}
		return l.ticks();
	}

	static int say(ServerPlayer p, String id) {
		return say(p, id, null);
	}

	/**
	 * Реплика главы: если есть запись в Lines, звучит голос и титр; если записи ещё нет, только титр из Script1.
	 * Возвращает длительность в тиках.
	 */
	static int line(ServerPlayer p, String id) {
		if (Lines.ALL.containsKey(id)) {
			return say(p, id);
		}
		Script1.L l = Script1.ALL.get(id);
		if (l == null) {
			Util.LOGGER.warn("[watcher] нет реплики {}", id);
			return 0;
		}
		subtitle(p, l.nick(), l.text());
		return Script1.ticks(l.text());
	}

	/** Цепочка реплик: каждая после предыдущей (с паузой gap). Вернёт момент, когда закончится последняя. */
	static int lines(ServerPlayer p, int start, int gap, String... ids) {
		int t = start;
		for (String id : ids) {
			final String fid = id;
			Util.later(t, () -> line(p, fid));
			t += duration(id) + gap;
		}
		return t;
	}

	/** Сколько тиков займёт цепочка реплик (ничего не запускает). */
	static int span(int gap, String... ids) {
		int t = 0;
		for (String id : ids) {
			t += duration(id) + gap;
		}
		return t;
	}

	static int duration(String id) {
		Lines.Line l = Lines.ALL.get(id);
		if (l != null) {
			return l.ticks();
		}
		Script1.L s = Script1.ALL.get(id);
		return s == null ? 40 : Script1.ticks(s.text());
	}

	/** Звук-эффект (крик, рык, дыхание...) в голове игрока. */
	static void fx(ServerPlayer p, String name, double vol, double pitch) {
		Util.playHead(p, "thewatcher:fx." + name, "master", vol, pitch);
	}

	/** Звук-эффект из точки (с направлением). */
	static void fxAt(ServerPlayer p, String name, Vec3 at, double vol, double pitch) {
		Util.play(p, "thewatcher:fx." + name, "master", at, vol, pitch);
	}

	static int fxTicks(String name) {
		Integer t = Lines.FX.get(name);
		return t == null ? 60 : t;
	}
}
