package ru.watcher;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Глава 1 «Поле, которое помнит». Шаги идут строго по порядку, следующий открывается только после предыдущего.
 * Всё происходит на одной локации (Set1), сцены-воспоминания и кино идут на месте.
 */
final class Ch1 {

	static final int AWAKE = 0, MEMORY = 1, SHADOWS = 2, GARDEN = 3, MILL = 4, WELL = 5, BARN = 6, RAVEN = 7, GATE = 8,
			BOSS = 9, FINALE = 10, DONE = 11;

	static final String[] TASK = {"Посмотри на ворона: смотри, и он замрёт", "", "Отбей пять волн теней: ранить можно только ту, на которую смотришь",
			"Найди настоящее пугало в огороде на востоке (три раунда)", "Прочти надпись у мельницы и открой подвал (на западе)",
			"Узнай глубину колодца по камням в поле и опусти ведро (юго-запад)", "Собери пять оберегов в амбаре (юго-восток)",
			"Поймай ворона: смотри на него, чтобы он замер", "Прочти надпись и выложи знаки на столбы у ворот (север)",
			"Победи Жнеца", "", "Глава 1 пройдена. Продолжение следует"};

	static final String[] HINT = {null, null, "H_SHADOWS", "H_GARDEN", "H_MILL", "H_WELL", "H_BARN", "H_RAVEN", "H_GATE", null, null, null};

	/** Точки возрождения шагов (x, z относительно центра; y на земле) и поворот. */
	private static final double[][] CHECK = {{0.5, 0.5, 180}, {0.5, 0.5, 180}, {0.5, 0.5, 180}, {14.5, -8.5, -90}, {-18.5, -4.5, 90},
			{-6.5, 12.5, 90}, {18.5, 22.5, -90}, {38.5, 22.5, -90}, {0.5, -34.5, 180}, {0.5, -34.5, 180}, {0.5, -40.5, 180}, {0.5, -40.5, 180}};

	/** Предметы-знаки: id, имя, модель, цвет. */
	static final String[][] ITEMS = {
			{"cloth", "Красный лоскут", "minecraft:red_dye", "red"},
			{"kolos", "Знак: Колос", "minecraft:wheat", "gold"},
			{"doll", "Знак: Кукла Мотя", "minecraft:totem_of_undying", "light_purple"},
			{"bucket", "Знак: Ведро «Ф»", "minecraft:bucket", "aqua"},
			{"ward", "Соломенный оберег", "minecraft:hay_block", "yellow"},
			{"button", "Знак: Пуговица", "minecraft:black_dye", "white"}};
	static final String[] SYMBOLS = {"kolos", "doll", "bucket", "button"};

	static boolean started = false;
	/** Идёт заскриптованный кусок: обычная логика шага ждёт. */
	static boolean scripted = false;
	private static boolean near = false;
	private static boolean finishing = false;

	private static UUID raven;
	private static UUID reaper;
	private static UUID boss;
	private static final List<UUID> GARDEN_IDS = new ArrayList<>();
	private static final List<Vec3> GARDEN_HOME = new ArrayList<>();
	private static int realIdx = 0;
	private static int wave = 0;
	private static long nextWave = 0;
	private static int lookTicks = 0;
	private static boolean hatchOpen = false;
	private static boolean cellarSeen = false;
	private static UUID dollDisplay;
	private static boolean dollTaken = false;
	private static int wellClicks = 0;
	private static int ravenWp = 0;
	private static int bossPhase = 1;
	private static long nextBlink = 0;
	private static long lastTaskBar = 0;
	private static boolean twoRight = false;
	private static long nextHop = 0;
	private static int gardenRound = 0;
	private static int ravenHold = 0;
	private static long ravenCool = 0;
	private static boolean wellReady = false;

	private Ch1() {}

	static void reset() {
		started = false;
		scripted = false;
		resetStep();
	}

	private static void resetStep() {
		near = false;
		finishing = false;
		raven = null;
		reaper = null;
		boss = null;
		GARDEN_IDS.clear();
		GARDEN_HOME.clear();
		wave = 0;
		nextWave = 0;
		lookTicks = 0;
		hatchOpen = false;
		cellarSeen = false;
		dollDisplay = null;
		dollTaken = false;
		wellClicks = 0;
		ravenWp = 0;
		bossPhase = 1;
		nextBlink = 0;
		twoRight = false;
		gardenRound = 0;
		ravenHold = 0;
		ravenCool = 0;
		wellReady = false;
		Gaze.onFirst = null;
	}

	static Vec3 v(double dx, double dy, double dz) {
		return Story.at(dx, dy, dz);
	}

	private static ServerLevel lvl(ServerPlayer p) {
		return (ServerLevel) p.level();
	}

	// ====== Главный цикл ======

