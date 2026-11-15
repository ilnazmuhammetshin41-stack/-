package ru.watcher;

import java.util.List;
import java.util.Properties;
import java.util.Random;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Поведение Татарочки: ходит за стримером, дерётся с мобами, выполняет задания (стоять, защищать, готовить, есть, копать) и,
 * параллельно, светит факелами и чует алмазы. От настроения зависит шанс отказаться. Если стример её ударил, она может
 * погнаться за ним и бить, пока у него не останется три сердца.
 */
final class Companion {

	enum Task {
		NONE("свободна"), STAY("стоит на месте"), PROTECT("защищает"), COOK("готовит"), EAT("ест"), DIG("копает");

		final String text;

		Task(String text) {
			this.text = text;
		}
	}

	static Task task = Task.NONE;
	/** Освещать путь и чуять алмазы (идёт параллельно с «свободна» и «защищает», но не с едой и копанием). */
	static boolean light = false;
	static int torches = 0;
	static int food = 0;

	static boolean chasing = false;
	private static long chaseStart = 0;
	private static long lastAttack = 0;
	private static long lastHit = -100000;
	private static int recentHits = 0;
	private static long taskStart = 0;
	private static long lastStayWarn = 0;
	private static long lastNoTorch = -100000;
	private static long lastSense = 0;
	private static long lastTorch = 0;
	private static long lastFight = 0;
	private static BlockPos digAt = BlockPos.ZERO;
	private static int dishes = 0;

	/** Для автотеста: подменяет случайный бросок (0..1), иначе null. */
	static Double forceRoll = null;
	private static final Random RND = new Random();

	/** Три сердца: ниже этого здоровья она бить перестаёт. */
	static final float CALM_HEALTH = 6.0F;
	static final double WALK = 0.27;
	static final double RUN = 0.36;

	private Companion() {}

	// ====== Сохранение ======

	static void load(Properties p) {
		try {
			task = Task.valueOf(p.getProperty("task", "NONE"));
		} catch (IllegalArgumentException e) {
			task = Task.NONE;
		}
		if (task == Task.COOK || task == Task.EAT || task == Task.DIG) {
			task = Task.NONE;
		}
		light = Boolean.parseBoolean(p.getProperty("light", "false"));
		torches = parse(p.getProperty("torches", "0"));
		food = parse(p.getProperty("food", "0"));
		chasing = false;
	}

	static void save(Properties p) {
		p.setProperty("task", task.name());
		p.setProperty("light", String.valueOf(light));
		p.setProperty("torches", String.valueOf(torches));
		p.setProperty("food", String.valueOf(food));
	}

	static void reset() {
		chasing = false;
		task = Task.NONE;
	}

