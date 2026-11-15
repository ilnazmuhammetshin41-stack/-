package ru.watcher;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.mojang.brigadier.CommandDispatcher;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Автотест для сборки (GitHub Actions): при WATCHER_SELFTEST=1 сервер после старта проверяет ресурсы, чат Twitch (команды только
 * от владельца) и Татарочку на ненастоящем игроке: настроение, голоса зрителей, табличку, задания, шансы отказа, погоню, команды.
 * Любая команда, которую Minecraft отверг, считается ошибкой.
 */
final class Selftest {

	private static int total;
	private static int fails;
	private static MinecraftServer server;

	private Selftest() {}

	static boolean enabled() {
		return System.getenv("WATCHER_SELFTEST") != null;
	}

	private static int realWait = -1;
	private static Runnable realTask = null;

	/** Выполнить через n настоящих тиков сервера (Util.now в тесте крутится вручную, поэтому на него полагаться нельзя). */
	static void afterRealTicks(int n, Runnable r) {
		realWait = n;
		realTask = r;
	}

	static void register() {
		if (!enabled()) {
			return;
		}
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(sv -> {
			if (realTask != null && --realWait <= 0) {
				Runnable r = realTask;
				realTask = null;
				try {
					r.run();
				} catch (Throwable t) {
					Util.LOGGER.error("SELFTEST CRASH", t);
					fails++;
					finish();
				}
			}
		});
		ServerLifecycleEvents.SERVER_STARTED.register(s -> {
			server = s;
			try {
				start(s);
			} catch (Throwable t) {
				Util.LOGGER.error("SELFTEST CRASH", t);
				fails++;
				finish();
			}
		});
	}

	private static void check(String name, boolean ok) {
		total++;
		if (!ok) {
			fails++;
			Util.LOGGER.error("SELFTEST FAIL: {}", name);
		}
	}

	private static void finish() {
		int cmdFails = Util.failures;
		total++;
		if (cmdFails > 0) {
			fails++;
			Util.LOGGER.error("SELFTEST FAIL: команд мода не сработало: {}", cmdFails);
		}
		Util.LOGGER.info("SELFTEST DONE total={} failures={}", total, fails);
		server.halt(false);
	}

	private static boolean exists(String path) {
		return Selftest.class.getResource(path) != null;
	}