	/** Каждый тик для настоящего игрока (ненастоящих игроков автотест ведёт сам через update). */
	static void tick(MinecraftServer server) {
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (!(p instanceof FakePlayer) && !Selftest.enabled()) {
				update(p);
				return;
			}
		}
	}

	static void update(ServerPlayer p) {
		if (p.level().dimension() != Level.OVERWORLD) {
			return;
		}
		Gaze.tick(p);
		Hints.tick(p);
		Rewards.tick(p);
		if (!Story.built) {
			ensureBuilt(p);
			return;
		}
		if (!started) {
			begin(p);
			return;
		}
		if (!p.isAlive() || Cine.active(p)) {
			return;
		}
		if (Util.now % 100 == 0) {
			kit(p, false);
		}
		if (Story.step == BOSS || Story.step == SHADOWS) {
			Util.tryAs(p, "effect clear @s minecraft:wither");
		}
		if (!scripted && Util.now - lastTaskBar >= 70 && Story.step < TASK.length && !TASK[Story.step].isEmpty()) {
			lastTaskBar = Util.now;
			Util.bar(p, "§6Задача: §f" + TASK[Story.step]);
		}
		if (scripted || finishing) {
			return;
		}
		switch (Story.step) {
			case AWAKE -> tickAwake(p);
			case SHADOWS -> tickShadows(p);
			case GARDEN -> tickGarden(p);
			case MILL -> tickMill(p);
			case WELL -> tickWell(p);
			case BARN -> tickBarn(p);
			case RAVEN -> tickRaven(p);
			case GATE -> tickGate(p);
			case BOSS -> tickBoss(p);
			default -> {
			}
		}
	}

	/** Первый вход: выбрать место и построить локацию (под чёрным экраном), потом начать главу. */
	private static void ensureBuilt(ServerPlayer p) {
		if (Set1.building()) {
			if (Util.now % 40 == 0) {
				Util.bar(p, "§7Поле просыпается... " + Builder.size());
			}
			return;
		}
		ServerLevel l = lvl(p);
		Overlay.base(p, "lb_black");
		Util.runAs(p, "effect give @s minecraft:resistance 60 4 true");
		Util.runAs(p, "effect give @s minecraft:slowness 60 255 true");
		Util.runAs(p, "title @s times 20 100 20");
		Util.runAs(p, "title @s subtitle {text:\"Глава 1. Поле, которое помнит\",color:\"gray\"}");
		Util.runAs(p, "title @s title {text:\"Соломенное сердце\",color:\"gold\",bold:true}");
		int x = Story.centerSet ? Story.cx : p.getBlockX();
		int z = Story.centerSet ? Story.cz : p.getBlockZ();
		Set1.build(l, x, z, () -> {
			Util.runAs(p, "effect clear @s minecraft:slowness");
			Util.runAs(p, "effect clear @s minecraft:resistance");
			Vec3 s = v(0.5, 1, 0.5);
			Util.runAs(p, "tp @s " + Util.n(s.x) + " " + Util.n(s.y) + " " + Util.n(s.z) + " 180 0");
		});
	}

	/** Начать (или продолжить после перезахода) главу с начала текущего шага. */
	static void begin(ServerPlayer p) {
		started = true;
		ServerLevel l = lvl(p);
		World.setDay(l, false);
		Cine.recover(p);
		if (Story.step == AWAKE) {
			Viewers.newChapter();
		}
		kit(p, true);
		if (Story.step != AWAKE) {
			Overlay.base(p, null);
		}
		Util.tryRun(l, v(0, 0, 0), "forceload add " + (Story.cx - Set1.R) + " " + (Story.cz - Set1.R) + " " + (Story.cx + Set1.R) + " " + (Story.cz + Set1.R));
		restorePillars(l);
		enter(p, Story.step);
	}

	/** Сила Пугала: 40 здоровья, удар рукой 7, соломенный наряд (один раз). */
	static void kit(ServerPlayer p, boolean full) {
		if (p.getMaxHealth() < 39.5f) {
			Util.runAs(p, "attribute @s minecraft:max_health base set 40");
			Util.runAs(p, "attribute @s minecraft:attack_damage base set 7");
			p.setHealth(40f);
		}
		if (full && !Story.wasGiven("kit")) {
			Story.markGiven("kit");
			Util.runAs(p, "item replace entity @s armor.head with minecraft:carved_pumpkin[equippable={slot:\"head\"},"
					+ "enchantments={\"minecraft:binding_curse\":1}]");
			Util.runAs(p, "item replace entity @s armor.chest with minecraft:leather_chestplate[dyed_color=14530634,"
					+ "enchantments={\"minecraft:binding_curse\":1}]");
			Util.runAs(p, "item replace entity @s armor.legs with minecraft:leather_leggings[dyed_color=9133611,"
					+ "enchantments={\"minecraft:binding_curse\":1}]");
			Story.save(lvl(p).getServer());
		}
	}

	/** Перейти к шагу: убрать сущности прошлого шага, поставить точку возрождения, запустить вступление. */
	static void enter(ServerPlayer p, int step) {
		ServerLevel l = lvl(p);
		Story.step = Math.max(0, Math.min(DONE, step));
		Story.save(l.getServer());
		Hints.close(l);
		Util.tryRun(l, v(0, 0, 0), "kill @e[tag=wt_step]");
		Util.tryRun(l, v(0, 0, 0), "bossbar remove thewatcher:boss");
		resetStep();
		scripted = false;
		double[] c = CHECK[Story.step];
		Util.runAs(p, "spawnpoint @s " + (int) Math.floor(Story.cx + c[0]) + " " + (Story.gy + 1) + " " + (int) Math.floor(Story.cz + c[1]));
		if (HINT[Story.step] != null) {
			String hid = HINT[Story.step];
			Hints.openFor(l, Script1.ALL.get(hid).text(), target(p));
		}
		switch (Story.step) {
			case AWAKE -> introAwake(p);
			case MEMORY -> introMemory(p);
			case SHADOWS -> introShadows(p);
			case GARDEN -> introGarden(p);
			case MILL -> introMill(p);
			case WELL -> {
			}
			case BARN -> Util.later(1, () -> spawnBarn(p));
			case RAVEN -> introRaven(p);
			case GATE -> {
			}
			case BOSS -> introBoss(p);
			case FINALE -> introFinale(p);
			default -> {
			}
		}
	}

	static void complete(ServerPlayer p) {
		if (Story.step >= DONE) {
			return;
		}
		enter(p, Story.step + 1);
	}

	/** Куда ведёт нить подсказки на этом шаге. */
	private static Supplier<Vec3> target(ServerPlayer p) {
		ServerLevel l = lvl(p);
		return () -> switch (Story.step) {
			case SHADOWS -> nearest(l, p, "wt_shadow");
			case GARDEN -> GARDEN_IDS.isEmpty() ? v(29, 1, -9) : pos(l, GARDEN_IDS.get(realIdx));
			case MILL -> hatchOpen ? v(Set1.MX + 0.5, 0, Set1.MZ + 0.5)
					: v(Set1.LEVER_X[Math.max(0, Set1.Mill.nextLever())] + 0.5, 1.5, -5.5);
			case WELL -> v(Set1.WX + 0.5, 1.5, Set1.WZ + 0.5);
			case BARN -> nearest(l, p, "wt_wardshow");
			case RAVEN -> raven == null ? null : pos(l, raven);
			case GATE -> nextPillar();
			default -> null;
		};
	}

	private static Vec3 pos(ServerLevel l, UUID id) {
		Entity e = id == null ? null : l.getEntity(id);
		return e == null ? null : e.position().add(0, 1, 0);
	}

	private static Vec3 nearest(ServerLevel l, ServerPlayer p, String tag) {
		Vec3 best = null;
		double bd = 1e18;
		for (Entity e : l.getEntitiesOfClass(Entity.class, p.getBoundingBox().inflate(80), x -> x.entityTags().contains(tag))) {
			double d = e.distanceToSqr(p);
			if (d < bd) {
				bd = d;
				best = e.position().add(0, 1, 0);
			}
		}
		return best;
	}

	// ====== Предметы-знаки ======

	static String nameOf(String id) {
		for (String[] it : ITEMS) {
			if (it[0].equals(id)) {
				return it[1];
			}
		}
		return id;
	}

	static void give(ServerPlayer p, String id) {
		if (Story.wasGiven(id)) {
			return;
		}
		for (String[] it : ITEMS) {
			if (it[0].equals(id)) {
				Story.markGiven(id);
				Story.save(lvl(p).getServer());
				Util.runAs(p, "give @s minecraft:paper[item_model=\"" + it[2] + "\",custom_name={text:\"" + it[1] + "\",italic:false,color:\""
						+ it[3] + "\"},enchantment_glint_override=true,max_stack_size=1] 1");
				Util.playHead(p, "minecraft:entity.item.pickup", "master", 1.0, 0.8);
				Util.bar(p, "§eПолучено: " + it[1]);
				return;
			}
		}
	}

	/** Выдать снова (если предмет потерян). */
	static void giveAgain(ServerPlayer p, String id) {
		Story.given = ("," + Story.given + ",").replace("," + id + ",", ",").replaceAll("^,|,$", "");
		give(p, id);
	}

	static ItemStack find(ServerPlayer p, String id) {
		String name = nameOf(id);
		for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
			ItemStack s = p.getInventory().getItem(i);
			if (!s.isEmpty() && s.getHoverName().getString().equals(name)) {
				return s;
			}
		}
		return ItemStack.EMPTY;
	}

	static boolean has(ServerPlayer p, String id) {
		return !find(p, id).isEmpty();
	}

	// ====== Заморозка героя на заскриптованный момент ======

	static void freeze(ServerPlayer p, boolean on) {
		if (on) {
			Util.runAs(p, "effect give @s minecraft:slowness 30 255 true");
			Util.tryAs(p, "attribute @s minecraft:jump_strength modifier remove thewatcher:nojump");
			Util.runAs(p, "attribute @s minecraft:jump_strength modifier add thewatcher:nojump -1 add_multiplied_total");
		} else {
			Util.tryAs(p, "effect clear @s minecraft:slowness");
			Util.tryAs(p, "attribute @s minecraft:jump_strength modifier remove thewatcher:nojump");
		}
	}

	// ====== 0. Пробуждение ======

	private static void introAwake(ServerPlayer p) {
		ServerLevel l = lvl(p);
		scripted = true;
		Vec3 post = v(0.5, 1, 0.5);
		UUID body = Actors.scarecrow(l, post, "wt_step", 1.0);
		Actors.tp(l, body, post, 180);
		List<Cine.Key> keys = List.of(
				Cine.look(0, v(0.5, 34, 46), v(0.5, 2, 0.5)),
				Cine.look(150, v(12.5, 13, 18), v(0.5, 2, 0.5)),
				Cine.look(260, v(1.2, 3.0, -4.5), v(0.5, 2.6, 0.5)));
		Cine.Shot s = Cine.start(p, keys, 270, post, 180f, () -> {
			Actors.kill(l, body);
			afterAwake(p);
		});
		if (s == null) {
			scripted = false;
			return;
		}
		s.at(8, () -> Voice.fx(p, "breath", 0.8, 1.0));
		s.at(16, () -> Voice.line(p, "C1_01"));
		s.at(16 + Voice.duration("C1_01") + 10, () -> Voice.line(p, "C1_02"));
		s.at(150, () -> {
			Util.runAs(p, "title @s times 15 70 20");
			Util.runAs(p, "title @s subtitle {text:\"Глава 1. Поле, которое помнит\",color:\"gray\"}");
			Util.runAs(p, "title @s title {text:\"Соломенное сердце\",color:\"gold\",bold:true}");
		});
	}

	private static void afterAwake(ServerPlayer p) {
		ServerLevel l = lvl(p);
		freeze(p, true);
		raven = Actors.raven(l, v(0.5, 9, -4), "wt_raven");
		Actors.walk(l, raven, v(0.5, 9, -4), v(0.5, 4.1, 1.5), 40, null);
		for (int k = 0; k < 4; k++) {
			Util.later(48 + k * 12, () -> {
				Util.play(p, "minecraft:entity.parrot.eat", "master", v(0.5, 4, 1.5), 1.0, 0.7);
				Vec3 q = v(0.5, 3.4, 1.0);
				Util.run(l, q, "particle minecraft:block{block_state:\"minecraft:hay_block\"} " + Util.n(q.x) + " " + Util.n(q.y) + " "
						+ Util.n(q.z) + " 0.2 0.2 0.2 0 8 normal");
			});
		}
		Util.later(100, () -> {
			Util.play(p, "minecraft:entity.leash_knot.break", "master", p.position(), 1.2, 0.8);
			freeze(p, false);
			Util.runAs(p, "effect give @s minecraft:slow_falling 1 0 true");
			Actors.walk(l, raven, v(0.5, 4.1, 1.5), v(0.5, 2.05, -6.5), 30, null);
			int t = Voice.lines(p, 10, 12, "C1_03", "C1_04", "C1_05");
			Util.later(t, () -> {
				scripted = false;
				lookTicks = 0;
			});
		});
	}

	private static void tickAwake(ServerPlayer p) {
		ServerLevel l = lvl(p);
		Entity r = raven == null ? null : l.getEntity(raven);
		if (r == null) {
			raven = Actors.raven(l, v(0.5, 2.05, -6.5), "wt_raven");
			return;
		}
		boolean see = Gaze.looking(p, r, 0.93);
		if (see) {
			lookTicks++;
			if (lookTicks == 1) {
				Util.run(l, r.position(), "particle minecraft:end_rod " + Util.n(r.getX()) + " " + Util.n(r.getY() + 0.5) + " " + Util.n(r.getZ())
						+ " 0.2 0.2 0.2 0.01 6 normal");
			}
			if (lookTicks >= 30) {
				finishing = true;
				int t = Voice.lines(p, 0, 10, "C1_06");
				Util.later(t, () -> {
					Actors.walk(l, raven, r.position(), v(-20, 25, -40), 60, () -> Actors.kill(l, raven));
					Util.later(20, () -> complete(p));
				});
			}
		} else {
			lookTicks = Math.max(0, lookTicks - 2);
			if (Util.now >= nextHop) {
				nextHop = Util.now + 18 + Util.rand(0, 20);
				Vec3 base = v(0.5, 2.05, -6.5);
				float yaw = Util.rand(0, 359);
				Actors.tp(l, raven, base.add(0, 0.35, 0), yaw);
				Util.later(4, () -> Actors.tp(l, raven, base, yaw));
				Util.play(p, "minecraft:entity.parrot.ambient", "master", base, 0.6, 0.6);
			}
		}
	}

	// ====== 1. Воспоминание «Пуговицы» (день) ======

	private static void introMemory(ServerPlayer p) {
		ServerLevel l = lvl(p);
		scripted = true;
		Vec3 post = v(0.5, 1, 0.5);
		Vec3 face = v(0.5, 2.7, 0.5);
		int t0 = 140;
		int tEnd = Voice.span(12, "S2_01", "S2_02", "S2_03", "S2_04", "S2_05", "S2_06", "S2_07") + t0;
		List<Cine.Key> keys = List.of(
				Cine.look(0, v(9.5, 3.6, -10.5), face),
				Cine.look(t0, v(3.2, 2.7, -4.6), face),
				Cine.look(tEnd, v(1.4, 2.8, -2.6), face));
		final UUID[] actors = new UUID[2];
		Cine.Shot s = Cine.start(p, keys, tEnd + 20, post, 180f, () -> {
			World.setDay(l, false);
			Actors.kill(l, actors[0]);
			Actors.kill(l, actors[1]);
			Util.tryRun(l, post, "kill @e[tag=wt_buttons]");
			int t = Voice.lines(p, 20, 12, "C1_07", "C1_08");
			Util.later(t, () -> {
				scripted = false;
				complete(p);
			});
		});
		if (s == null) {
			scripted = false;
			return;
		}
		s.at(6, () -> {
			World.setDay(l, true);
			actors[0] = Actors.scarecrow(l, post, "wt_step", 1.0);
			Actors.tp(l, actors[0], post, 180);
			Vec3 from = v(-7.5, 1, -13.5);
			Vec3 to = v(0.5, 1, -1.4);
			actors[1] = Actors.ghost(l, from, "luna", "wt_memluna", Cine.yaw(from, to));
		});
		s.at(14, () -> Actors.walk(l, actors[1], v(-7.5, 1, -13.5), v(0.5, 1, -1.4), 110, () -> Actors.tp(l, actors[1], v(0.5, 1, -1.4), 0)));
		// реплики «Пуговиц» (они уже озвучены в прошлой части)
		Voice.lines(p, t0, 12, "S2_01", "S2_02", "S2_03", "S2_04", "S2_05", "S2_06", "S2_07");
		s.at(t0 + Voice.duration("S2_01") + 12, () -> {
			for (double dx : new double[] {-0.13, 0.13}) {
				Vec3 b = v(0.5 + dx, 2.62, 0.5 - 0.27);
				Util.run(l, b, "summon block_display " + Util.n(b.x - 0.05) + " " + Util.n(b.y) + " " + Util.n(b.z - 0.02)
						+ " {Tags:[\"wt_step\",\"wt_buttons\"],block_state:{Name:\"minecraft:black_concrete\"},"
						+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[0.1f,0.1f,0.03f],translation:[0f,0f,0f]}}");
			}
			Util.playHead(p, "minecraft:block.wool.place", "master", 1.0, 1.3);
		});
	}

	// ====== 2. Ночь теней ======

	private static void introShadows(ServerPlayer p) {
		int t = Voice.lines(p, 10, 10, "C1_09");
		Gaze.onFirst = () -> Voice.line(p, "C1_10");
		wave = 0;
		nextWave = Util.now + t;
	}

	private static void spawnWave(ServerPlayer p, int n) {
		ServerLevel l = lvl(p);
		for (int i = 0; i < n; i++) {
			double a = Util.randD(0, Math.PI * 2);
			double r = Util.randD(11, 16);
			double x = Math.max(Story.cx - 46, Math.min(Story.cx + 46, p.getX() + Math.cos(a) * r));
			double z = Math.max(Story.cz - 46, Math.min(Story.cz + 46, p.getZ() + Math.sin(a) * r));
			final Vec3 at = new Vec3(x, Story.gy + 1, z);
			Util.later(i * 6, () -> {
				Actors.shadow(l, at);
				Util.play(p, "minecraft:entity.zombie.ambient", "master", at, 1.0, 0.5);
			});
		}
	}

	private static int alive(ServerPlayer p, String tag) {
		return lvl(p).getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(120), e -> e.isAlive() && e.entityTags().contains(tag)).size();
	}

	private static void tickShadows(ServerPlayer p) {
		if (Util.now < nextWave || Util.now % 5 != 0) {
			return;
		}
		if (wave > 0 && alive(p, "wt_shadow") > 0) {
			return;
		}
		if (wave < 5) {
			wave++;
			spawnWave(p, 3 + wave);
			Util.bar(p, "§8Волна " + wave + " из 5");
			nextWave = Util.now + 80;
			return;
		}
		finishing = true;
		ServerLevel l = lvl(p);
		int t = Voice.lines(p, 10, 10, "C1_11");
		Util.later(t, () -> {
			Vec3 from = p.position().add(6, 8, -6);
			raven = Actors.raven(l, from, "wt_raven");
			Actors.walk(l, raven, from, p.position().add(1.2, 1.8, 0), 40, () -> {
				give(p, "cloth");
				Actors.walk(l, raven, p.position().add(1.2, 1.8, 0), p.position().add(-10, 20, 10), 50, () -> Actors.kill(l, raven));
				int t2 = Voice.lines(p, 10, 12, "C1_12", "C1_13");
				Util.later(t2, () -> complete(p));
			});
		});
	}

	// ====== 3. Огород пугал (три раунда по 8 пугал) ======

	private static void introGarden(ServerPlayer p) {
		gardenRound = 0;
		spawnGarden(p);
	}

	private static void spawnGarden(ServerPlayer p) {
		ServerLevel l = lvl(p);
		GARDEN_IDS.clear();
		GARDEN_HOME.clear();
		realIdx = Util.rand(0, Set1.GARDEN.length - 1);
		for (double[] g : Set1.GARDEN) {
			Vec3 at = v(g[0], 1, g[1]);
			UUID id = Actors.scarecrow(l, at, "wt_garden", 1.15);
			Util.run(l, at, "tag " + id + " add wt_step");
			Actors.tp(l, id, at, 90);
			GARDEN_IDS.add(id);
			GARDEN_HOME.add(at);
		}
		finishing = false;
	}

	private static void tickGarden(ServerPlayer p) {
		ServerLevel l = lvl(p);
		if (GARDEN_IDS.isEmpty()) {
			return;
		}
		if (!near && p.position().distanceTo(v(29, 1, -9)) < 15) {
			near = true;
			Voice.lines(p, 0, 12, "C1_14", "C1_15");
		}
		if (gardenRound == 2 && Util.now % 120 == 0 && p.position().distanceTo(v(29, 1, -9)) < 20) {
			Util.runAs(p, "effect give @s minecraft:darkness 3 0 true");
		}
		if (Util.now % 8 != 0 || finishing) {
			return;
		}
		double chance = 0.35 + 0.25 * gardenRound;
		double reach = 0.5 + 0.7 * gardenRound;
		for (int i = 0; i < GARDEN_IDS.size(); i++) {
			if (i == realIdx) {
				continue;
			}
			Entity e = l.getEntity(GARDEN_IDS.get(i));
			if (e == null || Gaze.looking(p, e, 0.75) || Util.randD(0, 1) > chance) {
				continue;
			}
			Vec3 home = GARDEN_HOME.get(i);
			Vec3 to = home.add(Util.randD(-reach, reach), 0, Util.randD(-reach, reach));
			Actors.tp(l, e.getUUID(), to, 90 + Util.rand(-55, 55));
			if (Util.randD(0, 1) < 0.25) {
				Util.play(p, "minecraft:block.grass.step", "master", to, 0.7, 0.8);
			}
		}
	}

	private static void gardenHit(ServerPlayer p, Entity e) {
		ServerLevel l = lvl(p);
		int idx = GARDEN_IDS.indexOf(e.getUUID());
		if (idx < 0 || finishing) {
			return;
		}
		if (idx == realIdx) {
			finishing = true;
			for (int i = 0; i < GARDEN_IDS.size(); i++) {
				Entity g = l.getEntity(GARDEN_IDS.get(i));
				if (g == null) {
					continue;
				}
				Vec3 c = g.position().add(0, 1, 0);
				Util.run(l, c, "particle minecraft:block{block_state:\"minecraft:hay_block\"} " + Util.n(c.x) + " " + Util.n(c.y) + " "
						+ Util.n(c.z) + " 0.3 0.8 0.3 0 40 normal");
				Actors.kill(l, g.getUUID());
			}
			GARDEN_IDS.clear();
			GARDEN_HOME.clear();
			Util.playHead(p, "minecraft:block.grass.break", "master", 1.2, 0.7);
			gardenRound++;
			if (gardenRound < 3) {
				Util.bar(p, "§aВерно. Раунд " + (gardenRound + 1) + " из 3, пугала стали беспокойнее");
				Util.later(50, () -> {
					if (Story.step == GARDEN) {
						spawnGarden(p);
					}
				});
				return;
			}
			int t = Voice.lines(p, 15, 12, "C1_16");
			Util.later(t, () -> {
				give(p, "kolos");
				Util.later(20, () -> complete(p));
			});
		} else {
			Voice.fx(p, "rasp", 1.0, 0.9);
			Util.tryAs(p, "damage @s 4 minecraft:generic");
			Util.runAs(p, "effect give @s minecraft:darkness 2 0 true");
			Util.runAs(p, "effect give @s minecraft:blindness 1 0 true");
			Util.bar(p, "§cНе то. Пугала перемешались.");
			Util.later(12, () -> {
				List<Integer> order = new ArrayList<>();
				for (int i = 0; i < GARDEN_HOME.size(); i++) {
					order.add(i);
				}
				java.util.Collections.shuffle(order);
				for (int i = 0; i < GARDEN_IDS.size(); i++) {
					Actors.tp(l, GARDEN_IDS.get(i), GARDEN_HOME.get(order.get(i)), 90);
				}
				List<Vec3> newHome = new ArrayList<>();
				for (int i = 0; i < GARDEN_IDS.size(); i++) {
					newHome.add(GARDEN_HOME.get(order.get(i)));
				}
				GARDEN_HOME.clear();
				GARDEN_HOME.addAll(newHome);
			});
		}
	}

	// ====== 4. Мельница ======

	private static void introMill(ServerPlayer p) {
		ServerLevel l = lvl(p);
		if (!Story.wasGiven("millinit")) {
			Story.markGiven("millinit");
			for (int k = 0; k < 4; k++) {
				Story.mill[k] = Set1.Mill.TARGET[k];
			}
			int guard = 0;
			do {
				for (int k = 0; k < 4; k++) {
					Set1.Mill.press(Util.rand(0, 2));
				}
				guard++;
			} while ((Set1.Mill.distance() < 4 || Set1.Mill.correct() > 0) && guard < 300);
			Story.save(l.getServer());
		}
		Set1.Mill.paint(l);
		hatchOpen = Set1.Mill.solved();
		Util.run(l, v(0, 0, 0), "setblock " + bx(Set1.MX) + " " + Story.gy + " " + bz(Set1.MZ) + " "
				+ (hatchOpen ? "minecraft:ladder[facing=south]" : "minecraft:iron_trapdoor[half=top,facing=north]"));
		if (hatchOpen) {
			openHatch(l);
		}
	}

	private static int bx(int dx) {
		return Story.cx + dx;
	}

	private static int bz(int dz) {
		return Story.cz + dz;
	}

	private static void openHatch(ServerLevel l) {
		hatchOpen = true;
		Util.run(l, v(0, 0, 0), "fill " + bx(Set1.MX) + " " + (Story.gy - 4) + " " + bz(Set1.MZ) + " " + bx(Set1.MX) + " " + Story.gy + " "
				+ bz(Set1.MZ) + " minecraft:ladder[facing=south]");
	}

	/** Игрок нажал рычаг мельницы (k = 0, 1, 2). */
	static void lever(ServerPlayer p, int k) {
		ServerLevel l = lvl(p);
		if (Story.step != MILL || hatchOpen || Cine.active(p)) {
			return;
		}
		Set1.Mill.press(k);
		Set1.Mill.paint(l);
		Story.save(l.getServer());
		Util.play(p, "minecraft:block.wood.place", "master", v(Set1.MX + 0.5, 11, -6), 1.4, 0.6 + k * 0.15);
		Util.play(p, "minecraft:block.grindstone.use", "master", v(Set1.MX + 0.5, 11, -6), 0.6, 0.8);
		if (!twoRight && Set1.Mill.correct() >= 2 && !Set1.Mill.solved()) {
			twoRight = true;
			Voice.line(p, "C1_18");
		}
		if (Set1.Mill.solved()) {
			openHatch(l);
			Util.play(p, "minecraft:block.iron_trapdoor.open", "master", v(Set1.MX + 0.5, 0, Set1.MZ + 0.5), 1.4, 0.7);
			Util.bar(p, "§aПодвал открыт. Спустись по лестнице внутри мельницы.");
		}
	}

	private static boolean inCellar(ServerPlayer p) {
		double x = p.getX() - Story.cx;
		double z = p.getZ() - Story.cz;
		return x > -31 && x < -25 && z > -13 && z < -7 && p.getY() < Story.gy - 0.5 && p.getY() > Story.gy - 6;
	}

	private static void tickMill(ServerPlayer p) {
		ServerLevel l = lvl(p);
		if (!near && p.position().distanceTo(v(Set1.MX, 1, -6)) < 14) {
			near = true;
			Voice.lines(p, 0, 10, "C1_17");
			Util.later(40, () -> Util.bar(p, "§7На стене мельницы что-то выцарапано. Нажми на табличку."));
		}
		if (hatchOpen && !cellarSeen && inCellar(p)) {
			cellarSeen = true;
			cellarMemory(p);
		}
		if (dollTaken && Util.now % 10 == 0 && alive(p, "wt_shadow") == 0 && !finishing) {
			finishing = true;
			Util.later(20, () -> complete(p));
		}
	}

	private static void cellarMemory(ServerPlayer p) {
		ServerLevel l = lvl(p);
		scripted = true;
		Vec3 lunaAt = v(-26.5, -4, -8.5);
		Vec3 doll = v(-27.3, -3.75, -9.2);
		List<Cine.Key> keys = List.of(Cine.look(0, v(-29.6, -2.2, -11.6), lunaAt.add(0, 0.8, 0)),
				Cine.look(150, v(-28.6, -2.8, -10.6), lunaAt.add(0, 0.6, 0)));
		final UUID[] g = new UUID[1];
		Cine.Shot s = Cine.start(p, keys, 160, null, 0, () -> {
			Vec3 c = lunaAt.add(0, 0.8, 0);
			Util.run(l, c, "particle minecraft:soul " + Util.n(c.x) + " " + Util.n(c.y) + " " + Util.n(c.z) + " 0.3 0.6 0.3 0.02 25 normal");
			Actors.kill(l, g[0]);
			int t = Voice.lines(p, 10, 10, "C1_20");
			Util.later(t, () -> {
				scripted = false;
				Util.bar(p, "§eВозьми куклу");
			});
		});
		if (s == null) {
			scripted = false;
			return;
		}
		s.at(4, () -> {
			g[0] = Actors.ghost(l, lunaAt, "luna", "wt_cellarluna", 135);
			Util.tryRun(l, lunaAt, "data merge entity " + g[0] + " {pose:\"crouching\"}");
			dollDisplay = UUID.randomUUID();
			Util.run(l, doll, "summon item_display " + Util.n(doll.x) + " " + Util.n(doll.y) + " " + Util.n(doll.z) + " {UUID:"
					+ Util.uuidNbt(dollDisplay) + ",Tags:[\"wt_step\",\"wt_dollshow\"],item:{id:\"minecraft:totem_of_undying\",count:1},"
					+ "brightness:{block:9,sky:0},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[0.6f,0.6f,0.6f],translation:[0f,0f,0f]}}");
			Util.run(l, doll, "summon interaction " + Util.n(doll.x) + " " + Util.n(doll.y - 0.3) + " " + Util.n(doll.z)
					+ " {Tags:[\"wt_step\",\"wt_doll\"],width:0.9f,height:0.9f,response:1b}");
		});
		s.at(40, () -> Voice.line(p, "C1_19"));
	}

	private static void takeDoll(ServerPlayer p) {
		ServerLevel l = lvl(p);
		if (dollTaken || Story.step != MILL) {
			return;
		}
		dollTaken = true;
		Util.tryRun(l, p.position(), "kill @e[tag=wt_dollshow]");
		Util.tryRun(l, p.position(), "kill @e[tag=wt_doll]");
		give(p, "doll");
		Voice.line(p, "C1_21");
		Util.later(30, () -> {
			Actors.shadow(l, v(-29.5, -4, -11.5));
			Actors.shadow(l, v(-26.5, -4, -8.5));
			Actors.shadow(l, v(-28.5, 1, -9.0));
			Util.playHead(p, "minecraft:entity.zombie.ambient", "master", 1.3, 0.5);
		});
	}

	// ====== 5. Колодец: глубина по числам на трёх камнях ======

	/** Нужное число меток: первое * второе - третье. */
	static int wellDepth() {
		return (int) (Set1.PLAQUE[0][2] * Set1.PLAQUE[1][2] - Set1.PLAQUE[2][2]);
	}

	private static void tickWell(ServerPlayer p) {
		if (!near && p.position().distanceTo(v(Set1.WX, 1, Set1.WZ)) < 8) {
			near = true;
			Voice.lines(p, 0, 10, "C1_22");
			Util.later(60, () -> {
				Util.chat(p, "§7На вороте выцарапано: «Глубина равна первому числу, умноженному на второе, минус третье. Числа высечены на трёх камнях в поле: у шеста, у огорода и у амбара».");
				Util.chat(p, "§7Крути ворот (нажимай на него), чтобы опустить ведро на метку, и поднимай рычагом справа.");
			});
		}
	}

	private static void resetBucket(ServerLevel l) {
		wellClicks = 0;
		Vec3 up = v(Set1.WX + 0.5, 3.2, Set1.WZ + 0.5);
		Util.run(l, up, "tp @e[tag=wt_bucket,limit=1] " + Util.n(up.x) + " " + Util.n(up.y) + " " + Util.n(up.z));
	}

	private static void wellClick(ServerPlayer p) {
		ServerLevel l = lvl(p);
		if (Story.step != WELL || finishing) {
			return;
		}
		if (wellClicks >= 10) {
			Util.bar(p, "§7Дальше верёвки нет. Подними ведро рычагом.");
			return;
		}
		wellClicks++;
		Vec3 b = v(Set1.WX + 0.5, 3.2 - wellClicks * 0.8, Set1.WZ + 0.5);
		Util.run(l, b, "tp @e[tag=wt_bucket,limit=1] " + Util.n(b.x) + " " + Util.n(b.y) + " " + Util.n(b.z));
		Util.play(p, "minecraft:block.chain.step", "master", b, 1.2, 0.6);
		Util.bar(p, "§7Метка " + wellClicks);
	}

	private static void wellUp(ServerPlayer p) {
		ServerLevel l = lvl(p);
		if (Story.step != WELL || finishing || wellClicks == 0) {
			return;
		}
		int need = wellDepth();
		if (wellClicks != need) {
			Util.play(p, "minecraft:block.bucket.empty", "master", v(Set1.WX + 0.5, 1, Set1.WZ + 0.5), 1.2, 0.6);
			Util.bar(p, wellClicks < need ? "§cВедро пустое: слишком мелко" : "§cВедро застряло в иле: слишком глубоко");
			resetBucket(l);
			return;
		}
		finishing = true;
		Util.play(p, "minecraft:entity.player.splash", "master", v(Set1.WX + 0.5, -2, Set1.WZ + 0.5), 1.5, 0.6);
		Util.later(35, () -> {
			Util.play(p, "minecraft:ambient.cave", "master", v(Set1.WX + 0.5, -3, Set1.WZ + 0.5), 1.4, 0.6);
			int t = Voice.lines(p, 0, 15, "C1_23", "C1_24");
			Util.later(t, () -> {
				resetBucket(l);
				give(p, "bucket");
				Util.later(30, () -> complete(p));
			});
		});
	}

	private static void plaque(ServerPlayer p, Entity e) {
		for (String t : e.entityTags()) {
			if (t.startsWith("wt_plaque_")) {
				int k = t.charAt(10) - '0';
				Util.bar(p, "§7На камне выбито: §f" + (int) Set1.PLAQUE[k][2]);
				Util.chat(p, "§7Камень " + (k + 1) + ": число §f" + (int) Set1.PLAQUE[k][2] + "§7 (порядок: у шеста, у огорода, у амбара).");
				Util.play(p, "minecraft:block.stone.hit", "master", e.position(), 1.0, 0.8);
			}
		}
	}

	// ====== 6. Амбар ======

	private static final double[][] WARDS = {{26.5, 17.5}, {34.5, 17.5}, {34.5, 26.5}, {26.5, 26.5}, {30.5, 21.5}};

	private static boolean inBarn(ServerPlayer p) {
		double x = p.getX() - Story.cx;
		double z = p.getZ() - Story.cz;
		return x > Set1.BX0 && x < Set1.BX1 + 1 && z > Set1.BZ0 && z < Set1.BZ1 + 1 && p.getY() < Story.gy + 6;
	}

	private static void spawnBarn(ServerPlayer p) {
		ServerLevel l = lvl(p);
		Util.run(l, v(0, 0, 0), "fill " + bx(Set1.BX1) + " " + (Story.gy + 1) + " " + bz(21) + " " + bx(Set1.BX1) + " " + (Story.gy + 3) + " "
				+ bz(23) + " minecraft:spruce_planks");
		for (int k = 0; k < WARDS.length; k++) {
			if (Story.wasGiven("w" + k)) {
				continue;
			}
			Vec3 w = v(WARDS[k][0], 1.0, WARDS[k][1]);
			Util.run(l, w, "summon item_display " + Util.n(w.x) + " " + Util.n(w.y + 0.4) + " " + Util.n(w.z)
					+ " {Tags:[\"wt_step\",\"wt_wardshow\",\"wt_wardshow_" + k + "\"],item:{id:\"minecraft:hay_block\",count:1},"
					+ "brightness:{block:7,sky:0},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[0.45f,0.45f,0.45f],translation:[0f,0f,0f]}}");
			Util.run(l, w, "summon interaction " + Util.n(w.x) + " " + Util.n(w.y) + " " + Util.n(w.z)
					+ " {Tags:[\"wt_step\",\"wt_ward\",\"wt_ward_" + k + "\"],width:0.9f,height:1.0f,response:1b}");
		}
	}

	private static void tickBarn(ServerPlayer p) {
		ServerLevel l = lvl(p);
		if (!near && p.position().distanceTo(v(Set1.BX0, 1, 22)) < 7) {
			near = true;
			Voice.lines(p, 0, 10, "C1_25");
		}
		boolean in = inBarn(p);
		if (in && reaper == null) {
			Vec3 at = v(33.5, 1, 22.5);
			reaper = Actors.ghost(l, at, "reaper", "wt_reaper", Cine.yaw(at, p.position()));
			Util.play(p, "minecraft:entity.warden.emerge", "master", at, 0.8, 1.4);
			Util.runAs(p, "effect give @s minecraft:darkness 6 0 true");
			Voice.lines(p, 10, 10, "C1_26");
			return;
		}
		Entity r = reaper == null ? null : l.getEntity(reaper);
		if (r == null || Util.now % 2 != 0) {
			return;
		}
		Heart.tick(p, Math.max(0, 1.0 - r.distanceTo(p) / 14.0), 0);
		if (!in) {
			return;
		}
		if (Gaze.looking(p, r, 0.8)) {
			return;
		}
		Vec3 d = p.position().subtract(r.position());
		double h = Math.hypot(d.x, d.z);
		if (h < 1.4) {
			Voice.fx(p, "roar", 1.0, 0.8);
			Util.tryAs(p, "damage @s 8 minecraft:generic");
			Util.runAs(p, "effect give @s minecraft:darkness 3 0 true");
			Vec3 door = v(Set1.BX0 - 1.5, 1, 22.5);
			Util.runAs(p, "tp @s " + Util.n(door.x) + " " + Util.n(door.y) + " " + Util.n(door.z) + " -90 0");
			Actors.tp(l, reaper, v(33.5, 1, 22.5), 90);
			Util.bar(p, "§4Он дотянулся. Не отводи глаза!");
			return;
		}
		double sp = 0.5;
		Vec3 to = r.position().add(d.x / h * sp, 0, d.z / h * sp);
		double rx = Math.max(Story.cx + Set1.BX0 + 1.3, Math.min(Story.cx + Set1.BX1 - 0.3, to.x));
		double rz = Math.max(Story.cz + Set1.BZ0 + 1.3, Math.min(Story.cz + Set1.BZ1 - 0.3, to.z));
		Vec3 nt = new Vec3(rx, Story.gy + 1, rz);
		Actors.tp(l, reaper, nt, Cine.yaw(nt, p.position()));
	}

	private static void wardClick(ServerPlayer p, Entity e) {
		ServerLevel l = lvl(p);
		if (Story.step != BARN || finishing) {
			return;
		}
		int k = -1;
		for (String t : e.entityTags()) {
			if (t.startsWith("wt_ward_")) {
				k = t.charAt(8) - '0';
			}
		}
		if (k < 0) {
			return;
		}
		Util.tryRun(l, e.position(), "kill @e[tag=wt_wardshow_" + k + "]");
		Util.tryRun(l, e.position(), "kill @e[tag=wt_ward_" + k + "]");
		Story.markGiven("w" + k);
		int got = 0;
		for (int i = 0; i < WARDS.length; i++) {
			got += Story.wasGiven("w" + i) ? 1 : 0;
		}
		Story.wards = got;
		Story.save(l.getServer());
		Util.playHead(p, "minecraft:block.grass.break", "master", 1.0, 1.2);
		Util.bar(p, "§eОберегов: " + got + " из " + WARDS.length);
		if (got == 1) {
			Voice.line(p, "C1_27");
		} else if (got == 3) {
			Voice.line(p, "C1_28");
		} else if (got >= WARDS.length) {
			finishing = true;
			Voice.line(p, "C1_29");
			Util.run(l, v(0, 0, 0), "fill " + bx(Set1.BX1) + " " + (Story.gy + 1) + " " + bz(21) + " " + bx(Set1.BX1) + " " + (Story.gy + 3) + " "
					+ bz(23) + " minecraft:air");
			if (reaper != null) {
				Entity r = l.getEntity(reaper);
				if (r != null) {
					Vec3 c = r.position().add(0, 1, 0);
					Util.run(l, c, "particle minecraft:large_smoke " + Util.n(c.x) + " " + Util.n(c.y) + " " + Util.n(c.z) + " 0.4 1 0.4 0.03 50 normal");
				}
				Actors.kill(l, reaper);
				reaper = null;
			}
			give(p, "ward");
			Util.later(60, () -> complete(p));
		}
	}

	// ====== 7. Погоня за вороном ======

	private static final double[][] RAVEN_PATH = {{40, 2.5, 14}, {44, 3, -12}, {36, 3.5, -36}, {12, 3, -42}, {-14, 3, -40},
			{-42, 3, -28}, {-44, 3, 6}, {-34, 3.5, 34}, {-4, 3, 44}, {24, 3, 40}, {14, 2.5, 10}, {-10, 3, -20}, {-30, 3, -4},
			{-46, 3, 24}, {-20, 3, 40}, {10, 3, 30}, {44, 3, 36}, {46, 3, 4}, {30, 3, -26}, {4, 3, -44}, {-26, 3, -14},
			{-6, 3, 6}, {0.5, 4.1, 1.5}};

	private static void introRaven(ServerPlayer p) {
		ServerLevel l = lvl(p);
		Vec3 at = v(Set1.BX1 + 4, 2.5, 22.5);
		raven = Actors.raven(l, at, "wt_raven");
		Util.play(p, "minecraft:entity.parrot.ambient", "master", at, 1.4, 0.5);
		Voice.line(p, "C1_30");
		ravenWp = 0;
		ravenHold = 0;
		ravenCool = 0;
	}

	private static void tickRaven(ServerPlayer p) {
		ServerLevel l = lvl(p);
		Entity r = raven == null ? null : l.getEntity(raven);
		if (r == null) {
			raven = Actors.raven(l, p.position().add(3, 2, 0), "wt_raven");
			return;
		}
		double dist = Math.hypot(r.getX() - p.getX(), r.getZ() - p.getZ());
		boolean see = dist < 16 && Gaze.looking(p, r, 0.9);
		if (dist < 2.6 && Math.abs(r.getY() - p.getY()) < 3.5 && (see || ravenHold > 0 || Selftest.enabled())) {
			finishing = true;
			Util.run(l, r.position(), "particle minecraft:cloud " + Util.n(r.getX()) + " " + Util.n(r.getY()) + " " + Util.n(r.getZ())
					+ " 0.3 0.3 0.3 0.02 15 normal");
			Util.play(p, "minecraft:entity.parrot.hurt", "master", r.position(), 1.2, 0.6);
			Actors.walk(l, raven, r.position(), r.position().add(-15, 25, -15), 60, () -> Actors.kill(l, raven));
			give(p, "button");
			int t = Voice.lines(p, 10, 12, "C1_31", "C1_32");
			Util.later(t, () -> complete(p));
			return;
		}
		if (see && Util.now >= ravenCool) {
			ravenHold++;
			if (ravenHold == 1) {
				Util.run(l, r.position(), "particle minecraft:end_rod " + Util.n(r.getX()) + " " + Util.n(r.getY() + 0.4) + " " + Util.n(r.getZ())
						+ " 0.2 0.2 0.2 0.01 6 normal");
			}
			if (ravenHold <= 60) {
				return;                      // ворон замер, пока на него смотрят (до трёх секунд)
			}
			ravenHold = 0;
			ravenCool = Util.now + 60;       // вырвался: две секунды взгляд на него не действует
			Util.bar(p, "§cВорон вырвался!");
		} else if (!see) {
			ravenHold = 0;
		}
		if (ravenWp >= RAVEN_PATH.length) {
			if (Util.now % 40 == 0) {
				Util.play(p, "minecraft:entity.parrot.ambient", "master", r.position(), 1.0, 0.6);
			}
			return;
		}
		if (dist > 20) {
			if (Util.now % 40 == 0) {
				Util.play(p, "minecraft:entity.parrot.ambient", "master", r.position(), 1.4, 0.5);
			}
			return;
		}
		double[] w = RAVEN_PATH[ravenWp];
		Vec3 to = v(w[0], w[1], w[2]);
		Vec3 d = to.subtract(r.position());
		double len = d.length();
		double sp = dist < 7 ? 0.34 : 0.28;
		if (len < sp) {
			ravenWp++;
			return;
		}
		Vec3 nt = r.position().add(d.scale(sp / len));
		Actors.tp(l, raven, nt, Cine.yaw(r.position(), to));
	}

	// ====== 8. Ворота: знаки на столбы ======

	private static int pillarSymbol(int k) {
		String pre = "p" + k + ":";
		for (String g : Story.given.split(",")) {
			if (g.startsWith(pre)) {
				for (int i = 0; i < SYMBOLS.length; i++) {
					if (SYMBOLS[i].equals(g.substring(pre.length()))) {
						return i;
					}
				}
			}
		}
		return -1;
	}

	private static Vec3 nextPillar() {
		for (int k = 0; k < 4; k++) {
			if (pillarSymbol(k) < 0) {
				return v(Set1.PILLAR_X[k] + 0.5, 2, Set1.PILLAR_Z + 0.5);
			}
		}
		return v(0.5, 2, -53);
	}

	private static void showSymbol(ServerLevel l, int k, int sym) {
		Vec3 at = v(Set1.PILLAR_X[k] + 0.5, 4.3, Set1.PILLAR_Z + 0.5);
		String model = "minecraft:paper";
		for (String[] it : ITEMS) {
			if (it[0].equals(SYMBOLS[sym])) {
				model = it[2];
			}
		}
		Util.run(l, at, "summon item_display " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {Tags:[\"wt_prop\",\"wt_pillarsym\"],billboard:\"vertical\",item:{id:\"" + model + "\",count:1},"
				+ "brightness:{block:15,sky:15},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[0.8f,0.8f,0.8f],translation:[0f,0f,0f]}}");
	}

	/** После загрузки: вернуть на столбы уже выложенные знаки. */
	static void restorePillars(ServerLevel l) {
		if (!Story.built) {
			return;
		}
		Util.tryRun(l, v(0, 0, 0), "kill @e[tag=wt_pillarsym]");
		for (int k = 0; k < 4; k++) {
			int s = pillarSymbol(k);
			if (s >= 0) {
				showSymbol(l, k, s);
			}
		}
	}

	private static void tickGate(ServerPlayer p) {
		if (!near && p.position().distanceTo(v(0.5, 1, Set1.PILLAR_Z)) < 16) {
			near = true;
			Voice.lines(p, 0, 10, "C1_33");
			Util.later(40, () -> Util.bar(p, "§7На камне у ворот есть надпись. Нажми на неё."));
		}
	}

	/** Какой знак в руке (индекс в SYMBOLS) или -1. */
	private static int heldSymbol(ServerPlayer p) {
		String n = p.getMainHandItem().getHoverName().getString();
		for (int i = 0; i < SYMBOLS.length; i++) {
			if (nameOf(SYMBOLS[i]).equals(n)) {
				return i;
			}
		}
		return -1;
	}

	private static void pillarClick(ServerPlayer p, Entity e) {
		if (Story.step != GATE || finishing) {
			return;
		}
		int k = -1;
		for (String t : e.entityTags()) {
			if (t.startsWith("wt_pillar_")) {
				k = t.charAt(10) - '0';
			}
		}
		if (k < 0 || pillarSymbol(k) >= 0) {
			return;
		}
		int sym = heldSymbol(p);
		if (sym < 0) {
			Util.bar(p, "§7Возьми знак в руку (Колос, Кукла, Ведро или Пуговица)");
			return;
		}
		placeSymbol(p, k, SYMBOLS[sym]);
	}

	/** Положить знак на столб k. Верно только знак, стоящий по надписи слева направо: Колос, Кукла, Ведро, Пуговица. */
	static void placeSymbol(ServerPlayer p, int k, String id) {
		ServerLevel l = lvl(p);
		Vec3 at = v(Set1.PILLAR_X[k] + 0.5, 2, Set1.PILLAR_Z + 0.5);
		if (!SYMBOLS[k].equals(id)) {
			Util.play(p, "minecraft:block.anvil.land", "master", at, 1.0, 0.6);
			Util.run(l, at, "particle minecraft:smoke " + Util.n(at.x) + " " + Util.n(at.y + 1) + " " + Util.n(at.z) + " 0.3 0.5 0.3 0.02 25 normal");
			Util.tryAs(p, "damage @s 3 minecraft:generic");
			Util.runAs(p, "effect give @s minecraft:darkness 3 0 true");
			Util.bar(p, "§cСтолб отвергает знак. Перечитай надпись над воротами.");
			return;
		}
		ItemStack st = find(p, id);
		if (st.isEmpty()) {
			return;
		}
		st.shrink(1);
		Story.markGiven("p" + k + ":" + id);
		Story.pillars++;
		Story.save(l.getServer());
		showSymbol(l, k, k);
		Util.play(p, "minecraft:block.note_block.chime", "master", at, 1.4, 0.6 + 0.2 * Story.pillars);
		if (Story.pillars >= 4) {
			finishing = true;
			Util.later(30, () -> gateScene(p));
		}
	}

	private static void gateNote(ServerPlayer p) {
		Util.chat(p, "§7Над воротами высечено: «Слева направо: то, что кормит. То, что согревает сердце. То, что поит. То, что смотрит.»");
		Util.bar(p, "§7Знак берут в руку и нажимают на столб");
	}

	private static void gateScene(ServerPlayer p) {
		ServerLevel l = lvl(p);
		scripted = true;
		Vec3 gate = v(0.5, 2.5, -53);
		int dur = Voice.span(14, "C1_34", "C1_35", "C1_36", "C1_37");
		List<Cine.Key> keys = List.of(Cine.look(0, v(5.5, 3, -42), gate), Cine.look(80, v(2.5, 2.5, -45.5), v(0.5, 2.2, -49)),
				Cine.look(80 + dur, v(1.5, 2.4, -46.5), v(0.5, 2.0, -49.5)));
		final UUID[] g = new UUID[1];
		Cine.Shot s = Cine.start(p, keys, 100 + dur, v(0.5, 1, -40.5), 180, () -> {
			Actors.kill(l, g[0]);
			scripted = false;
			complete(p);
		});
		if (s == null) {
			scripted = false;
			return;
		}
		s.at(14, () -> {
			Set1.openGate(l);
			Util.play(p, "minecraft:block.wooden_door.open", "master", gate, 1.6, 0.5);
			Util.play(p, "minecraft:block.beacon.activate", "master", gate, 1.0, 0.6);
		});
		s.at(30, () -> {
			Vec3 from = v(0.5, 1, -55.5);
			g[0] = Actors.ghost(l, from, "luna", "wt_gateluna", 0);
			Actors.walk(l, g[0], from, v(0.5, 1, -49.5), 60, null);
		});
		Voice.lines(p, 80, 14, "C1_34", "C1_35", "C1_36", "C1_37");
	}

	// ====== 9. Босс: Жнец у ворот ======

	static final double BOSS_HP = 260;

	private static void introBoss(ServerPlayer p) {
		ServerLevel l = lvl(p);
		Vec3 at = v(0.5, 1, -48.5);
		boss = Actors.reaperBoss(l, at, BOSS_HP);
		Util.run(l, at, "particle minecraft:large_smoke " + Util.n(at.x) + " " + Util.n(at.y + 1) + " " + Util.n(at.z) + " 0.5 1.2 0.5 0.03 60 force");
		Util.run(l, at, "bossbar add thewatcher:boss \"Жнец\"");
		Util.run(l, at, "bossbar set thewatcher:boss color red");
		Util.run(l, at, "bossbar set thewatcher:boss max " + (int) BOSS_HP);
		Util.run(l, at, "bossbar set thewatcher:boss value " + (int) BOSS_HP);
		Util.run(l, at, "bossbar set thewatcher:boss players @a");
		Voice.lines(p, 10, 10, "C1_38", "C1_39");
		if (!has(p, "ward")) {
			giveAgain(p, "ward");
		}
	}

	private static void tickBoss(ServerPlayer p) {
		ServerLevel l = lvl(p);
		if (Util.now % 5 != 0) {
			return;
		}
		Entity e = boss == null ? null : l.getEntity(boss);
		if (e == null || !e.isAlive() || (e instanceof LivingEntity le && le.isDeadOrDying())) {
			bossDown(p);
			return;
		}
		LivingEntity b = (LivingEntity) e;
		double hp = b.getHealth();
		Util.run(l, e.position(), "bossbar set thewatcher:boss value " + (int) Math.max(1, hp));
		if (e instanceof Mob m && m.getTarget() == null && !Gaze.frozen(boss)) {
			m.setTarget(p);
		}
		Heart.tick(p, Math.max(0, 1.0 - e.distanceTo(p) / 24.0), 0);
		double f = hp / BOSS_HP;
		if (bossPhase == 1 && f < 0.75) {
			bossPhase = 2;
			Voice.line(p, "C1_40");
			addShadows(p, 3);
		}
		if (bossPhase == 2 && f < 0.5) {
			bossPhase = 3;
			Util.run(l, e.position(), "attribute " + boss + " minecraft:movement_speed base set 0.34");
			addShadows(p, 4);
		}
		if (bossPhase == 3 && f < 0.25) {
			bossPhase = 4;
			Voice.line(p, "C1_41");
			Util.run(l, e.position(), "attribute " + boss + " minecraft:movement_speed base set 0.4");
			addShadows(p, 4);
			nextBlink = Util.now + 100;
		}
		if (bossPhase == 4 && Util.now >= nextBlink) {
			nextBlink = Util.now + 220;
			Vec3 behind = p.position().add(Util.backDir(p).scale(3.0));
			Actors.tp(l, boss, behind, Cine.yaw(behind, p.position()));
			Util.runAs(p, "effect give @s minecraft:darkness 3 0 true");
			Util.playHead(p, "minecraft:entity.warden.heartbeat", "master", 2.0, 0.8);
		}
	}

	private static void addShadows(ServerPlayer p, int n) {
		ServerLevel l = lvl(p);
		for (int i = 0; i < n; i++) {
			double a = i * (Math.PI * 2 / n);
			Actors.shadow(l, new Vec3(p.getX() + Math.cos(a) * 9, Story.gy + 1, p.getZ() + Math.sin(a) * 9));
		}
	}

	private static void bossDown(ServerPlayer p) {
		ServerLevel l = lvl(p);
		if (finishing) {
			return;
		}
		finishing = true;
		Util.tryRun(l, p.position(), "bossbar remove thewatcher:boss");
		Util.tryRun(l, p.position(), "kill @e[tag=wt_shadow]");
		Vec3 at = v(0.5, 2, -46);
		Util.run(l, at, "particle minecraft:soul " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z) + " 1 1.5 1 0.05 90 force");
		Util.playHead(p, "minecraft:entity.wither_skeleton.death", "master", 1.4, 0.6);
		int t = Voice.lines(p, 20, 14, "C1_42", "C1_43");
		Util.later(t, () -> complete(p));
	}

	// ====== 10. Финал главы ======

	private static void introFinale(ServerPlayer p) {
		ServerLevel l = lvl(p);
		scripted = true;
		Vec3 house = v(1.5, 2, -85);
		int dur = Voice.span(16, "C1_44", "C1_45", "C1_46");
		int end = 60 + dur + 140;
		List<Cine.Key> keys = List.of(Cine.look(0, v(0.5, 3, -42), v(0.5, 3, -53)),
				Cine.look(110, v(0.5, 3.4, -51.5), house),
				Cine.look(end, v(0.5, 7.5, -63), house));
		final UUID[] g = new UUID[1];
		Cine.Shot s = Cine.start(p, keys, end, v(0.5, 1, -46.5), 180, () -> {
			Actors.kill(l, g[0]);
			scripted = false;
			Story.step = DONE;
			Story.save(l.getServer());
			Viewers.save(l.getServer());
			Util.later(20, () -> Viewers.board(p));
		});
		if (s == null) {
			scripted = false;
			return;
		}
		s.at(60, () -> {
			Vec3 from = v(1.5, 1, -52.5);
			g[0] = Actors.ghost(l, from, "luna", "wt_finluna", 180);
			Actors.walk(l, g[0], from, v(1.5, 1, -60.5), 120, null);
		});
		Voice.lines(p, 60, 16, "C1_44", "C1_45", "C1_46");
		s.at(end - 90, () -> {
			Util.runAs(p, "title @s times 20 80 30");
			Util.runAs(p, "title @s subtitle {text:\"Продолжение следует\",color:\"gray\"}");
			Util.runAs(p, "title @s title {text:\"Глава 1. Конец\",color:\"gold\",bold:true}");
		});
	}

	// ====== Нажатия и удары по сущностям, рычаги ======

	/** Правая кнопка по сущности. true: событие обработано. */
	static boolean onUse(ServerPlayer p, Entity e) {
		java.util.Set<String> t = e.entityTags();
		if (t.contains("wt_well")) {
			wellClick(p);
			return true;
		}
		if (t.contains("wt_wellup")) {
			wellUp(p);
			return true;
		}
		if (t.contains("wt_plaque")) {
			plaque(p, e);
			return true;
		}
		if (t.contains("wt_note_mill")) {
			Util.chat(p, "§7На стене выцарапано: «Над крышей солнце. Справа трава после дождя. Внизу вода колодца. Слева то, что осталось на жатве.»");
			Util.bar(p, "§7Лопасти: верх, право, низ, лево");
			return true;
		}
		if (t.contains("wt_gatenote")) {
			gateNote(p);
			return true;
		}
		if (t.contains("wt_ward")) {
			wardClick(p, e);
			return true;
		}
		if (t.contains("wt_pillar")) {
			pillarClick(p, e);
			return true;
		}
		if (t.contains("wt_doll")) {
			takeDoll(p);
			return true;
		}
		return false;
	}

	/** Левая кнопка (удар) по сущности. true: удар отменён. */
	static boolean onAttack(ServerPlayer p, Entity e) {
		java.util.Set<String> t = e.entityTags();
		if (t.contains("wt_garden") && Story.step == GARDEN) {
			gardenHit(p, e);
			return true;
		}
		if (t.contains("wt_well") || t.contains("wt_wellup") || t.contains("wt_plaque") || t.contains("wt_note_mill") || t.contains("wt_gatenote")
				|| t.contains("wt_ward") || t.contains("wt_pillar") || t.contains("wt_doll")) {
			return onUse(p, e);
		}
		return t.contains("wt_actor") || t.contains("wt_prop");
	}

	/** Правая кнопка по блоку (рычаги мельницы). */
	static void onUseBlock(ServerPlayer p, net.minecraft.core.BlockPos pos) {
		if (Story.step != MILL || !Story.built) {
			return;
		}
		for (int k = 0; k < Set1.LEVER_X.length; k++) {
			if (pos.getX() == Story.cx + Set1.LEVER_X[k] && pos.getY() == Story.gy + 1 && pos.getZ() == Story.cz - 6) {
				lever(p, k);
			}
		}
	}

	// ====== Для проверки и команды next: пройти текущий шаг сразу ======

	static void skip(ServerPlayer p) {
		ServerLevel l = lvl(p);
		if (Cine.active(p)) {
			Cine.abort(p);
		}
		scripted = false;
		switch (Story.step) {
			case SHADOWS -> give(p, "cloth");
			case GARDEN -> give(p, "kolos");
			case MILL -> {
				for (int k = 0; k < 4; k++) {
					Story.mill[k] = Set1.Mill.TARGET[k];
				}
				Set1.Mill.paint(l);
				openHatch(l);
				give(p, "doll");
			}
			case WELL -> give(p, "bucket");
			case BARN -> {
				for (int i = 0; i < WARDS.length; i++) {
					if (!Story.wasGiven("w" + i)) {
						Story.markGiven("w" + i);
					}
				}
				Story.wards = WARDS.length;
				give(p, "ward");
			}
			case RAVEN -> give(p, "button");
			case GATE -> {
				for (int k = 0; k < 4; k++) {
					if (pillarSymbol(k) < 0) {
						Story.markGiven("p" + k + ":" + SYMBOLS[k]);
						ItemStack s = find(p, SYMBOLS[k]);
						if (!s.isEmpty()) {
							s.shrink(1);
						}
					}
				}
				Story.pillars = 4;
				restorePillars(l);
				Set1.openGate(l);
			}
			default -> {
			}
		}
		Story.save(l.getServer());
		complete(p);
	}

	// ====== Для автотеста ======

	static UUID realScarecrow() {
		return GARDEN_IDS.isEmpty() ? null : GARDEN_IDS.get(realIdx);
	}

	static UUID ravenId() {
		return raven;
	}

	static UUID bossId() {
		return boss;
	}

	static UUID reaperId() {
		return reaper;
	}

	static int gardenRound() {
		return gardenRound;
	}

	static int wellClicks() {
		return wellClicks;
	}

	static boolean hatchOpen() {
		return hatchOpen;
	}

	/** Статус для команды status. */
	static String status() {
		return "шаг " + Story.step + (Story.step < TASK.length ? " (" + TASK[Story.step] + ")" : "") + ", построено: " + Story.built
				+ ", центр " + Story.cx + " " + Story.gy + " " + Story.cz + ", подсказка: " + (Hints.open ? Hints.progress() + "/" + Config.hintThreshold : "закрыта")
				+ ", покупок в очереди: " + Rewards.pending();
	}
}
