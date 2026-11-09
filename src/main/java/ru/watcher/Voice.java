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