	private static String resource(String path) {
		try (InputStream in = Selftest.class.getResourceAsStream(path)) {
			return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (Exception e) {
			return null;
		}
	}

	private static void start(MinecraftServer s) {
		ServerLevel level = s.overworld();
		check("скин Татарочки", exists("/assets/thewatcher/textures/entity/tatarochka.png"));
		check("окно заданий есть", exists("/data/thewatcher/dialog/companion.json"));
		String sounds = resource("/assets/thewatcher/sounds.json");
		for (String nm : new String[] {"hello", "angry1", "angry2", "angry3", "angry4", "angry5", "angry6", "angry7", "agree1", "agree2", "agree3",
				"refuse18a", "refuse18b", "accept18", "hitend"}) {
			check("голос " + nm, exists("/assets/thewatcher/sounds/tat/" + nm + ".ogg") && sounds != null && sounds.contains("\"tat." + nm + "\""));
		}

		// Twitch: команды только от владельца, зрители ничего не меняют
		TwitchChat.ChatMessage own = TwitchChat.parse(":ilnazj!ilnazj@ilnazj.tmi.twitch.tv PRIVMSG #rus_landiya :!имя Алия");
		TwitchChat.ChatMessage other = TwitchChat.parse(":viewer!viewer@viewer.tmi.twitch.tv PRIVMSG #rus_landiya :!имя Алия");
		TwitchChat.ChatMessage plain = TwitchChat.parse(":ilnazj!ilnazj@ilnazj.tmi.twitch.tv PRIVMSG #rus_landiya :привет");
		check("разбор сообщения владельца", own != null && own.user().equals("ilnazj"));
		check("команда принимается только от владельца", own != null && Watcher.accepts(own) && other != null && !Watcher.accepts(other)
				&& plain != null && !Watcher.accepts(plain));
		CommandDispatcher<CommandSourceStack> d = s.getCommands().getDispatcher();
		check("команда /wt есть", d.getRoot().getChild("wt") != null);
		check("/wt стой разбирается", !d.parse("wt стой", s.createCommandSourceStack()).getReader().canRead());

		FakePlayer fp = FakePlayer.get(level);
		fp.setPos(0.5, 100, 0.5);

		// настроение и голоса зрителей
		Mood.set(0);
		Mood.vote("a1", "+"); Mood.vote("a2", "плюс"); Mood.vote("a3", "Добрая!");
		check("каждый плюс даёт ровно 1", Mood.mood == 3);
		check("доброта в процентах", Mood.pct() == 50 || Mood.pct() == 51);
		Util.now += 40;
		Mood.vote("a1", "-"); Mood.vote("b1", "минус"); Mood.vote("b2", "злая");
		check("каждый минус отнимает 1", Mood.mood == 0);
		check("лишний текст не голос", !Mood.vote("a1", "привет") && !Mood.vote("a1", "+1 бонус"));
		Util.now += 40;
		Mood.vote("spam", "+"); Mood.vote("spam", "+"); Mood.vote("spam", "+");
		check("один зритель не чаще раза в полсекунды", Mood.mood == 1);
		check("табличка: команды, топ, добрый, злой", Mood.boardLines().length == 10 && Mood.boardLines()[0].contains("+")
				&& String.join("|", Mood.boardLines()).contains("Добрый") && String.join("|", Mood.boardLines()).contains("Злой"));
		Mood.newStream();
		check("новый стрим обнуляет зрителей", Mood.top().isEmpty() && Mood.mood == 1);
		Mood.set(5000);
		check("настроение не больше 1000", Mood.mood == 1000 && Mood.pct() == 100);
		Mood.set(-5000);
		check("настроение не меньше -1000", Mood.mood == -1000 && Mood.pct() == 0);
		check("метка настроения", Mood.label().equals("в ярости"));
		Mood.setPct(0);
		check("шанс отказа злой больше, чем доброй", Companion.refuseChance() > 0.3 && Companion.refuseChance() < 0.4);
		Mood.setPct(100);
		check("шанс отказа доброй мал, но есть", Companion.refuseChance() > 0.02 && Companion.refuseChance() < 0.05);
		Mood.setPct(30);
		check("шанс отказа при 30% около 20%", Companion.refuseChance() > 0.15 && Companion.refuseChance() < 0.25);
		check("шанс отказа на 18+ при 30% около 33%", Companion.adultRefuseChance() > 0.28 && Companion.adultRefuseChance() < 0.4);
		check("имя очищается от опасных знаков", Mood.cleanName("  Алия \"{}\\ $§ ").equals("Алия") && Mood.cleanName("").equals(Mood.DEFAULT_NAME)
				&& Mood.cleanName("а".repeat(60)).length() == 24);

		// команды владельца (по-русски)
		Control.execute(s, fp, "тат");
		check("Татарочка вызвана", Mood.spawned && Mood.companionId != null);
		check("мозг-ходок вызван", Companion.brainId != null);
		Control.execute(s, fp, "имя Алия");
		check("имя изменено (по-русски)", Mood.name.equals("Алия"));
		Control.execute(s, fp, "настроение 70");
		check("настроение 70%", Mood.pct() == 70);
		Control.execute(s, fp, "настроение -20");
		check("настроение -20 процентных пунктов", Mood.pct() == 50);
		Companion.forceRoll = 0.99;                       // бросок «согласилась»
		Control.execute(s, fp, "защищай");
		check("задание защищай принято", Companion.task == Companion.Task.PROTECT);
		Control.execute(s, fp, "стой");
		check("задание стой принято", Companion.task == Companion.Task.STAY);
		Companion.forceRoll = 0.0;                        // бросок «отказалась»
		Control.execute(s, fp, "иди");
		check("«иди» всегда выполняется", Companion.task == Companion.Task.NONE);
		Control.execute(s, fp, "готовь");
		check("отказ от задания", Companion.task == Companion.Task.NONE);
		Companion.forceRoll = 0.99;
		Companion.food = 0;
		Control.execute(s, fp, "готовь");
		check("без еды готовить нельзя", Companion.task == Companion.Task.NONE);
		Companion.food = 2;
		Control.execute(s, fp, "готовь");
		check("с едой готовит", Companion.task == Companion.Task.COOK);
		Control.execute(s, fp, "иди");
		Control.execute(s, fp, "свети");
		check("свети включается", Companion.light);
		Control.execute(s, fp, "не-свети");
		check("не-свети выключается", !Companion.light);
		Companion.forceRoll = 0.0;
		Control.execute(s, fp, "18 вкл");
		check("на 18+ может отказать", !Mood.adult);
		Companion.forceRoll = 0.99;
		Control.execute(s, fp, "18 вкл");
		check("18+ включается", Mood.adult);
		Control.execute(s, fp, "18 выкл");
		check("18+ выключается", !Mood.adult);
		Companion.forceRoll = null;
		String vr = Control.execute(s, fp, "time set day");
		check("обычная команда Майнкрафта с «!»", vr != null && !vr.contains("Не знаю"));
		for (String c : new String[] {"помощь", "состояние", "статус", "имя", "настроение", "18 выкл", "стрим", "иди", "nonsense"}) {
			try {
				check("команда «" + c + "» отвечает", Control.execute(s, fp, c) != null);
			} catch (Throwable t) {
				check("команда «" + c + "» без ошибок: " + t, false);
			}
		}

		// удар и погоня
		Mood.setPct(50);
		Companion.task = Companion.Task.NONE;
		Mood.hit(fp);
		check("удар злит её", Mood.pct() < 50);
		Mood.hit(fp);
		check("после второго удара она гонится", Companion.chasing);
		fp.setHealth(5.0F);
		Util.now++;
		Mood.tick(s, fp);
		check("погоня заканчивается на трёх сердцах", !Companion.chasing);
		fp.setHealth(20.0F);
		Util.now = (Util.now / 10 + 1) * 10;
		Mood.tick(s, fp);
		Control.execute(s, fp, "имя Татарочка");
		check("ПКМ с факелами отдаёт их", Companion.interact(fp, new net.minecraft.world.item.ItemStack(Items.TORCH, 5)) && Companion.torches >= 5);

		Util.LOGGER.info("SELFTEST: основные проверки выполнены, ошибок команд {}", Util.failures);
		Util.later(300, () -> {
			if (System.getenv("WATCHER_TWITCH_TEST") != null) {
				try {
					TwitchChat chat = new TwitchChat(Config.channel, m -> { });
					chat.start();
					boolean ok = chat.awaitReady(25);
					chat.stop();
					Util.LOGGER.info("TWITCH LIVE {} канал #{}", ok ? "OK" : "FAILED", Config.channel);
				} catch (Exception e) {
					Util.LOGGER.info("TWITCH LIVE FAILED {}", e.toString());
				}
			}
			finish();
		});
	}
}
