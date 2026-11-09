package ru.watcher;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Читает чат Twitch без токенов (анонимный вход justinfanNNN, только чтение) через websocket-IRC.
 * Сам отвечает на PING, переподключается при обрыве. Все сообщения отдаёт в sink из своего потока,
 * поэтому sink должен быть потокобезопасным (в моде это очередь, которую разбирает главный поток сервера).
 * Отправитель берётся из префикса строки, который выставляет сам Twitch, подделать его в чате нельзя.
 */
final class TwitchChat implements WebSocket.Listener {

	static final String URL = "wss://irc-ws.chat.twitch.tv:443";

	/**
	 * user: логин (маленькими буквами); display: отображаемое имя; color: цвет ника 0xRRGGBB или -1;
	 * rewardId: id награды за баллы канала, если сообщение пришло вместе с покупкой (иначе пустая строка).
	 */
	record ChatMessage(String user, String display, int color, String text, String rewardId) {}

	/** Писать служебные строки Twitch (не обычные сообщения) в config/thewatcher_twitch_raw.log, чтобы разбирать покупки. */
	static volatile boolean rawLog = false;
	private static final Object RAW_LOCK = new Object();

	private static final Pattern PRIVMSG = Pattern.compile("^(?:@(\\S+) )?:([^!\\s]+)![^ ]+ PRIVMSG #\\S+ :(.*)$");

	private final String channel;
	private final Consumer<ChatMessage> sink;
	private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
		Thread t = new Thread(r, "watcher-twitch");
		t.setDaemon(true);
		return t;
	});
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	private final StringBuilder partial = new StringBuilder();
	private final CountDownLatch ready = new CountDownLatch(1);

	private final AtomicBoolean reconnecting = new AtomicBoolean(false);
	private volatile WebSocket socket;
	private volatile boolean running;
	private volatile boolean joined;
	private volatile int failures;
	private volatile long messages;

	TwitchChat(String channel, Consumer<ChatMessage> sink) {
		this.channel = channel;
		this.sink = sink;
	}

	// ====== Разбор строк (проверяется автотестом) ======

	/** Строка IRC -> сообщение зрителя, либо null, если это не сообщение чата. */
	static ChatMessage parse(String line) {
		if (line == null) {
			return null;
		}
		Matcher m = PRIVMSG.matcher(line.trim());
		if (!m.matches()) {
			return null;
		}
		String tags = m.group(1) == null ? "" : m.group(1);
		String user = m.group(2);
		String display = unescape(tag(tags, "display-name"));
		int color = -1;
		String c = tag(tags, "color");
		if (c.length() == 7 && c.charAt(0) == '#') {
			try {
				color = Integer.parseInt(c.substring(1), 16);
			} catch (NumberFormatException ignored) {
				color = -1;
			}
		}
		return new ChatMessage(user, display.isBlank() ? user : display, color, m.group(3), tag(tags, "custom-reward-id"));
	}

	private static String tag(String tags, String key) {
		for (String part : tags.split(";")) {
			int eq = part.indexOf('=');
			if (eq > 0 && part.substring(0, eq).equals(key)) {
				return part.substring(eq + 1);
			}
		}
		return "";
	}

	private static String unescape(String v) {
		return v.replace("\\s", " ").replace("\\:", ";").replace("\\\\", "\\");
	}

	// ====== Подключение ======

	void start() {
		running = true;
		connect();
	}

	void stop() {
		running = false;
		WebSocket ws = socket;
		if (ws != null) {
			try {
				ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
			} catch (Exception ignored) {
				// сервер всё равно выключается
			}
		}
		scheduler.shutdownNow();
	}

	boolean isJoined() {
		return joined;
	}

	long messageCount() {
		return messages;
	}

	boolean awaitReady(long seconds) throws InterruptedException {
		return ready.await(seconds, TimeUnit.SECONDS);
	}

	private void connect() {
		if (!running) {
			return;
		}
		reconnecting.set(false);
		http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10)).buildAsync(URI.create(URL), this)
				.whenComplete((ws, err) -> {
					if (err != null) {
						onFailure("не удалось подключиться: " + err.getMessage());
					}
				});
	}

	private void onFailure(String why) {
		joined = false;
		if (!running || !reconnecting.compareAndSet(false, true)) {
			return;
		}
		int n = ++failures;
		long delay = Math.min(60, 1L << Math.min(n, 6));
		if (n == 1 || n % 10 == 0) {
			Util.LOGGER.warn("[watcher] чат Twitch: {} (попытка {}, повтор через {} с)", why, n, delay);
		}
		try {
			scheduler.schedule(this::connect, delay, TimeUnit.SECONDS);
		} catch (Exception ignored) {
			// планировщик уже остановлен
		}
	}

	@Override
	public void onOpen(WebSocket ws) {
		socket = ws;
		ws.sendText("CAP REQ :twitch.tv/tags twitch.tv/commands\r\n", true);
		ws.sendText("PASS SCHMOOPIIE\r\n", true);
		ws.sendText("NICK justinfan" + (10000 + ThreadLocalRandom.current().nextInt(80000)) + "\r\n", true);
		ws.sendText("JOIN #" + channel + "\r\n", true);
		ws.request(1);
	}

	@Override
	public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
		try {
			partial.append(data);
			if (last) {
				String all = partial.toString();
				partial.setLength(0);
				for (String line : all.split("\r?\n")) {
					handle(ws, line);
				}
			}
		} catch (Exception e) {
			Util.LOGGER.warn("[watcher] ошибка разбора строки чата: {}", e.toString());
		}
		ws.request(1);
		return null;
	}

	private void handle(WebSocket ws, String line) {
		if (line.isEmpty()) {
			return;
		}
		if (line.startsWith("PING")) {
			ws.sendText("PONG :tmi.twitch.tv\r\n", true);
			return;
		}
		if (line.contains(" 001 ")) {
			failures = 0;
			return;
		}
		if (line.contains(" JOIN #" + channel)) {
			joined = true;
			failures = 0;
			ready.countDown();
			Util.LOGGER.info("[watcher] чат Twitch подключён: #{}", channel);
			return;
		}
		if (line.contains("RECONNECT")) {
			ws.sendClose(WebSocket.NORMAL_CLOSURE, "reconnect");
			return;
		}
		ChatMessage m = parse(line);
		if (m == null || !m.rewardId().isEmpty()) {
			raw(line);
		}
		if (m != null) {
			messages++;
			sink.accept(m);
		}
	}

	/** Записать строку в журнал (не больше ~1 МБ). */
	static void raw(String line) {
		if (!rawLog || line.startsWith("PING") || line.startsWith("PONG") || line.contains(" PONG ")) {
			return;
		}
		synchronized (RAW_LOCK) {
			try {
				java.nio.file.Path f = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("thewatcher_twitch_raw.log");
				if (java.nio.file.Files.exists(f) && java.nio.file.Files.size(f) > 1_000_000) {
					return;
				}
				java.nio.file.Files.writeString(f, java.time.LocalDateTime.now().withNano(0) + " " + line + "\n",
						java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
			} catch (Exception ignored) {
				// журнал не обязателен
			}
		}
	}

	@Override
	public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
		onFailure("соединение закрыто (" + statusCode + ")");
		return null;
	}

	@Override
	public void onError(WebSocket ws, Throwable error) {
		onFailure("ошибка соединения: " + error.getMessage());
	}
}
