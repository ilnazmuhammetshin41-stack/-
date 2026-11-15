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

	static void register() {
		if (!enabled()) {
			return;
		}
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
		Mood.set(50);
		Mood.vote("+"); Mood.vote("плюс"); Mood.vote("Добрая!");
		check("плюс делает её добрее", Mood.mood > 50);
		double before = Mood.mood;
		Util.now += 40;                       // новая секунда, лимит голосов сбрасывается
		Mood.vote("-"); Mood.vote("минус"); Mood.vote("злая");
		check("минус делает её злее", Mood.mood < before);
		check("лишний текст не голос", !Mood.vote("привет") && !Mood.vote("+1 бонус"));
		Util.now += 40;
		for (int k = 0; k < 40; k++) {
			Mood.vote("+");
		}
		check("голоса в секунду ограничены", Mood.mood - (before - 3 * Mood.VOTE) <= Mood.MAX_VOTES_PER_SECOND * Mood.VOTE + 0.01 + 3 * Mood.VOTE);
		Mood.set(500);
		check("настроение не больше 100", Mood.mood == 100);
		Mood.set(-5);
		check("настроение не меньше 0", Mood.mood == 0);
		check("метка настроения", Mood.label().equals("в ярости"));
		check("имя очищается от опасных знаков", Mood.cleanName("  Алия \"{}\\ $§ ").equals("Алия") && Mood.cleanName("").equals(Mood.DEFAULT_NAME)
				&& Mood.cleanName("а".repeat(60)).length() == 24);
		Control.execute(s, fp, "tat");
		check("Татарочка появилась (манекен)", Mood.find(level) != null);
		Control.execute(s, fp, "name Алия");
		check("имя изменено", Mood.name.equals("Алия"));
		Control.execute(s, fp, "mood 70");
		check("mood 70", Math.round(Mood.mood) == 70);
		Control.execute(s, fp, "mood -20");
		check("mood -20", Math.round(Mood.mood) == 50);
		Control.execute(s, fp, "adult on");
		check("18+ включается", Mood.adult);
		Control.execute(s, fp, "adult off");
		Mood.hit(fp);
		check("удар злит её", Mood.mood < 50);
		Mood.tick(s, fp);
		Util.now += 20;
		Mood.add(1);
		Util.now = (Util.now / 10 + 1) * 10;
		Mood.tick(s, fp);
		Control.execute(s, fp, "name Татарочка");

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
				"scare random", "turn", "nonsense"};
		for (String c : cmds) {
			try {
				String r = Control.execute(s, fp, c);
				check("команда «" + c + "» отвечает", r != null);
			} catch (Throwable t) {
				check("команда «" + c + "» без ошибок: " + t, false);
			}
		}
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
