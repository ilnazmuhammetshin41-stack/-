package ru.watcher;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.mojang.brigadier.CommandDispatcher;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Автотест для сборки (GitHub Actions): при WATCHER_SELFTEST=1 сервер после старта сам строит локацию главы 1 и
 * проходит все шаги на ненастоящем игроке: кино, ворон, тени, огород, мельница с подвалом, колодец, амбар, погоня,
 * ворота, Жнец, финал. Плюс подсказка Луны, награды за баллы, разбор чата. Любая отвергнутая игрой команда
 * попадает в лог как «команда не сработала» и считается ошибкой.
 */
final class Selftest {

	private static int total;
	private static int fails;
	private static MinecraftServer server;
	private static FakePlayer fp;
	private static ServerLevel level;
	private static boolean driving = false;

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
		driving = false;
		int cmdFails = Util.failures;
		total++;
		if (cmdFails > 0) {
			fails++;
			Util.LOGGER.error("SELFTEST FAIL: команд мода не сработало: {}", cmdFails);
		}
		Util.LOGGER.info("SELFTEST DONE total={} failures={}", total, fails);
		server.halt(false);
	}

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
		Util.later(5, () -> waitFor(name, cond, max - 5, then));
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

	private static boolean block(int dx, int dy, int dz, Block b) {
		return level.getBlockState(Story.bp(dx, dy, dz)).is(b);
	}

	private static Entity tagged(String tag) {
		for (Entity e : level.getEntitiesOfClass(Entity.class, fp.getBoundingBox().inflate(200), x -> x.entityTags().contains(tag))) {
			return e;
		}
		return null;
	}

	private static void drive() {
		if (!driving) {
			return;
		}
		try {
			Ch1.update(fp);
		} catch (Throwable t) {
			Util.LOGGER.error("SELFTEST CRASH в шаге " + Story.step, t);
			fails++;
		}
		Util.later(1, Selftest::drive);
	}

	private static void tp(double dx, double dy, double dz, float yaw, float pitch) {
		Vec3 a = Story.at(dx, dy, dz);
		Util.runAs(fp, "tp @s " + Util.n(a.x) + " " + Util.n(a.y) + " " + Util.n(a.z) + " " + Util.n(yaw) + " " + Util.n(pitch));
	}

	private static void log(String what) {
		Util.LOGGER.info("SELFTEST: {} (шаг {}, ошибок команд {})", what, Story.step, Util.failures);
	}

	// ====== Шаг 0: статические проверки ======

	private static void start(MinecraftServer s) {
		level = s.overworld();
		Util.tryRun(level, Vec3.ZERO, "tick rate 1000");
		for (String sk : new String[] {"luna", "reaper"}) {
			check("скин " + sk, exists("/assets/thewatcher/textures/entity/" + sk + ".png"));
		}
		for (String o : new String[] {"lb", "lb_f1", "lb_f2", "lb_black", "phone", "face"}) {
			check("картинка " + o, exists("/assets/thewatcher/textures/misc/" + o + ".png"));
		}
		String sounds = resource("/assets/thewatcher/sounds.json");
		for (String fx : Lines.FX.keySet()) {
			check("звук fx " + fx, exists("/assets/thewatcher/sounds/fx/" + fx + ".ogg") && sounds != null && sounds.contains("\"fx." + fx + "\""));
		}
		for (String id : new String[] {"S2_01", "W_01", "N_01", "NO_DIE"}) {
			check("озвучка " + id, exists("/assets/thewatcher/sounds/voice/" + id.toLowerCase() + ".ogg"));
		}
		check("реплик главы 1 хватает", Script1.ALL.size() >= 50);
		for (String h : Ch1.HINT) {
			check("подсказка " + h, h == null || Script1.ALL.containsKey(h));
		}
		// Twitch: разбор, награды, голоса
		TwitchChat.ChatMessage own = TwitchChat.parse(":ilnazj!ilnazj@ilnazj.tmi.twitch.tv PRIVMSG #rus_landiya :!status");
		TwitchChat.ChatMessage buy = TwitchChat.parse("@badge-info=;custom-reward-id=1a2b3c4d-0000;display-name=Viewer :viewer!viewer@viewer.tmi.twitch.tv PRIVMSG #rus_landiya :.");
		TwitchChat.ChatMessage plain = TwitchChat.parse(":viewer!viewer@viewer.tmi.twitch.tv PRIVMSG #rus_landiya :.");
		check("разбор сообщения владельца", own != null && own.user().equals("ilnazj") && own.rewardId().isEmpty());
		check("команды принимаются только от владельца", own != null && Watcher.accepts(own) && plain != null && !Watcher.accepts(plain));
		check("покупка за баллы видна по метке", buy != null && buy.rewardId().equals("1a2b3c4d-0000") && buy.display().equals("Viewer"));
		check("обычная точка не покупка", plain != null && plain.rewardId().isEmpty());
		check("голоса: да/нет без !", Boolean.TRUE.equals(Hints.parse("да")) && Boolean.TRUE.equals(Hints.parse("Да!"))
				&& Boolean.FALSE.equals(Hints.parse("нет")) && Boolean.FALSE.equals(Hints.parse("!нет")) && Hints.parse("дааа привет") == null);
		CommandDispatcher<CommandSourceStack> d = s.getCommands().getDispatcher();
		for (String c : new String[] {"wt", "step", "next", "hint", "scare", "top"}) {
			check("команда /" + c + " есть", d.getRoot().getChild(c) != null);
		}
		check("/step 3 разбирается", !d.parse("step 3", s.createCommandSourceStack()).getReader().canRead());

		// ненастоящий игрок: глава строится вокруг него
		fp = FakePlayer.get(level);
		fp.setPos(200.5, 120, 200.5);
		Story.restart(s);
		Story.built = false;
		Story.centerSet = false;
		Ch1.reset();
		driving = true;
		drive();
		waitFor("локация построена и глава началась", () -> Story.built && Ch1.started, 12000, Selftest::afterBuild);
	}

	// ====== Шаг 1: локация ======

	private static void afterBuild() {
		log("локация построена");
		check("шест Пугала", block(0, 1, 1, Blocks.OAK_FENCE));
		check("пшеница", block(-20, 1, -30, Blocks.WHEAT));
		check("мельница: люк закрыт", block(Set1.MX, 0, Set1.MZ, Blocks.IRON_TRAPDOOR));
		check("мельница: рычаг", block(Set1.LEVER_X[0], 1, -6, Blocks.LEVER));
		check("камни с числами для колодца", tagged("wt_plaque_2") != null && Ch1.wellDepth() == 5);
		check("надписи у мельницы и ворот", tagged("wt_note_mill") != null && tagged("wt_gatenote") != null && tagged("wt_wellup") != null);
		check("колодец с водой", block(Set1.WX, 0, Set1.WZ, Blocks.WATER));
		check("амбар", block(Set1.BX0, 2, Set1.BZ0, Blocks.SPRUCE_PLANKS));
		check("ворота закрыты", block(0, 2, -53, Blocks.DARK_OAK_PLANKS));
		check("столб у ворот", block(Set1.PILLAR_X[0], 3, Set1.PILLAR_Z, Blocks.CHISELED_STONE_BRICKS));
		check("невидимая стена", block(Set1.R + 1, 5, 0, Blocks.BARRIER));
		check("лопасти мельницы", tagged("wt_sail") != null && tagged("wt_tip") != null);
		check("ведро колодца", tagged("wt_bucket") != null && tagged("wt_well") != null);
		check("кнопки столбов", tagged("wt_pillar_3") != null);
		check("герой сильный: 40 здоровья", fp.getMaxHealth() > 39f);
		check("кино началось", Cine.active(fp));
		waitFor("кино пробуждения закончилось", () -> !Cine.active(fp) && !Ch1.scripted, 3000, Selftest::awake);
	}

	private static void awake() {
		check("после кино игрок не наблюдатель", !fp.isSpectator());
		check("после кино оверлей снят", !fp.getItemBySlot(EquipmentSlot.HEAD).is(Items.PAPER) || Overlay.current(fp) == null);
		// смотреть на ворона на заборе
		tp(0.5, 1, 0.5, 180, 4);
		waitFor("взгляд на ворона", () -> Story.step == Ch1.MEMORY, 900, () -> {
			log("ворон замер");
			waitFor("воспоминание «Пуговицы»", () -> Story.step == Ch1.SHADOWS, 4000, Selftest::shadows);
		});
	}

	private static void killShadowsLoop() {
		if (Story.step == Ch1.SHADOWS || Story.step == Ch1.MILL || Story.step == Ch1.BOSS) {
			Util.tryRun(level, fp.position(), "kill @e[tag=wt_shadow]");
		}
	}

	private static void shadows() {
		log("тени");
		check("день сменился ночью", !World.dayScene);
		waitFor("волны теней", () -> {
			killShadowsLoop();
			return Story.step == Ch1.GARDEN;
		}, 6000, () -> {
			check("лоскут выдан", Ch1.has(fp, "cloth"));
			waitFor("огород появился", () -> Ch1.realScarecrow() != null && level.getEntity(Ch1.realScarecrow()) != null, 600, Selftest::garden);
		});
	}

	private static void garden() {
		log("огород");
		tp(20.5, 1, -9.5, -90, 0);
		gardenRound(0);
	}

	private static void gardenRound(int n) {
		if (n >= 3 && Story.step == Ch1.GARDEN) {
			waitFor("огород пройден", () -> Story.step != Ch1.GARDEN, 900, () -> gardenRound(n));
			return;
		}
		if (Story.step != Ch1.GARDEN) {
			check("огород: три раунда пройдены", n >= 3);
			check("колос выдан", Ch1.has(fp, "kolos"));
			startMill();
			return;
		}
		waitFor("пугала огорода раунд " + n, () -> Ch1.realScarecrow() != null && level.getEntity(Ch1.realScarecrow()) != null
				&& Ch1.gardenRound() == n, 600, () -> {
			Entity real = level.getEntity(Ch1.realScarecrow());
			if (real == null) {
				gardenRound(n + 1);
				return;
			}
			// сначала промах: ударить не то пугало, получить штраф и перемешивание
			if (n == 0) {
				for (Entity e : level.getEntitiesOfClass(Entity.class, fp.getBoundingBox().inflate(200), x -> x.entityTags().contains("wt_garden"))) {
					if (!e.getUUID().equals(real.getUUID())) {
						Ch1.onAttack(fp, e);
						break;
					}
				}
			}
			Util.later(n == 0 ? 40 : 2, () -> {
				Entity r2 = level.getEntity(Ch1.realScarecrow());
				if (r2 != null) {
					Ch1.onAttack(fp, r2);
				}
				waitFor("следующий раунд огорода", () -> Story.step != Ch1.GARDEN || Ch1.gardenRound() > n, 900, () -> gardenRound(n + 1));
			});
		});
	}

	private static void startMill() {
		check("перемешивание лопастей глубокое", Set1.Mill.distance() >= 4);
		mill(0);
	}

	private static void mill(int presses) {
		if (Set1.Mill.solved() || presses > 20) {
			check("мельница решается рычагами", Set1.Mill.solved());
			check("люк открыт: лестница", block(Set1.MX, 0, Set1.MZ, Blocks.LADDER));
			log("мельница открыта");
			tp(Set1.MX + 0.5, -4, Set1.MZ + 0.5, 0, 0);
			waitFor("воспоминание в подвале", () -> !Cine.active(fp) && !Ch1.scripted && tagged("wt_doll") != null, 2400, () -> {
				Ch1.onUse(fp, tagged("wt_doll"));
				waitFor("тени за куклой", () -> {
					killShadowsLoop();
					return Story.step == Ch1.WELL;
				}, 2400, () -> {
					check("кукла выдана", Ch1.has(fp, "doll"));
					well(0);
				});
			});
			return;
		}
		Ch1.lever(fp, Set1.Mill.nextLever());
		Util.later(4, () -> mill(presses + 1));
	}

	private static void well(int clicks) {
		if (clicks == 0) {
			// сначала неверная глубина: ведро пустое и сбрасывается
			tp(Set1.WX - 2.5, 1, Set1.WZ + 0.5, -90, 10);
			Ch1.onUse(fp, tagged("wt_well"));
			Ch1.onUse(fp, tagged("wt_well"));
			Util.later(5, () -> {
				Ch1.onUse(fp, tagged("wt_wellup"));
				check("неверная глубина: ведро сброшено", Ch1.wellClicks() == 0 && Story.step == Ch1.WELL);
				well(1);
			});
			return;
		}
		if (clicks > Ch1.wellDepth()) {
			Ch1.onUse(fp, tagged("wt_wellup"));
			waitFor("голос из колодца", () -> Story.step == Ch1.BARN, 1800, () -> {
				check("ведро выдано", Ch1.has(fp, "bucket"));
				barn();
			});
			return;
		}
		Ch1.onUse(fp, tagged("wt_well"));
		Util.later(4, () -> well(clicks + 1));
	}

	private static void barn() {
		log("амбар");
		tp(30.5, 1, 22.5, 90, 0);
		waitFor("Жнец в амбаре", () -> Ch1.reaperId() != null && tagged("wt_ward_0") != null, 600, () -> {
			for (int k = 0; k < 5; k++) {
				final int kk = k;
				Util.later(k * 8, () -> {
					Entity w = tagged("wt_ward_" + kk);
					if (w != null) {
						Ch1.onUse(fp, w);
					}
				});
			}
			waitFor("обереги собраны", () -> Story.step == Ch1.RAVEN, 900, () -> {
				check("оберег выдан", Ch1.has(fp, "ward"));
				check("тайная дверь открыта", block(Set1.BX1, 2, 22, Blocks.AIR));
				raven();
			});
		});
	}

	private static void raven() {
		log("погоня");
		waitFor("ворон пойман", () -> {
			UUID r = Ch1.ravenId();
			Entity e = r == null ? null : level.getEntity(r);
			if (e != null && Story.step == Ch1.RAVEN) {
				Util.runAs(fp, "tp @s " + Util.n(e.getX()) + " " + Util.n(Story.gy + 1) + " " + Util.n(e.getZ()));
			}
			return Story.step == Ch1.GATE;
		}, 1800, () -> {
			check("пуговица выдана", Ch1.has(fp, "button"));
			gate();
		});
	}

	private static void gate() {
		log("ворота");
		tp(0.5, 1, -44.5, 180, 0);
		Util.later(2, () -> {
			Ch1.placeSymbol(fp, 0, "doll");
			check("неверный знак столбом отвергнут", Story.pillars == 0);
		});
		String[] right = {"kolos", "doll", "bucket", "button"};
		for (int k = 0; k < 4; k++) {
			final int kk = k;
			Util.later(8 + k * 6, () -> Ch1.placeSymbol(fp, kk, right[kk]));
		}
		waitFor("знаки выложены, ворота открыты", () -> Story.step == Ch1.BOSS, 3000, () -> {
			check("все знаки на столбах", Story.pillars == 4 && tagged("wt_pillarsym") != null);
			check("ворота открыты", block(0, 2, -53, Blocks.AIR));
			boss();
		});
	}

	private static void boss() {
		log("Жнец");
		waitFor("Жнец появился", () -> Ch1.bossId() != null && level.getEntity(Ch1.bossId()) != null, 600, () -> {
			Entity b = level.getEntity(Ch1.bossId());
			check("у героя есть оберег для боя", Ch1.has(fp, "ward"));
			Util.tryRun(level, b.position(), "data modify entity " + Ch1.bossId() + " Health set value 30f");
			Util.later(40, () -> {
				Util.tryRun(level, fp.position(), "kill " + Ch1.bossId());
				waitFor("финал главы", () -> Story.step == Ch1.DONE, 4000, Selftest::afterChapter);
			});
		});
	}

	// ====== Шаг 2: подсказка, награды, итоги ======

	private static void afterChapter() {
		log("глава пройдена");
		check("после финала игрок не наблюдатель", !fp.isSpectator() && !Cine.active(fp));
		// подсказка Луны: порог 5
		Config.hintThreshold = 5;
		Hints.openFor(level, Script1.ALL.get("H_MILL").text(), () -> fp.position().add(5, 0, 0));
		for (int i = 0; i < 4; i++) {
			Hints.vote("a" + i, "A" + i, true);
		}
		Hints.vote("evil", "Evil", false);
		check("«нет» уменьшает шкалу", Hints.progress() == 3);
		for (int i = 0; i < 3; i++) {
			Hints.vote("b" + i, "B" + i, true);
		}
		waitFor("подсказка по голосам", () -> {
			Hints.tick(fp);
			return !Hints.open;
		}, 200, () -> {
			check("рейтинг: добрые и злые", !Viewers.top(st -> st.yes, 3).isEmpty() && Viewers.top(st -> st.no, 1).get(0).display.equals("Evil"));
			// награда за баллы
			Rewards.add("viewer", "Viewer", "selftest-reward");
			waitFor("награда за баллы сработала", () -> {
				Rewards.tick(fp);
				return Rewards.done > 0;
			}, 300, () -> {
				check("скример телефона от награды на экране", fp.getItemBySlot(EquipmentSlot.HEAD).is(Items.PAPER));
				Util.LOGGER.info("SELFTEST: призраки: манекены {}, запасные жители {}", Actors.ghostsMannequin, Actors.ghostsFallback);
				check("призраки со скинами (манекены)", Actors.ghostsMannequin > 0);
				Util.later(200, Selftest::afterAll);
			});
		});
	}

	private static void afterAll() {
		driving = false;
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
