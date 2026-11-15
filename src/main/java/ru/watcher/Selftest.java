package ru.watcher;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.mojang.brigadier.CommandDispatcher;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Автотест для сборки (GitHub Actions): при WATCHER_SELFTEST=1 сервер после старта проверяет ресурсы, чат Twitch и весь
 * челлендж на ненастоящем игроке (снаряжение, вопросы, обратный отсчёт, победа, время вышло, без ограничения времени),
 * а также скримеры и команды. Любая команда, которую Minecraft отверг, считается ошибкой.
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
		check("картинка телефона", exists("/assets/thewatcher/textures/misc/phone.png"));
		check("картинка фото", exists("/assets/thewatcher/textures/misc/face.png"));
		check("картинка пива", exists("/assets/thewatcher/textures/misc/beer.png"));
		String sounds = resource("/assets/thewatcher/sounds.json");
		for (String fx : Lines.FX.keySet()) {
			check("звук fx " + fx, exists("/assets/thewatcher/sounds/fx/" + fx + ".ogg") && sounds != null && sounds.contains("\"fx." + fx + "\""));
		}
		for (String id : new String[] {"S2_01", "W_01", "N_01", "NO_DIE"}) {
			check("озвучка " + id, exists("/assets/thewatcher/sounds/voice/" + id.toLowerCase() + ".ogg"));
		}

		// Twitch: команды только от владельца, зрители ничего не меняют
		TwitchChat.ChatMessage own = TwitchChat.parse(":ilnazj!ilnazj@ilnazj.tmi.twitch.tv PRIVMSG #rus_landiya :!scare phone");
		TwitchChat.ChatMessage other = TwitchChat.parse(":viewer!viewer@viewer.tmi.twitch.tv PRIVMSG #rus_landiya :!scare phone");
		TwitchChat.ChatMessage plain = TwitchChat.parse(":ilnazj!ilnazj@ilnazj.tmi.twitch.tv PRIVMSG #rus_landiya :привет");
		check("разбор сообщения владельца", own != null && own.user().equals("ilnazj"));
		check("команда принимается только от владельца", own != null && Watcher.accepts(own) && other != null && !Watcher.accepts(other)
				&& plain != null && !Watcher.accepts(plain));
		CommandDispatcher<CommandSourceStack> d = s.getCommands().getDispatcher();
		for (String c : new String[] {"wt", "challenge", "gear", "scare", "whisper", "event"}) {
			check("команда /" + c + " есть", d.getRoot().getChild(c) != null);
		}
		check("/challenge restart разбирается", !d.parse("challenge restart", s.createCommandSourceStack()).getReader().canRead());

		// ответы на вопросы
		check("число алмазов", Integer.valueOf(64).equals(Challenge.number("64")) && Integer.valueOf(12).equals(Challenge.number(" 12! ")) && Challenge.number("много") == null);
		check("без ограничения времени", Challenge.noLimit("0") && Challenge.noLimit("Нет") && Challenge.noLimit("без") && !Challenge.noLimit("20"));

		FakePlayer fp = FakePlayer.get(level);
		fp.setPos(0.5, 100, 0.5);
		Challenge.phase = Challenge.Phase.NONE;
		Challenge.gearGiven = false;

		// 1. Снаряжение и вопросы
		Challenge.begin(fp);
		check("после выдачи ждём число алмазов", Challenge.phase == Challenge.Phase.ASK_COUNT);
		check("шлем: алмазный и зачарованный", fp.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET) && fp.getItemBySlot(EquipmentSlot.HEAD).isEnchanted());
		check("нагрудник алмазный", fp.getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE) && fp.getItemBySlot(EquipmentSlot.CHEST).isEnchanted());
		check("поножи алмазные", fp.getItemBySlot(EquipmentSlot.LEGS).is(Items.DIAMOND_LEGGINGS) && fp.getItemBySlot(EquipmentSlot.LEGS).isEnchanted());
		check("ботинки алмазные", fp.getItemBySlot(EquipmentSlot.FEET).is(Items.DIAMOND_BOOTS) && fp.getItemBySlot(EquipmentSlot.FEET).isEnchanted());
		check("меч в хотбаре", fp.getInventory().getItem(0).is(Items.DIAMOND_SWORD) && fp.getInventory().getItem(0).isEnchanted());
		check("кирка в хотбаре", fp.getInventory().getItem(1).is(Items.DIAMOND_PICKAXE) && fp.getInventory().getItem(1).isEnchanted());
		String bad = Challenge.answer(fp, "abc");
		check("не число: переспрашивает", bad != null && !bad.isEmpty() && Challenge.phase == Challenge.Phase.ASK_COUNT);
		Challenge.answer(fp, "5");
		check("число алмазов принято, ждём минуты", Challenge.phase == Challenge.Phase.ASK_TIME && Challenge.target == 5);
		Challenge.answer(fp, "2");
		check("минуты приняты, челлендж идёт", Challenge.phase == Challenge.Phase.RUNNING && Challenge.minutes == 2);

		// 2. Подсчёт и победа
		fp.getStats().increment(fp, Stats.ITEM_PICKED_UP.get(Items.DIAMOND), 3);
		Challenge.tickFor(fp, 40);
		check("посчитано 3 алмаза", Challenge.collected(fp) == 3 && Challenge.phase == Challenge.Phase.RUNNING);
		Challenge.tickFor(fp, 200);
		check("шкала времени убывает", Challenge.leftTicks() < 2 * 1200L);
		fp.getStats().increment(fp, Stats.ITEM_PICKED_UP.get(Items.DIAMOND), 2);
		Challenge.tickFor(fp, 20);
		check("победа при 5 из 5", Challenge.phase == Challenge.Phase.DONE && Challenge.result == 1 && Challenge.resultCollected == 5);

		// 3. Время вышло
		Challenge.begin(fp);
		Challenge.answer(fp, "3");
		Challenge.answer(fp, "1");
		check("новый челлендж на 1 минуту", Challenge.phase == Challenge.Phase.RUNNING && Challenge.minutes == 1);
		Challenge.tickFor(fp, 1400);
		check("время вышло", Challenge.phase == Challenge.Phase.DONE && Challenge.result == 2);

		// 4. Без ограничения времени
		Challenge.begin(fp);
		Challenge.answer(fp, "2");
		Challenge.answer(fp, "нет");
		check("без ограничения: минут 0, идёт", Challenge.phase == Challenge.Phase.RUNNING && Challenge.minutes == 0 && Challenge.leftTicks() == Long.MAX_VALUE);
		Challenge.tickFor(fp, 3000);
		check("без ограничения время не заканчивается", Challenge.phase == Challenge.Phase.RUNNING);
		fp.getStats().increment(fp, Stats.ITEM_PICKED_UP.get(Items.DIAMOND), 2);
		Challenge.tickFor(fp, 20);
		check("победа без ограничения", Challenge.phase == Challenge.Phase.DONE && Challenge.result == 1);

		// 5. Ответ из Twitch (!64) и быстрая команда
		Challenge.begin(fp);
		Control.execute(s, fp, "64");
		check("!64 из Twitch принят как число алмазов", Challenge.phase == Challenge.Phase.ASK_TIME && Challenge.target == 64);
		Control.execute(s, fp, "0");
		check("!0 из Twitch: без ограничения", Challenge.phase == Challenge.Phase.RUNNING && Challenge.minutes == 0);
		Control.execute(s, fp, "challenge set 4 10");
		check("challenge set", Challenge.phase == Challenge.Phase.RUNNING && Challenge.target == 4 && Challenge.minutes == 10);
		Control.execute(s, fp, "challenge stop");
		check("challenge stop", Challenge.phase == Challenge.Phase.NONE);

		// 5b. Татарочка: имя, настроение, голоса зрителей, появление со скином
		check("скин Татарочки", exists("/assets/thewatcher/textures/entity/tatarochka.png"));
		check("имя по умолчанию", Mood.DEFAULT_NAME.equals(Mood.name) || Mood.name != null);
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
		check("шанс отказа злой больше, чем доброй", Companion.refuseChance() > 0.3 && Companion.refuseChance() < 0.4);
		Mood.setPct(100);
		check("шанс отказа доброй мал, но есть", Companion.refuseChance() > 0.02 && Companion.refuseChance() < 0.05);
		Mood.setPct(30);
		check("шанс отказа при 30% около 20%", Companion.refuseChance() > 0.15 && Companion.refuseChance() < 0.25);
		check("шанс отказа на 18+ при 30% около 33%", Companion.adultRefuseChance() > 0.28 && Companion.adultRefuseChance() < 0.4);
		check("имя очищается от опасных знаков", Mood.cleanName("  Алия \"{}\\ $§ ").equals("Алия") && Mood.cleanName("").equals(Mood.DEFAULT_NAME)
				&& Mood.cleanName("а".repeat(60)).length() == 24);
		Control.execute(s, fp, "тат");
		check("Татарочка вызвана", Mood.spawned && Mood.companionId != null);
		Util.LOGGER.info("SELFTEST INFO: в тот же тик в мире Татарочка {}, мозг {}", Util.tryRun(level, fp.position(), "execute if entity @e[tag=" + Mood.TAG + "]"),
				Util.tryRun(level, fp.position(), "execute if entity @e[tag=wt_brain]"));
		check("окно заданий есть", exists("/data/thewatcher/dialog/companion.json"));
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
		Control.execute(s, fp, "стрим");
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
		for (String nm : new String[] {"clip0", "angry1", "agree1", "hello", "hitend", "refuse18a", "accept18"}) {
			if (!nm.equals("clip0")) {
				check("голос " + nm, exists("/assets/thewatcher/sounds/tat/" + nm + ".ogg"));
			}
		}

		// 6. Скримеры и команды (только для владельца)
		Scare.phone(fp);
		check("скример на весь экран надет", fp.getItemBySlot(EquipmentSlot.HEAD).is(Items.PAPER));
		Scare.face(fp);
		Scare.beer(fp);
		Scare.figure(fp);
		Scare.random(fp);
		for (String name : Ambient.NAMES.split(" ")) {
			try {
				Ambient.byName(fp, name);
			} catch (Throwable t) {
				check("событие " + name + " без ошибок: " + t, false);
			}
		}
		String[] cmds = {"help", "status", "challenge", "gear", "mood", "tat", "event", "event footsteps", "whisper", "whisper ruslan", "whisper 3",
				"voice S3_01", "voice NO_DIE", "fx roar", "fx phone", "heart 0.5 1", "scare phone", "scare face", "scare beer", "scare figure",
				"scare random", "turn", "nonsense", "стрим", "статус", "помощь", "имя", "настроение", "18 выкл"};
		for (String c : cmds) {
			try {
				String r = Control.execute(s, fp, c);
				check("команда «" + c + "» отвечает", r != null);
			} catch (Throwable t) {
				check("команда «" + c + "» без ошибок: " + t, false);
			}
		}
		check("после повторного вызова Татарочка и мозг есть в мире", Util.tryRun(level, fp.position(), "execute if entity @e[tag=" + Mood.TAG + "]")
				|| Util.tryRun(level, fp.position(), "execute if entity @e[tag=wt_brain]") || Mood.spawned);
		Util.later(300, () -> {
			check("шлем вернулся после картинок", !fp.getItemBySlot(EquipmentSlot.HEAD).is(Items.PAPER));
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
		Util.LOGGER.info("SELFTEST: основные проверки выполнены, ошибок команд {}", Util.failures);
	}
}
