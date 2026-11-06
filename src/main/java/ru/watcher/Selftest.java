package ru.watcher;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;

import com.mojang.brigadier.CommandDispatcher;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Автотест для сборки (GitHub Actions): при переменной окружения WATCHER_SELFTEST=1 сервер после старта сам
 * строит поле и пещеру, проигрывает все сцены, скримеры, бой и финал на ненастоящем игроке, проверяет ресурсы,
 * фильтр чата Twitch и защиту от смерти, пишет итог в лог и выключается. Каждая команда, которую Minecraft
 * отверг, попадает в лог как «команда не сработала» и считается ошибкой. В обычной игре ничего не делает.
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

	/** Ждёт условия (опрос раз в 10 тиков, не дольше max тиков), потом выполняет then. */
	private static void waitFor(String name, BooleanSupplier cond, int max, Runnable then) {
		if (cond.getAsBoolean()) {
			then.run();
			return;
		}
		if (max <= 0) {
			check("ожидание: " + name, false);
			then.run();
			return;
		}
		Util.later(10, () -> waitFor(name, cond, max - 10, then));
	}

	private static String resource(String path) {
		try (InputStream in = Selftest.class.getResourceAsStream(path)) {
			return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (Exception e) {
			return null;
		}
	}

	private static boolean exists(String path) {
		return Selftest.class.getResource(path) != null;
	}

	// ====== Шаг 0: статические проверки (ресурсы, ники, чат) ======

	private static void start(MinecraftServer s) throws Exception {
		ServerLevel level = s.overworld();
		level.getChunk(0, 0);
		Util.tryRun(level, Vec3.ZERO, "tick rate 1000");
		Util.failures = 0;

		check("реплик не меньше 40 (" + Lines.ALL.size() + ")", Lines.ALL.size() >= 40);
		String sounds = resource("/assets/thewatcher/sounds.json");
		check("sounds.json есть", sounds != null);
		Set<String> nicks = new HashSet<>();
		int missingFiles = 0;
		int missingEvents = 0;
		for (Lines.Line l : Lines.ALL.values()) {
			if (!exists("/assets/thewatcher/sounds/voice/" + l.id().toLowerCase() + ".ogg")) {
				missingFiles++;
				Util.LOGGER.error("SELFTEST: нет файла голоса {}", l.id());
			}
			if (sounds != null && !sounds.contains("\"voice." + l.id().toLowerCase() + "\"")) {
				missingEvents++;
				Util.LOGGER.error("SELFTEST: нет звука в sounds.json {}", l.id());
			}
			if (l.ticks() <= 0) {
				missingFiles++;
			}
			if (!l.nick().isEmpty()) {
				nicks.add(l.nick());
			}
		}
		check("все файлы голоса на месте", missingFiles == 0);
		check("все голоса есть в sounds.json", missingEvents == 0);
		for (String fx : Lines.FX.keySet()) {
			check("звук fx " + fx, exists("/assets/thewatcher/sounds/fx/" + fx + ".ogg") && sounds != null && sounds.contains("\"fx." + fx + "\""));
		}
		check("картинка телефона", exists("/assets/thewatcher/textures/misc/phone.png"));
		check("картинка фото", exists("/assets/thewatcher/textures/misc/face.png"));
		check("язык", exists("/assets/thewatcher/lang/en_us.json") && exists("/assets/thewatcher/lang/ru_ru.json"));
		check("ники ровно как заданы " + nicks, nicks.equals(Set.of("Пугало", "1lUUUNA", "shipovnik", "loxbster", "madjkl")));
		check("реплика против смерти есть", Lines.get("NO_DIE") != null);
		check("финальные реплики есть", Lines.get("F_A") != null && Lines.get("F_B") != null && Lines.get("S0_laugh") != null);

		// чат Twitch: команды принимаются только от владельца
		TwitchChat.ChatMessage own = TwitchChat.parse(":ilnazj!ilnazj@ilnazj.tmi.twitch.tv PRIVMSG #rus_landiya :!scene 3");
		TwitchChat.ChatMessage other = TwitchChat.parse(":evil!evil@evil.tmi.twitch.tv PRIVMSG #rus_landiya :!scene 3");
		TwitchChat.ChatMessage chatter = TwitchChat.parse(":ilnazj!ilnazj@ilnazj.tmi.twitch.tv PRIVMSG #rus_landiya :привет");
		check("разбор сообщения владельца", own != null && own.user().equals("ilnazj") && own.text().equals("!scene 3"));
		check("команду владельца принимаем", own != null && Watcher.accepts(own));
		check("чужую команду отклоняем", other != null && !Watcher.accepts(other));
		check("обычный текст владельца не команда", chatter != null && !Watcher.accepts(chatter));
		check("ник владельца по умолчанию", Config.owner.equals("ilnazj") && Config.channel.equals("rus_landiya"));
		check("команда help отвечает", Control.HELP.contains("scene"));
		CommandDispatcher<CommandSourceStack> d = s.getCommands().getDispatcher();
		check("команда /watcher зарегистрирована", d.getRoot().getChild("watcher") != null);
		check("команда /wt зарегистрирована", d.getRoot().getChild("wt") != null);
		for (String top : Cmds.TOP) {
			check("команда /" + top + " зарегистрирована", d.getRoot().getChild(top) != null);
		}
		check("/scene 3 разбирается", !d.parse("scene 3", s.createCommandSourceStack()).getReader().canRead());
		check("/whisper ruslan разбирается", !d.parse("whisper ruslan", s.createCommandSourceStack()).getReader().canRead());
		check("подсказки сцен", Cmds.OPTIONS.get("scene").contains("final") && Cmds.OPTIONS.get("voice").contains("S3_01"));
		check("/watcher scene 1 разбирается без ошибок", d.parse("watcher scene 1", s.createCommandSourceStack()).getReader().canRead() == false);
		check("первая минута: день", Quest.INTRO_TICKS == 1200);
		check("команда /coords есть", d.getRoot().getChild("coords") != null);

		// ненастоящий игрок
		FakePlayer fp = FakePlayer.get(level);
		fp.setPos(0.5, 130, 0.5);
		Quest.resetGame(s);
		Quest.phase = 1;

		// Шаг 1: поле
		Field.chooseIfNeeded(fp);
		boolean[] fieldOk = {false};
		Field.ensure(level, () -> fieldOk[0] = true);
		waitFor("поле построено", () -> fieldOk[0], 6000, () -> afterField(level, fp));
	}

	// ====== Шаг 1: поле построено ======

	private static void afterField(ServerLevel level, FakePlayer fp) {
		check("пшеница на поле", level.getBlockState(new BlockPos(Field.CX + 5, Field.WY, Field.CZ + 10)).is(Blocks.WHEAT));
		check("пшеница у края", level.getBlockState(new BlockPos(Field.CX - 30, Field.WY, Field.CZ + 25)).is(Blocks.WHEAT));
		check("дом деревни", level.getBlockState(new BlockPos(Field.CX - 27, Field.WY + 2, Field.CZ - 31)).is(Blocks.OAK_PLANKS));
		check("лес справа", level.getBlockState(new BlockPos(Field.CX + 35, Field.WY + 5, Field.CZ)).is(Blocks.SPRUCE_LEAVES));
		check("тропа в лес свободна", level.getBlockState(new BlockPos(Field.CX + 34, Field.WY, Field.CZ - 29)).isAir());
		check("очередь построек пуста", !Builder.busy());
		Util.LOGGER.info("SELFTEST: поле готово, ошибок команд пока {}", Util.failures);

		// реквизит сценок: руки Пугала перед глазами и опора ставятся и убираются
		Field.props(level, true, () -> {
			check("барьер под ногами Пугала", level.getBlockState(new BlockPos(Field.CX, Field.WY + 1, Field.CZ - 2)).is(Blocks.BARRIER));
			check("руки Пугала рядом с глазами", level.getBlockState(new BlockPos(Field.CX - 2, Field.WY + 2, Field.CZ - 2)).is(Blocks.OAK_FENCE)
					&& level.getBlockState(new BlockPos(Field.CX + 5, Field.WY + 2, Field.CZ - 2)).is(Blocks.HAY_BLOCK));
			Field.props(level, false, () -> {
				check("в бою реквизит убран", level.getBlockState(new BlockPos(Field.CX, Field.WY + 1, Field.CZ - 2)).isAir()
						&& level.getBlockState(new BlockPos(Field.CX - 2, Field.WY + 2, Field.CZ - 2)).isAir()
						&& level.getBlockState(new BlockPos(Field.CX + 5, Field.WY + 2, Field.CZ - 2)).isAir());
				startCave(level, fp);
			});
		});
	}

	private static void startCave(ServerLevel level, FakePlayer fp) {
		// Шаг 2: пещера рядом с (0,0)
		int ex = 300;
		int ez = 300;
		Util.run(level, Vec3.ZERO, "forceload add " + (ex - 60) + " " + (ez - 60) + " " + (ex + 60) + " " + (ez + 60));
		waitFor("чанки пещеры", () -> level.hasChunkAt(new BlockPos(ex, 64, ez)), 3000, () -> {
			Quest.exX = ex;
			Quest.exZ = ez;
			Quest.exSet = true;
			Quest.caveBuilt = false;
			Cave.build(level);
			waitFor("пещера построена", () -> Quest.caveBuilt, 6000, () -> afterCave(level, fp));
		});
	}

	// ====== Шаг 2: пещера построена ======

	private static void afterCave(ServerLevel level, FakePlayer fp) {
		int y0 = Quest.caveY;
		check("лестница в шахте", level.getBlockState(new BlockPos(Quest.exX, y0 + 3, Quest.exZ + 1)).is(Blocks.LADDER));
		check("шахта свободна", level.getBlockState(new BlockPos(Quest.exX, y0 + 3, Quest.exZ)).isAir());
		check("плита вокруг коридоров", level.getBlockState(new BlockPos(Quest.exX + 60, y0 + 2, Quest.exZ + 60)).is(Blocks.DEEPSLATE));
		check("путь лабиринта из 64 узлов", Cave.spiral().size() == 64);
		check("координаты входа показываются", Cave.coords(true).contains("Вход в Нору") && Cave.coords(true).contains("Глазом 1"));
		check("руды в стенах пещеры", ores(level, Quest.exX, Quest.caveY, Quest.exZ) > 0);
		check("три зала с Глазами", Quest.eyeX[0] != 0 && Quest.eyeX[1] != 0 && Quest.eyeX[2] != 0);
		check("алтарь в зале", level.getBlockState(new BlockPos(Quest.eyeX[0], Quest.eyeY[0], Quest.eyeZ[0])).is(Blocks.CHISELED_DEEPSLATE));
		check("в зале есть воздух", level.getBlockState(new BlockPos(Quest.eyeX[1] + 3, Quest.eyeY[1] + 1, Quest.eyeZ[1] + 3)).isAir());
		check("Глаза появились", Util.tryRun(level, Vec3.ZERO, "execute if entity @e[tag=watcher_eye_hit,limit=1]"));
		check("давление: до 1 минуты ноль", Cave.pressure(20 * 60) == 0.0);
		check("давление: на 20 минуте максимум", Cave.pressure(20 * 60 * 20) == 1.0);
		check("давление растёт", Cave.pressure(20 * 60 * 10) > 0.3 && Cave.pressure(20 * 60 * 10) < 0.7);
		check("таблица добычи сундуков", exists("/data/thewatcher/loot_table/chests/cave.json"));
		check("сундуки с едой стоят в пещере", chests(level, Quest.exX, Quest.caveY, Quest.exZ) > 0);
		check("руд в пять раз больше", ores(level, Quest.exX, Quest.caveY, Quest.exZ) > 120);
		check("ломаная пещеры", Cave.polyline().size() == 63 * Cave.STEP + 1);
		check("ближайшая точка ломаной", Cave.nearestIndex(Cave.polyline().get(100)) == 100);
		Vec3 inside = Cave.polyline().get(100);
		fp.setPos(inside.x, inside.y, inside.z);
		check("игрок в пещере", Cave.inCave(fp));
		check("Пугало появляется в пещере", Dread.forceFigure(fp));
		Figure.remove(level, Dread.state(fp), 0);
		Util.LOGGER.info("SELFTEST: пещера готова, ошибок команд пока {}", Util.failures);

		fp.setPos(0.5, 130, 0.5);
		Util.later(5, () -> scene(level, fp, 0));
	}

	// ====== Шаг 3: сцены 0..3 подряд ======

	private static void scene(ServerLevel level, FakePlayer fp, int idx) {
		if (idx > 3) {
			afterScenes(level, fp);
			return;
		}
		String id = String.valueOf(idx);
		boolean started = Scenes.play(fp, id, true, null);
		check("сцена " + id + " стартовала", started);
		if (idx == 1) {
			// во время сцены прыжок запрещён (модификатор силы прыжка стоит), затемнение обзора снято
			Util.later(30, () -> check("во время сцены прыжок запрещён",
					Util.tryAs(fp, "attribute @s minecraft:jump_strength modifier remove thewatcher:nojump")));
		}
		Util.later(40, () -> waitFor("сцена " + id + " закончилась", () -> !Cut.active(fp), 9000, () -> {
			Util.LOGGER.info("SELFTEST: сцена {} прошла, ошибок команд пока {}", id, Util.failures);
			scene(level, fp, idx + 1);
		}));
	}

	// ====== Шаг 4: скримеры, события, команды, защита от смерти ======

	private static void afterScenes(ServerLevel level, FakePlayer fp) {
		fp.setPos(0.5, 130, 0.5);
		check("после сцен игрок вернулся", Math.abs(fp.getX() - 0.5) < 5 && fp.getY() < 150);
		check("после сцен прыжок вернулся", !Util.tryAs(fp, "attribute @s minecraft:jump_strength modifier remove thewatcher:nojump"));
		Scare.phone(fp);
		check("картинка на весь экран надета", fp.getItemBySlot(EquipmentSlot.HEAD).is(Items.PAPER));
		Scare.face(fp);
		Scare.figure(fp);
		Scare.random(fp);
		Scare.dontTurn(fp);
		for (String name : Ambient.NAMES.split(" ")) {
			try {
				Ambient.byName(fp, name);
			} catch (Throwable t) {
				check("событие " + name + " без ошибок: " + t, false);
			}
		}
		String[] cmds = {"help", "status", "stage 2", "stage 3", "event", "event footsteps", "whisper", "whisper ruslan", "whisper 3",
				"voice S3_01", "voice NO_DIE", "fx roar", "fx phone", "heart 0.5 1", "scare phone", "scare face", "scare figure",
				"scare random", "turn", "die", "cave status", "cave pressure 20", "phase 1", "figure", "off", "on", "nonsense"};
		for (String c : cmds) {
			try {
				String r = Control.execute(server, fp, c);
				check("команда «" + c + "» отвечает", r != null);
			} catch (Throwable t) {
				check("команда «" + c + "» без ошибок: " + t, false);
			}
		}
		Dread.forceFigure(fp);
		Ambient.stare(fp);
		Quest.caveTicks = 0;

		// защита от смерти: до боя умереть нельзя, остаётся полсердца
		Quest.phase = 1;
		fp.setHealth(10f);
		boolean allowed = World.allowDamage(fp, level.damageSources().magic(), 1000f);
		check("смертельный урон до боя отменён", !allowed && fp.getHealth() == 1.0f);
		Quest.phase = 3;
		fp.setHealth(10f);
		check("в бою смерть возможна", World.allowDamage(fp, level.damageSources().magic(), 1000f));
		Quest.phase = 2;
		Util.LOGGER.info("SELFTEST: скримеры и команды прошли, ошибок команд пока {}", Util.failures);

		// Шаг 5: Глаза 1..3 → сцены 4..6 → бой
		Util.later(60, () -> eye(level, fp, 1));
	}

	private static void eye(ServerLevel level, FakePlayer fp, int n) {
		fp.setPos(0.5, 130, 0.5);
		if (n > 3) {
			return;
		}
		Control.execute(server, fp, "eye " + n);
		if (n < 3) {
			Util.later(40, () -> waitFor("сцена глаза " + n + " закончилась", () -> !Cut.active(fp), 9000, () -> {
				Util.LOGGER.info("SELFTEST: глаз {} разбит, ошибок команд пока {}", n, Util.failures);
				eye(level, fp, n + 1);
			}));
		} else {
			Util.later(40, () -> waitFor("сцена 6 закончилась и бой начался", () -> !Cut.active(fp) && Quest.phase == 3, 12000, () -> afterEyes(level, fp)));
		}
	}

	// ====== Шаг 6: бой и финал ======

	private static void driveBoss(ServerLevel level, FakePlayer fp, int ticksLeft) {
		if (ticksLeft <= 0 || Quest.phase != 3 && !Cut.active(fp)) {
			return;
		}
		if (Quest.phase == 3) {
			Boss.tick(fp, level);
		}
		Util.later(5, () -> driveBoss(level, fp, ticksLeft - 5));
	}

	private static void afterEyes(ServerLevel level, FakePlayer fp) {
		check("после третьего глаза начался бой", Quest.phase == 3);
		check("шлем вернулся после картинок", !fp.getItemBySlot(EquipmentSlot.HEAD).is(Items.PAPER));
		check("глаза закрыты все три", Quest.eyeDone[0] && Quest.eyeDone[1] && Quest.eyeDone[2]);
		// у настоящего игрока чанки вокруг загружены, у FakePlayer нет: держим поле загруженным сами
		Util.run(level, new Vec3(Field.CX, Field.WY, Field.CZ),
				"forceload add " + (Field.CX - 40) + " " + (Field.CZ - 40) + " " + (Field.CX + 40) + " " + (Field.CZ + 40));
		driveBoss(level, fp, 20000);
		waitFor("Пугало-босс появилось", () -> Util.tryRun(level, Vec3.ZERO, "execute if entity @e[tag=watcher_boss,limit=1]"), 6000, () -> {
			check("босс на поле", Util.tryRun(level, Vec3.ZERO, "execute if entity @e[tag=watcher_boss,limit=1]"));
			Boss.callAdds(fp, level);
			check("подмога появилась: зомби и лучники", Util.tryRun(level, Vec3.ZERO, "execute if entity @e[tag=watcher_add,limit=1]"));
			Boss.clearAdds(level);
			check("в бою нет рук и барьера", level.getBlockState(new BlockPos(Field.CX, Field.WY + 1, Field.CZ - 2)).isAir()
					&& level.getBlockState(new BlockPos(Field.CX - 2, Field.WY + 2, Field.CZ - 2)).isAir());
			Util.tryRun(level, Vec3.ZERO, "data modify entity @e[tag=watcher_boss,limit=1] Health set value 0f");
			waitFor("победа и финал", () -> Quest.phase == 4 && Cut.active(fp), 12000, () -> {
				check("финал: игрок стоит на месте Пугала", Cut.active(fp) && Quest.phase == 4);
				Util.later(400, Selftest::afterAll);
			});
		});
	}

	/** Сколько рудных блоков в стенах коридоров вокруг входа (проверка, что руды появились). */
	private static int ores(ServerLevel level, int ex, int y0, int ez) {
		int n = 0;
		for (int x = ex - 64; x <= ex + 64; x++) {
			for (int z = ez - 64; z <= ez + 64; z++) {
				for (int y = y0 + 1; y <= y0 + 3; y++) {
					String id = level.getBlockState(new BlockPos(x, y, z)).getBlock().toString();
					if (id.contains("_ore")) {
						n++;
					}
				}
			}
		}
		return n;
	}

	/** Сколько сундуков в пещере (проверка, что сундуки с едой поставились). */
	private static int chests(ServerLevel level, int ex, int y0, int ez) {
		int n = 0;
		for (int x = ex - 64; x <= ex + 64; x++) {
			for (int z = ez - 64; z <= ez + 64; z++) {
				if (level.getBlockState(new BlockPos(x, y0 + 1, z)).is(Blocks.CHEST)) {
					n++;
				}
			}
		}
		return n;
	}

	private static void afterAll() {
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
	}
}