	private static int parse(String s) {
		try {
			return Math.max(0, Integer.parseInt(s));
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	// ====== Голос и речь ======

	static final String[] ANGRY = {"angry1", "angry2", "angry3", "angry4", "angry5", "angry6", "angry7"};
	static final String[] AGREE = {"agree1", "agree2", "agree3"};

	static String pick(String[] a) {
		return a[RND.nextInt(a.length)];
	}

	static void sound(ServerPlayer p, String key) {
		Util.playHead(p, "thewatcher:tat." + key, "master", 1.0, 1.0);
	}

	static void say(ServerPlayer p, String text) {
		Util.chat(p, "§d<" + Mood.name + "> §f" + text);
	}

	static double roll() {
		return forceRoll != null ? forceRoll : RND.nextDouble();
	}

	// ====== Шансы отказа от настроения ======

	/** Шанс отказаться от обычного задания: злая отказывается часто (около 40% при 30%), добрая редко (около 7%), но всё же может. */
	static double refuseChance() {
		return 0.05 + 0.6 * Math.pow(1 - Mood.kind(), 1.6);
	}

	/** Шанс отказать на «18+»: злая почти всегда (около 65% при 30%), добрая реже, но иногда и она. */
	static double adultRefuseChance() {
		return 0.2 + 0.7 * Math.pow(1 - Mood.kind(), 1.2);
	}

	// ====== Задания ======

	static Task parseTask(String w) {
		return switch (w) {
			case "стой", "стоять", "оставайся", "ждать", "жди", "stay", "wait" -> Task.STAY;
			case "защищай", "защита", "защитить", "защищать", "protect" -> Task.PROTECT;
			case "готовь", "готовить", "приготовь", "cook" -> Task.COOK;
			case "ешь", "есть", "покушай", "eat" -> Task.EAT;
			case "копай", "копать", "выкопай", "dig" -> Task.DIG;
			case "иди", "свободна", "ко", "ко мне", "за", "follow", "none" -> Task.NONE;
			default -> null;
		};
	}

	/** Дать задание. Возвращает ответ для чата. */
	static String assign(ServerPlayer p, Task t) {
		if (!Mood.spawned) {
			return "Сначала позови: тат";
		}
		if (chasing) {
			return Mood.name + " сейчас гонится за тобой и никого не слушает";
		}
		if (t == Task.NONE) {
			task = Task.NONE;
			return Mood.name + " идёт за тобой";
		}
		if (roll() < refuseChance()) {
			boolean angry = Mood.pct() < 50;
			sound(p, pick(angry ? ANGRY : AGREE));
			say(p, angry ? "§cНе буду! Сам делай." : "§eНе хочу сейчас, потом.");
			return Mood.name + " отказалась (" + Mood.pct() + "% доброты)";
		}
		if ((t == Task.COOK || t == Task.EAT) && food < 1) {
			say(p, "Нечего. Дай мне еду: ПКМ с едой в руке.");
			return Mood.name + ": нужна еда (сейчас 0)";
		}
		task = t;
		taskStart = Util.now;
		sound(p, pick(AGREE));
		if (t == Task.DIG) {
			ServerLevel level = (ServerLevel) p.level();
			Vec3 look = p.getLookAngle();
			double len = Math.max(0.01, Math.hypot(look.x, look.z));
			digAt = BlockPos.containing(p.getX() + look.x / len * 3, p.getY() - 1, p.getZ() + look.z / len * 3);
			Util.run(level, p.position(), "particle minecraft:poof " + digAt.getX() + " " + (digAt.getY() + 1) + " " + digAt.getZ() + " 0.5 0.1 0.5 0.01 8");
		}
		say(p, "§aХорошо, " + t.text + ".");
		return Mood.name + " " + t.text;
	}

	static String setLight(ServerPlayer p, boolean on) {
		if (!Mood.spawned) {
			return "Сначала позови: тат";
		}
		if (on && roll() < refuseChance()) {
			sound(p, pick(Mood.pct() < 50 ? ANGRY : AGREE));
			say(p, "§cСам себе свети.");
			return Mood.name + " отказалась светить";
		}
		light = on;
		if (on) {
			sound(p, pick(AGREE));
			say(p, "§aБуду светить и чуять алмазы." + (torches < 1 ? " §eНо факелов нет: ПКМ с факелами в руке." : " Факелов: " + torches));
		}
		return Mood.name + (on ? " светит и чует алмазы" : " больше не светит");
	}

	/** Переключатель 18+. Включается не всегда: от настроения зависит шанс отказа. */
	static String setAdult(ServerPlayer p, boolean on) {
		if (!on) {
			Mood.adult = false;
			Mood.markDirty();
			return "18+ выключено";
		}
		if (!Mood.spawned) {
			Mood.adult = true;
			Mood.markDirty();
			return "18+ включено";
		}
		if (roll() < adultRefuseChance()) {
			Mood.adult = false;
			sound(p, Util.now % 2 == 0 ? "refuse18a" : "refuse18b");
			say(p, "§cНет. Размечтался.");
			return Mood.name + " отказала на 18+ (шанс отказа " + Math.round(adultRefuseChance() * 100) + "%)";
		}
		Mood.adult = true;
		Mood.addPct(2);
		Mood.markDirty();
		sound(p, "accept18");
		say(p, "§dНу ладно...");
		return "18+ включено";
	}

	// ====== События игрока ======

	static void onHit(ServerPlayer p) {
		if (Util.now - lastHit > 1200) {
			recentHits = 0;
		}
		recentHits++;
		lastHit = Util.now;
		if (chasing) {
			return;
		}
		boolean start = (recentHits >= 2 || Mood.pct() < 40) && p.getHealth() > CALM_HEALTH + 2;
		sound(p, pick(ANGRY));
		if (start) {
			chasing = true;
			chaseStart = Util.now;
			lastAttack = Util.now;
			task = Task.NONE;
			say(p, "§cА ну иди сюда!");
		} else {
			say(p, "§cЭй! Ты что делаешь?");
		}
	}

	/** ПКМ по Татарочке: отдать ей предмет из руки. Пустая рука: статус. Возвращает true, если событие обработано. */
	static boolean interact(ServerPlayer p, ItemStack held) {
		if (held.is(Items.TORCH)) {
			int n = held.getCount();
			torches += n;
			held.shrink(n);
			say(p, "§aФакелы! Теперь их " + torches + ".");
			return true;
		}
		if (held.is(Items.DIAMOND)) {
			held.shrink(1);
			Mood.addPct(5);
			say(p, "§bАлмаз?! Мне? §dСпасибо!");
			return true;
		}
		if (held.is(ItemTags.FLOWERS)) {
			held.shrink(1);
			Mood.addPct(3);
			say(p, "§dЦветы... Приятно.");
			return true;
		}
		if (held.has(DataComponents.FOOD)) {
			held.shrink(1);
			food++;
			Mood.addPct(1);
			say(p, "§aЕда. Теперь её у меня " + food + ".");
			return true;
		}
		if (held.isEmpty()) {
			Util.chat(p, "§d" + Mood.name + " §7(" + Mood.label() + ", " + Mood.pct() + "%): " + task.text + (light ? ", светит" : "")
					+ ". Факелов " + torches + ", еды " + food + ". Дай: факелы, еду, цветы или алмаз.");
			Util.chat(p, "§7Задания: §e!стой  !защищай  !готовь  !ешь  !копай  !иди  !свети  !не-свети");
			return true;
		}
		return false;
	}

	// ====== Каждый тик ======

	static void tick(MinecraftServer server, ServerPlayer p) {
		if (!Mood.spawned) {
			return;
		}
		ServerLevel level = (ServerLevel) p.level();
		Entity me = Mood.find(level);
		if (me == null) {
			return;
		}
		UUID id = me.getUUID();
		Vec3 mp = me.position();
		Vec3 pp = p.position();
		double dist = Math.hypot(pp.x - mp.x, pp.z - mp.z);
		if (me.level() != p.level() || (dist > 32 && task != Task.STAY) || Math.abs(pp.y - mp.y) > 24 && task != Task.STAY) {
			Util.run(level, pp, "tp " + id + " " + p.getUUID());
			return;
		}
		if (chasing) {
			chase(level, p, me, id, dist);
			return;
		}
		if (Util.now % 8 == 0 && fight(level, p, me, id)) {
			return;
		}
		switch (task) {
			case STAY -> stay(p);
			case COOK -> {
				approach(level, me, id, pp, 4, WALK);
				if (Util.now - taskStart > 240) {
					food--;
					boolean tchk = (dishes++ & 1) == 0;
					Util.runAs(p, "give @s " + (tchk ? "minecraft:cooked_beef[minecraft:item_name=\"Эчпочмак\"] 2" : "minecraft:pumpkin_pie[minecraft:item_name=\"Чак-чак\"] 2"));
					Mood.addPct(2);
					task = Task.NONE;
					say(p, "§aГотово: " + (tchk ? "эчпочмак" : "чак-чак") + ". Ешь, пока горячее.");
				}
			}
			case EAT -> {
				approach(level, me, id, pp, 4, WALK);
				if (Util.now - taskStart > 100) {
					food--;
					Mood.addPct(2);
					task = Task.NONE;
					say(p, "§aВкусно. Спасибо.");
				}
			}
			case DIG -> {
				approach(level, me, id, Vec3.atCenterOf(digAt), 2.5, WALK);
				long step = (Util.now - taskStart) / 40;
				if ((Util.now - taskStart) % 40 == 0 && step < 3) {
					int y = digAt.getY() - (int) step;
					Util.run(level, pp, "fill " + (digAt.getX() - 1) + " " + y + " " + (digAt.getZ() - 1) + " " + (digAt.getX() + 1) + " " + y + " "
							+ (digAt.getZ() + 1) + " minecraft:air destroy");
				}
				if (Util.now - taskStart > 130) {
					Mood.addPct(2);
					task = Task.NONE;
					say(p, "§aЯма готова.");
				}
			}
			default -> approach(level, me, id, pp, 3.0, WALK);
		}
		if (light && (task == Task.NONE || task == Task.PROTECT)) {
			lightAndSense(level, p, me, id);
		}
	}

	private static void stay(ServerPlayer p) {
		long idle = Util.now - taskStart;
		if (idle > 2400 && Util.now - lastStayWarn > 1200) {                // дольше двух минут: злится
			lastStayWarn = Util.now;
			Mood.addPct(-4);
			sound(p, pick(ANGRY));
			say(p, "§cДолго я ещё тут стоять буду?!");
		}
	}

	/** Шаг к точке, если дальше stopDist. */
	private static void approach(ServerLevel level, Entity me, UUID id, Vec3 to, double stopDist, double speed) {
		Vec3 pos = me.position();
		double dx = to.x - pos.x;
		double dz = to.z - pos.z;
		double dist = Math.hypot(dx, dz);
		if (dist <= stopDist) {
			return;
		}
		double k = Math.min(speed, dist - stopDist + 0.05) / dist;
		double ny = pos.y;
		if (to.y > pos.y && to.y - pos.y < 2.5) {
			ny = Math.min(to.y, pos.y + 0.6);               // шаг вверх
		} else if (to.y < pos.y - 0.1) {
			ny = Math.max(to.y, pos.y - 0.5);               // спуск
		}
		float yaw = Actors.yawTo(pos, to);
		Util.run(level, pos, "tp " + id + " " + Util.n(pos.x + dx * k) + " " + Util.n(ny) + " " + Util.n(pos.z + dz * k) + " " + Util.n(yaw) + " 0");
	}

	/** Защита: бьёт ближайшего монстра рядом со стримером. Возвращает true, если занята дракой. */
	private static boolean fight(ServerLevel level, ServerPlayer p, Entity me, UUID id) {
		if (task != Task.PROTECT && Mood.pct() < 25) {
			return false;
		}
		List<Monster> mobs = level.getEntitiesOfClass(Monster.class, new AABB(p.position(), p.position()).inflate(9, 4, 9));
		Monster best = null;
		double bd = 1e9;
		for (Monster m : mobs) {
			double d = m.distanceToSqr(me);
			if (m.isAlive() && d < bd) {
				bd = d;
				best = m;
			}
		}
		if (best == null) {
			return false;
		}
		Vec3 tp = best.position();
		if (Math.sqrt(bd) > 2.4) {
			approach(level, me, id, tp, 1.8, RUN);
		} else if (Util.now - lastFight > 12) {
			lastFight = Util.now;
			Util.run(level, tp, "damage " + best.getUUID() + " 5 minecraft:mob_attack by " + id);
		}
		return true;
	}

	/** Погоня: бежит быстрее стримера, бьёт, пока у него не останется три сердца (или не пройдёт три минуты). */
	private static void chase(ServerLevel level, ServerPlayer p, Entity me, UUID id, double dist) {
		if (p.getHealth() <= CALM_HEALTH || !p.isAlive() || Util.now - chaseStart > 3600) {
			chasing = false;
			sound(p, "hitend");
			say(p, "§cВсё. Хватит с тебя.");
			return;
		}
		approach(level, me, id, p.position(), 1.4, RUN);
		if (dist < 2.4 && Util.now - lastAttack > 14) {
			lastAttack = Util.now;
			Util.runAs(p, "damage @s 3 minecraft:mob_attack by " + id);
		}
	}

	/** Освещает путь факелами и с шансом, зависящим от настроения, подсвечивает ближайшие алмазы. */
	private static void lightAndSense(ServerLevel level, ServerPlayer p, Entity me, UUID id) {
		BlockPos feet = me.blockPosition();
		if (Util.now - lastTorch > 60 && Util.brightness(level, feet) < 7) {
			if (torches > 0) {
				if (level.getBlockState(feet).isAir() && level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)) {
					lastTorch = Util.now;
					torches--;
					Util.run(level, me.position(), "setblock " + feet.getX() + " " + feet.getY() + " " + feet.getZ() + " minecraft:torch");
				}
			} else if (Util.now - lastNoTorch > 2400) {
				lastNoTorch = Util.now;
				say(p, "§eУ меня закончились факелы!");
			}
		}
		if (Util.now - lastSense > 140) {
			lastSense = Util.now;
			if (roll() < 0.25 + 0.55 * Mood.kind()) {
				BlockPos c = p.blockPosition();
				BlockPos best = null;
				double bd = 1e9;
				for (int x = -10; x <= 10; x++) {
					for (int y = -8; y <= 8; y++) {
						for (int z = -10; z <= 10; z++) {
							BlockPos b = c.offset(x, y, z);
							var st = level.getBlockState(b);
							if (st.is(Blocks.DIAMOND_ORE) || st.is(Blocks.DEEPSLATE_DIAMOND_ORE)) {
								double d = b.distSqr(c);
								if (d < bd) {
									bd = d;
									best = b;
								}
							}
						}
					}
				}
				if (best != null) {
					Util.run(level, p.position(), "particle minecraft:end_rod " + (best.getX() + 0.5) + " " + (best.getY() + 0.5) + " " + (best.getZ() + 0.5)
							+ " 0.4 0.4 0.4 0.03 20 force");
					Util.bar(p, "§b" + Mood.name + " чует алмазы: " + (int) Math.round(Math.sqrt(bd)) + " бл.");
				}
			}
		}
	}
}
