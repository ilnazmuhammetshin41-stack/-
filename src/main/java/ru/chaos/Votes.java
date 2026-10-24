package ru.chaos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadLocalRandom;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Голосования чата Twitch. Раз в несколько минут сверху появляются три шкалы с вариантами, зрители пишут
 * «!1», «!2» или «!3» (можно просто «1»), побеждает вариант с наибольшим числом голосов. Каждый зритель
 * считается один раз, можно передумать. Если чат молчит, судьбу решает случай. Когда заполняется шкала позора,
 * запускается отдельное голосование: наказать или помиловать.
 */
final class Votes {

	private enum State { IDLE, VOTING }

	private static final String[] BAR = {"chaosmod:vote1", "chaosmod:vote2", "chaosmod:vote3"};
	private static final String[] COLORS = {"pink", "blue", "yellow"};
	private static final String TIMER = "chaosmod:votetime";

	private static final ConcurrentLinkedQueue<TwitchChat.ChatMessage> INBOX = new ConcurrentLinkedQueue<>();
	private static final Map<String, Integer> BALLOTS = new HashMap<>();

	private static TwitchChat chat;
	private static State state = State.IDLE;
	private static List<Events.Event> options = new ArrayList<>();
	private static boolean shameVote;
	private static long endsAt;
	private static long nextVoteAt;
	private static long lastUiAt;
	private static boolean uiDirty;

	/** Что сделать в конце следующего голосования (например, вернуть обычный рост игрока). */
	private static final List<Runnable> AFTER_NEXT = new ArrayList<>();

	private Votes() {}

	/** Выполнить действие, когда закончится следующее голосование (или при выключении сервера). */
	static void afterNextVote(Runnable r) {
		AFTER_NEXT.add(r);
		ChaosMod.onStop(r);
	}

	private static void runAfterNext() {
		for (Runnable r : new ArrayList<>(AFTER_NEXT)) {
			try {
				r.run();
			} catch (Exception e) {
				ChaosMod.LOGGER.warn("[chaosmod] не удалось завершить эффект: {}", e.toString());
			}
		}
		AFTER_NEXT.clear();
	}

	// ====== Подсчёт (проверяется автотестом) ======

	/** Принять голос зрителя: ник и вариант 1..n. Возвращает false, если голос не засчитан. */
	static boolean cast(String user, int option) {
		if (state != State.VOTING || option < 1 || option > options.size()) {
			return false;
		}
		BALLOTS.put(user.toLowerCase(), option);
		uiDirty = true;
		return true;
	}

	static int[] tally(int n) {
		int[] c = new int[n];
		for (int v : BALLOTS.values()) {
			if (v >= 1 && v <= n) {
				c[v - 1]++;
			}
		}
		return c;
	}

	/** Номер победителя 0..n-1 (при равенстве и пустом голосовании выбирает случай). */
	static int winner(int[] counts) {
		int best = -1;
		List<Integer> top = new ArrayList<>();
		for (int i = 0; i < counts.length; i++) {
			if (counts[i] > best) {
				best = counts[i];
				top.clear();
				top.add(i);
			} else if (counts[i] == best) {
				top.add(i);
			}
		}
		return top.get(ThreadLocalRandom.current().nextInt(top.size()));
	}

	// ====== Жизненный цикл ======

