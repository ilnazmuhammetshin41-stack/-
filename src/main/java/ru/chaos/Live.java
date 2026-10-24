package ru.chaos;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.MinecraftServer;

/**
 * Живой чат: сообщения зрителей Twitch повторяются в чате Minecraft с их ником, цветом ника и текстом.
 * Включается и выключается командой /chat live on|off. Слишком частые сообщения отбрасываются,
 * чтобы чат игры оставался читаемым.
 */
final class Live {

	/** Сколько сообщений в секунду показываем максимум. */
	static final int MAX_PER_SECOND = 6;
	/** Самое длинное показываемое сообщение. */
	static final int MAX_LENGTH = 200;

	/** Цвета по умолчанию (как у Twitch), если зритель свой цвет не выбрал. */
	private static final int[] DEFAULTS = {
			0xFF0000, 0x0000FF, 0x008000, 0xB22222, 0xFF7F50, 0x9ACD32, 0xFF4500, 0x2E8B57,
			0xDAA520, 0xD2691E, 0x5F9EA0, 0x1E90FF, 0xFF69B4, 0x8A2BE2, 0x00FF7F
	};

	private static long windowStart;
	private static int shownInWindow;

	private Live() {}

	/** Убрать управляющие символы и обрезать слишком длинный текст. */
	static String clean(String text) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c >= ' ' && c != 0x7F && c != '§') {
				sb.append(c);
			}
		}
		String s = sb.toString().trim();
		return s.length() > MAX_LENGTH ? s.substring(0, MAX_LENGTH) + "…" : s;
	}

	/** Цвет ника: свой у зрителя или стабильный по нику; слишком тёмные цвета осветляются, чтобы читались в игре. */
	static int nickColor(TwitchChat.ChatMessage m) {
		int rgb = m.color() >= 0 ? m.color() : DEFAULTS[Math.floorMod(m.user().hashCode(), DEFAULTS.length)];
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		double lum = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0;
		if (lum < 0.4) {
			double mix = 0.5;
			r = (int) (r + (255 - r) * mix);
			g = (int) (g + (255 - g) * mix);
			b = (int) (b + (255 - b) * mix);
		}
		return (r << 16) | (g << 8) | b;
	}

	/** Собрать строку чата: «[Twitch] Ник: сообщение» с цветным ником. */
	static Component format(TwitchChat.ChatMessage m) {
		MutableComponent line = Component.literal("[Twitch] ").withStyle(ChatFormatting.DARK_PURPLE);
		line.append(Component.literal(m.display()).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(nickColor(m))).withBold(true)));
		line.append(Component.literal(": ").withStyle(ChatFormatting.GRAY));
		line.append(Component.literal(clean(m.text())).withStyle(ChatFormatting.WHITE));
		return line;
	}

	/** Показать сообщение всем игрокам (вызывается на главном потоке сервера). */
	static void show(MinecraftServer server, TwitchChat.ChatMessage m) {
		if (!Config.liveChat) {
			return;
		}
		if (Config.liveHideVotes && TwitchChat.voteOf(m.text()) > 0) {
			return;
		}
		if (clean(m.text()).isEmpty()) {
			return;
		}
		long now = System.currentTimeMillis();
		if (now - windowStart >= 1000) {
			windowStart = now;
			shownInWindow = 0;
		}
		if (shownInWindow >= MAX_PER_SECOND) {
			return;
		}
		shownInWindow++;
		server.getPlayerList().broadcastSystemMessage(format(m), false);
	}
}