	static void register() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			try {
				startServer(server);
			} catch (Exception e) {
				ChaosMod.LOGGER.error("[chaosmod] не удалось запустить голосования", e);
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> stopServer(server));
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			try {
				tick(server);
			} catch (Exception e) {
				ChaosMod.LOGGER.warn("[chaosmod] ошибка голосования: {}", e.toString());
			}
		});
		CommandRegistrationCallback.EVENT.register((dispatcher, ctx, env) -> dispatcher.register(command()));
	}

	private static void startServer(MinecraftServer server) {
		cleanBars(server);
		state = State.IDLE;
		BALLOTS.clear();
		INBOX.clear();
		nextVoteAt = ChaosMod.now + Config.firstVoteSec * 20L;
		if (Config.enabled && System.getenv("CHAOSMOD_SELFTEST") == null) {
			startChat();
		}
	}

	private static void startChat() {
		stopChat();
		chat = new TwitchChat(Config.channel, msg -> {
			if (INBOX.size() < 2000) {
				INBOX.add(msg);
			}
		});
		chat.start();
	}

	private static void stopChat() {
		if (chat != null) {
			chat.stop();
			chat = null;
		}
	}

	private static void stopServer(MinecraftServer server) {
		stopChat();
		cleanBars(server);
		state = State.IDLE;
	}

	private static void cleanBars(MinecraftServer server) {
		ServerLevel level = server.overworld();
		for (String b : BAR) {
			ChaosMod.run(level, Vec3.ZERO, "bossbar remove " + b);
		}
		ChaosMod.run(level, Vec3.ZERO, "bossbar remove " + TIMER);
		Shame.hide(server);
	}

	private static void tick(MinecraftServer server) {
		long now = ChaosMod.now;

		// разбираем очередь сообщений чата на главном потоке
		int budget = 400;
		TwitchChat.ChatMessage m;
		while (budget-- > 0 && (m = INBOX.poll()) != null) {
			Live.show(server, m);
			int v = TwitchChat.voteOf(m.text());
			if (v > 0) {
				cast(m.user(), v);
			}
		}

		if (state == State.IDLE) {
			if (!Config.enabled || server.getPlayerList().getPlayers().isEmpty()) {
				return;
			}
			if (Shame.isFull()) {
				open(server, Events.SHAME, true);
			} else if (now >= nextVoteAt) {
				List<Events.Event> picked = Events.pick(server, 3);
				if (picked.size() >= 2) {
					open(server, picked, false);
				} else {
					nextVoteAt = now + 20 * 30;
				}
			}
			return;
		}

		// идёт голосование
		if (now >= endsAt) {
			finish(server);
		} else if (now - lastUiAt >= 10 || uiDirty) {
			updateUi(server);
		}
	}

	// ====== Голосование ======

	static void open(MinecraftServer server, List<Events.Event> choices, boolean shame) {
		if (state == State.VOTING || choices.size() < 2) {
			return;
		}
		options = new ArrayList<>(choices);
		shameVote = shame;
		BALLOTS.clear();
		state = State.VOTING;
		endsAt = ChaosMod.now + Config.voteDurationSec * 20L;
		lastUiAt = 0;

		ServerLevel level = server.overworld();
		for (int i = 0; i < options.size(); i++) {
			ChaosMod.run(level, Vec3.ZERO, "bossbar remove " + BAR[i]);
			ChaosMod.run(level, Vec3.ZERO, "bossbar add " + BAR[i] + " \"" + (i + 1) + "\"");
			ChaosMod.run(level, Vec3.ZERO, "bossbar set " + BAR[i] + " color " + COLORS[i]);
			ChaosMod.run(level, Vec3.ZERO, "bossbar set " + BAR[i] + " style notched_10");
		}
		ChaosMod.run(level, Vec3.ZERO, "bossbar remove " + TIMER);
		ChaosMod.run(level, Vec3.ZERO, "bossbar add " + TIMER + " \"Голосование\"");
		ChaosMod.run(level, Vec3.ZERO, "bossbar set " + TIMER + " max " + Config.voteDurationSec);
		ChaosMod.run(level, Vec3.ZERO, "bossbar set " + TIMER + " color white");

		String head = shame ? "ШКАЛА ПОЗОРА ПЕРЕПОЛНЕНА!" : "ГОЛОСОВАНИЕ ЧАТА!";
		String sub = shame ? "наказать или помиловать? пишите !1 или !2" : "пишите !1  !2  !3 в чат Twitch";
		Fx.title(level, "@a", Fx.rainbow(head, true), Fx.colored(sub, "yellow", false), 80);
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			Fx.soundTo(p, "minecraft:block.note_block.bell", 1, 1.2);
			p.sendSystemMessage(Component.literal("§6§l══ " + head + " §r§7(" + Config.voteDurationSec + " с, канал twitch.tv/" + Config.channel + ")"));
			for (int i = 0; i < options.size(); i++) {
				Events.Event e = options.get(i);
				p.sendSystemMessage(Component.literal("  §e!" + (i + 1) + " " + e.kind().color + "§l" + e.name() + " §r§7— " + e.desc()));
			}
		}
		updateUi(server);
	}

	private static void updateUi(MinecraftServer server) {
		lastUiAt = ChaosMod.now;
		uiDirty = false;
		ServerLevel level = server.overworld();
		int[] counts = tally(options.size());
		int total = 0;
		for (int c : counts) {
			total += c;
		}
		for (int i = 0; i < options.size(); i++) {
			Events.Event e = options.get(i);
			int pct = total == 0 ? 0 : Math.round(100f * counts[i] / total);
			String name = "[\"\"," + Fx.colored("!" + (i + 1) + " ", "yellow", true) + "," + Fx.colored(e.name(), "white", true) + ","
					+ Fx.colored("  " + counts[i] + " (" + pct + "%)", "gray", false) + "]";
			ChaosMod.run(level, Vec3.ZERO, "bossbar set " + BAR[i] + " players @a");
			ChaosMod.run(level, Vec3.ZERO, "bossbar set " + BAR[i] + " name " + name);
			ChaosMod.run(level, Vec3.ZERO, "bossbar set " + BAR[i] + " value " + pct);
		}
		long leftTicks = Math.max(0, endsAt - ChaosMod.now);
		int left = (int) Math.ceil(leftTicks / 20.0);
		ChaosMod.run(level, Vec3.ZERO, "bossbar set " + TIMER + " players @a");
		ChaosMod.run(level, Vec3.ZERO, "bossbar set " + TIMER + " value " + left);
		ChaosMod.run(level, Vec3.ZERO, "bossbar set " + TIMER + " name "
				+ Fx.colored("Голосуют: " + total + "   осталось " + left + " с", "white", false));
	}

	private static void finish(MinecraftServer server) {
		ServerLevel level = server.overworld();
		int[] counts = tally(options.size());
		int total = 0;
		for (int c : counts) {
			total += c;
		}
		boolean silent = total == 0;
		Events.Event win = options.get(winner(counts));

		cleanBars(server);
		state = State.IDLE;
		nextVoteAt = ChaosMod.now + Config.voteIntervalSec * 20L;
		runAfterNext();
		if (shameVote) {
			Shame.reset();
		}
		BALLOTS.clear();

		Fx.title(level, "@a", Fx.rainbow(win.name().toUpperCase(), true),
				Fx.colored(silent ? "чат молчит, решил случай" : "чат выбрал (" + total + " голосов)", "yellow", false), 70);
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			p.sendSystemMessage(Component.literal("§6[Чат] §fВыбрано: " + win.kind().color + "§l" + win.name()
					+ " §r§7" + (silent ? "(никто не голосовал, выбрал случай)" : "(голосов: " + total + ")")));
			Fx.soundTo(p, "minecraft:entity.player.levelup", 1, 0.8);
		}
		ChaosMod.later(60, () -> Events.run(server, win));
	}

	// ====== Команды для проверки и настройки ======

	private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> command() {
		var root = Commands.literal("chat");
		root.then(Commands.literal("status").executes(ctx -> {
			String s = "§6[Чат] §fканал §etwitch.tv/" + Config.channel + "§f, "
					+ (chat == null ? "§cне подключён" : chat.isJoined() ? "§aподключён §7(сообщений: " + chat.messageCount() + ")" : "§eподключается...")
					+ "§f. Живой чат: " + (Config.liveChat ? "§aвкл" : "§cвыкл") + "§f. Шкала позора: §c" + Shame.value() + "%§f. ";
			long sec = Math.max(0, (nextVoteAt - ChaosMod.now) / 20);
			s += state == State.VOTING ? "Идёт голосование." : "Следующее через " + (sec / 60) + ":" + String.format("%02d", sec % 60) + ".";
			final String msg = s;
			ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
			return 1;
		}));
		root.then(Commands.literal("live")
				.executes(ctx -> {
					ctx.getSource().sendSuccess(() -> Component.literal("§6[Чат] §fживой чат Twitch в игре: "
							+ (Config.liveChat ? "§aвключён" : "§cвыключен") + "§f (/chat live on|off)"), false);
					return 1;
				})
				.then(Commands.literal("on").executes(ctx -> {
					Config.liveChat = true;
					Config.save();
					ctx.getSource().sendSuccess(() -> Component.literal("§6[Чат] §fживой чат включён: сообщения зрителей будут видны в игре"), true);
					return 1;
				}))
				.then(Commands.literal("off").executes(ctx -> {
					Config.liveChat = false;
					Config.save();
					ctx.getSource().sendSuccess(() -> Component.literal("§6[Чат] §fживой чат выключен (голосования продолжают работать)"), true);
					return 1;
				})));
		root.then(Commands.literal("vote").executes(ctx -> {
			MinecraftServer server = ctx.getSource().getServer();
			open(server, Events.pick(server, 3), false);
			return 1;
		}));
		root.then(Commands.literal("shame").then(Commands.argument("n", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
			Shame.add(IntegerArgumentType.getInteger(ctx, "n"), "команда");
			return 1;
		})));
		root.then(Commands.literal("fake").then(Commands.argument("option", IntegerArgumentType.integer(1, 3))
				.then(Commands.argument("count", IntegerArgumentType.integer(1, 500)).executes(ctx -> {
					int option = IntegerArgumentType.getInteger(ctx, "option");
					int count = IntegerArgumentType.getInteger(ctx, "count");
					int ok = 0;
					for (int i = 0; i < count; i++) {
						if (cast("fake" + System.nanoTime() + "_" + i, option)) {
							ok++;
						}
					}
					final int done = ok;
					ctx.getSource().sendSuccess(() -> Component.literal("§6[Чат] §fдобавлено голосов за !" + option + ": " + done), false);
					return ok;
				}))));
		root.then(Commands.literal("event").then(Commands.argument("id", StringArgumentType.word())
				.suggests((ctx, b) -> {
					for (Events.Event e : Events.ALL) {
						b.suggest(e.id());
					}
					for (Events.Event e : Events.SHAME) {
						b.suggest(e.id());
					}
					return b.buildFuture();
				})
				.executes(ctx -> {
					Events.Event e = Events.byId(StringArgumentType.getString(ctx, "id"));
					if (e == null) {
						ctx.getSource().sendFailure(Component.literal("Нет такого события"));
						return 0;
					}
					Events.run(ctx.getSource().getServer(), e);
					return 1;
				})));
		root.then(Commands.literal("channel").then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> {
			Config.channel = Config.clean(StringArgumentType.getString(ctx, "name"));
			Config.save();
			startChat();
			ctx.getSource().sendSuccess(() -> Component.literal("§6[Чат] §fканал: twitch.tv/" + Config.channel), true);
			return 1;
		})));
		root.then(Commands.literal("off").executes(ctx -> {
			Config.enabled = false;
			Config.save();
			stopChat();
			ctx.getSource().sendSuccess(() -> Component.literal("§6[Чат] §fголосования выключены (/chat on включит)"), true);
			return 1;
		}));
		root.then(Commands.literal("on").executes(ctx -> {
			Config.enabled = true;
			Config.save();
			startChat();
			nextVoteAt = ChaosMod.now + Config.firstVoteSec * 20L;
			ctx.getSource().sendSuccess(() -> Component.literal("§6[Чат] §fголосования включены"), true);
			return 1;
		}));
		return root;
	}
}
