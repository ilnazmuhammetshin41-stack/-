package ru.chaos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * События, из которых чат выбирает голосованием: плохие, хорошие, странные и редкий «Дар предков» (предмет сета).
 */
final class Events {

	enum Kind {
		BAD("§c"), GOOD("§a"), WILD("§e"), ITEM("§6"), SHAME("§4"), MERCY("§b");

		final String color;

		Kind(String color) {
			this.color = color;
		}
	}

	/** id: для команды /chat event; weight: как часто выпадает; available: можно ли предлагать сейчас. */
	record Event(String id, String name, String desc, Kind kind, int weight, Predicate<MinecraftServer> available,
			BiConsumer<MinecraftServer, List<ServerPlayer>> run) {}

	static final List<Event> ALL = new ArrayList<>();
	static final List<Event> SHAME = new ArrayList<>();

	private static void add(String id, String name, String desc, Kind kind, int weight, BiConsumer<MinecraftServer, List<ServerPlayer>> run) {
		ALL.add(new Event(id, name, desc, kind, weight, s -> true, run));
	}

	private static ServerLevel lv(ServerPlayer p) {
		return (ServerLevel) p.level();
	}

	/** Временно изменить масштаб игрока; обязательно возвращается (и при выключении сервера тоже). */
	private static void scaleTemp(ServerPlayer p, double scale, int ticks) {
		ServerLevel level = lv(p);
		String who = p.getStringUUID();
		ChaosMod.run(level, p.position(), "attribute " + who + " minecraft:scale base set " + scale);
		Runnable back = () -> ChaosMod.run(lv(p), p.position(), "attribute " + who + " minecraft:scale base set 1");
		ChaosMod.onStop(back);
		ChaosMod.later(ticks, back);
	}

	static {
		// ---------- Плохое ----------
		add("curse", "Проклятая вещь", "один твой инструмент проклянут", Kind.BAD, 14, (s, ps) -> {
			for (ServerPlayer p : ps) {
				if (!Curses.curseRandom(p)) {
					ChaosMod.announce(p, "ЧАТ ПОЖАЛЕЛ", "проклясть было нечего");
				}
			}
		});
		add("living", "Оживший мир", "блок рядом отрастит ноги", Kind.BAD, 12, (s, ps) -> {
			for (ServerPlayer p : ps) {
				String title = LivingBlocks.start(p);
				ChaosMod.announce(p, "ОЖИЛ: " + title.toUpperCase(), "он побежал!");
			}
		});
		add("chickens", "Куриный дождь", "с неба падают курицы", Kind.WILD, 8, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "КУРИНЫЙ ДОЖДЬ!", "небо кудахчет");
				Voice.say(lv(p), p.position(), "salam", "Небо", "§b", "Сәлам туганнарга! Куд-кудах!", 1.4);
				ThreadLocalRandom r = ThreadLocalRandom.current();
				for (int i = 0; i < 14; i++) {
					Vec3 pos = p.position().add(r.nextDouble(-5, 5), 10 + r.nextDouble(4), r.nextDouble(-5, 5));
					ChaosMod.later(i * 3, () -> {
						ChaosMod.run(lv(p), pos, "summon chicken " + ChaosMod.n(pos.x) + " " + ChaosMod.n(pos.y) + " " + ChaosMod.n(pos.z));
						Fx.particles(lv(p), pos, "minecraft:cloud", 0.3, 0.02, 6);
					});
				}
			}
		});
		add("giant", "Гигант", "ты вырастешь на 20 секунд", Kind.WILD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ТЫ ГИГАНТ!", "20 секунд величия");
				Fx.weird(p);
				scaleTemp(p, 3, 20 * 20);
			}
		});
		add("tiny", "Крошка", "ты уменьшишься на 20 секунд", Kind.WILD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ТЫ КРОШКА!", "мир стал огромным");
				Fx.weird(p);
				scaleTemp(p, 0.4, 20 * 20);
			}
		});
		add("darkness", "Тьма", "станет темно и жутко", Kind.BAD, 8, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ОНО РЯДОМ...", "не шуми");
				ChaosMod.run(lv(p), p.position(), "effect give " + p.getStringUUID() + " darkness 14 0 true");
				for (int t = 0; t < 280; t += 28) {
					ChaosMod.later(t, () -> Fx.soundTo(p, "minecraft:entity.warden.heartbeat", 1.5, 1));
				}
			}
		});
		add("hunger", "Чат проголодался", "голод на 25 секунд", Kind.BAD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ЖИВОТ УРЧИТ!", "голод");
				ChaosMod.run(lv(p), p.position(), "effect give " + p.getStringUUID() + " hunger 25 3 true");
				Voice.swear(lv(p), p.position(), "Живот", "§c", 0.8);
			}
		});
		add("levitation", "Левитация", "тебя подбросит, потом мягко спустит", Kind.WILD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				String who = p.getStringUUID();
				ChaosMod.announce(p, "ЛЕВИТАЦИЯ!", "держись за воздух");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " levitation 4 6 true");
				ChaosMod.later(80, () -> ChaosMod.run(lv(p), p.position(), "effect give " + who + " slow_falling 25 0 true"));
				Fx.trail(lv(p), who, "minecraft:end_rod", 80, 2);
			}
		});
		add("slow", "Тяжёлые ноги", "замедление и усталость на 20 секунд", Kind.BAD, 7, (s, ps) -> {
			for (ServerPlayer p : ps) {
				String who = p.getStringUUID();
				ChaosMod.announce(p, "ТЯЖЕЛО...", "ноги как свинец");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " slowness 20 2 true");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " mining_fatigue 20 1 true");
				Voice.say(lv(p), p.position(), "pig_calm", "Ноги", "§c", "Уф, ардым...", 0.8);
			}
		});
		add("night", "Внезапная ночь", "наступит ночь", Kind.BAD, 5, (s, ps) -> {
			ChaosMod.run(s.overworld(), Vec3.ZERO, "time set 13000");
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ВНЕЗАПНАЯ НОЧЬ!", "чат выключил свет");
			}
		});
		add("storm", "Гроза", "небо разразится грозой", Kind.BAD, 5, (s, ps) -> {
			ChaosMod.run(s.overworld(), Vec3.ZERO, "weather thunder 90");
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ГРОЗА!", "небо злится");
				Fx.soundTo(p, "minecraft:entity.lightning_bolt.thunder", 1, 1);
			}
		});
		add("creeper", "Подарок от чата", "крипер за спиной", Kind.BAD, 5, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ПОДАРОК ОТ ЧАТА!", "оглянись");
				Vec3 look = p.getLookAngle();
				double len = Math.max(0.01, Math.sqrt(look.x * look.x + look.z * look.z));
				Vec3 at = p.position().add(-look.x / len * 9, 0, -look.z / len * 9);
				ChaosMod.run(lv(p), at, "summon creeper " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z)
						+ " {CustomName:\"Подарок от чата\",CustomNameVisible:1b}");
				Fx.soundTo(p, "minecraft:entity.creeper.primed", 1, 0.8);
			}
		});
		add("shout", "Чат ругается", "чат выскажется голосом", Kind.WILD, 5, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ЧАТ ВЫСКАЗАЛСЯ!", "без цензуры");
				for (int i = 0; i < 3; i++) {
					ChaosMod.later(i * 50, () -> Voice.swear(lv(p), p.position(), "Чат", "§d", 1.0));
				}
			}
		});
		add("pause", "Чат задумался", "ничего не произойдёт", Kind.WILD, 3, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ЧАТ ЗАДУМАЛСЯ", "ничего не случилось. Пока.");
				Voice.say(lv(p), p.position(), "kutak", "Чат", "§d", "Кутак калганнарга!", 0.9);
			}
		});
		add("sheep", "Радужные овцы", "вокруг появятся разноцветные овцы", Kind.WILD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "РАДУЖНЫЕ ОВЦЫ!", "jeb_ одобряет");
				for (int i = 0; i < 6; i++) {
					double a = 2 * Math.PI * i / 6;
					Vec3 pos = p.position().add(3 * Math.cos(a), 0.5, 3 * Math.sin(a));
					ChaosMod.run(lv(p), pos, "summon sheep " + ChaosMod.n(pos.x) + " " + ChaosMod.n(pos.y) + " " + ChaosMod.n(pos.z) + " {CustomName:\"jeb_\"}");
					Fx.particles(lv(p), pos, "minecraft:poof", 0.3, 0.02, 8);
				}
			}
		});

		// ---------- Хорошее ----------
		add("tea", "Чай с молоком", "два чая: лечат и дают поглощение", Kind.GOOD, 8, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ЧАЙ С МОЛОКОМ!", "от всей души");
				Kit.give(p, Kit.tea(), 2);
				Voice.say(lv(p), p.position(), "halal", "Чат", "§a", "Хәләл! Пей чай.", 1.0);
				Fx.good(p);
			}
		});
		add("echpochmak", "Эчпочмак-дождь", "съедобные подарки с неба", Kind.GOOD, 8, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ЭЧПОЧМАК-ДОЖДЬ!", "әни пекла");
				Voice.say(lv(p), p.position(), "salam", "Небо", "§b", "Сәлам туганнарга! Ловите эчпочмаки!", 1.0);
				ThreadLocalRandom r = ThreadLocalRandom.current();
				for (int i = 0; i < 8; i++) {
					int kind = r.nextInt(4);
					Vec3 pos = p.position().add(r.nextDouble(-3, 3), 6, r.nextDouble(-3, 3));
					ChaosMod.later(i * 4, () -> {
						ChaosMod.run(lv(p), pos, "summon item " + ChaosMod.n(pos.x) + " " + ChaosMod.n(pos.y) + " " + ChaosMod.n(pos.z)
								+ " {Item:" + Kit.foodNbt(kind) + "}");
						Fx.particles(lv(p), pos, "minecraft:happy_villager", 0.3, 0.05, 6);
					});
				}
			}
		});
		add("blessing", "Благословение", "регенерация и поглощение", Kind.GOOD, 8, (s, ps) -> {
			for (ServerPlayer p : ps) {
				String who = p.getStringUUID();
				ChaosMod.announce(p, "БЛАГОСЛОВЕНИЕ!", "чат на твоей стороне");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " regeneration 40 1 true");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " absorption 60 1 true");
				Fx.good(p);
				Voice.say(lv(p), p.position(), "afarin", "Чат", "§a", "Афәрин!", 1.0);
			}
		});
		add("xp", "Фонтан опыта", "много шариков опыта", Kind.GOOD, 7, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ФОНТАН ОПЫТА!", "ловить шарики");
				Fx.good(p);
				for (int i = 0; i < 12; i++) {
					ChaosMod.later(i * 3, () -> {
						Vec3 pos = p.position().add(0, 3, 0);
						ChaosMod.run(lv(p), pos, "summon experience_orb " + ChaosMod.n(pos.x) + " " + ChaosMod.n(pos.y) + " " + ChaosMod.n(pos.z) + " {Value:20s}");
					});
				}
			}
		});
		add("apples", "Золотые яблоки", "два золотых яблока", Kind.GOOD, 5, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ЗОЛОТЫЕ ЯБЛОКИ!", "хрум-хрум");
				Kit.give(p, "minecraft:golden_apple", 2);
				Fx.good(p);
			}
		});
		add("dog", "Верный пёс", "ручной волк на подмогу", Kind.GOOD, 5, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ВЕРНЫЙ ПЁС!", "он теперь твой");
				Vec3 pos = p.position().add(1, 0.2, 0);
				ChaosMod.run(lv(p), pos, "summon wolf " + ChaosMod.n(pos.x) + " " + ChaosMod.n(pos.y) + " " + ChaosMod.n(pos.z)
						+ " {Owner:" + ChaosMod.uuidNbt(p.getUUID()) + ",CustomName:\"Хаос-пёс\",CustomNameVisible:1b}");
				Fx.particles(lv(p), pos, "minecraft:heart", 0.6, 0.1, 12);
			}
		});
		add("luck", "Везунчик", "удача на 5 минут", Kind.GOOD, 5, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ВЕЗУНЧИК!", "удача на 5 минут");
				ChaosMod.run(lv(p), p.position(), "effect give " + p.getStringUUID() + " luck 300 1 true");
				Fx.good(p);
			}
		});
		add("sunrise", "Рассвет", "наступит день и прояснится", Kind.GOOD, 5, (s, ps) -> {
			ChaosMod.run(s.overworld(), Vec3.ZERO, "time set day");
			ChaosMod.run(s.overworld(), Vec3.ZERO, "weather clear");
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "РАССВЕТ!", "чат включил свет");
				Fx.good(p);
			}
		});
		add("fireworks", "Фейерверк-вечеринка", "салют в твою честь", Kind.GOOD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "САЛЮТ!", "все смотрят на тебя");
				ChaosMod.fireworkParty(lv(p), p.position(), 12);
				Voice.say(lv(p), p.position(), "sabantuy", "Ведущий", "§a", "Сабантуй башлана!", 1.0);
			}
		});
		add("heal", "Исцеление", "здоровье и сытость", Kind.GOOD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				String who = p.getStringUUID();
				ChaosMod.announce(p, "ИСЦЕЛЕНИЕ!", "как новенький");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " instant_health 1 3 true");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " saturation 5 2 true");
				Fx.good(p);
			}
		});

		// ---------- Предмет сета (редко) ----------
		ALL.add(new Event("gear", "Дар предков", "случайный предмет татарского сета", Kind.ITEM, 7,
				Gear::canGrant, (s, ps) -> {
					for (ServerPlayer p : ps) {
						if (Gear.grantRandom(p) == null) {
							ChaosMod.announce(p, "ПРЕДКИ МОЛЧАТ", "весь сет у тебя уже есть");
						}
					}
				}));

		// ---------- Шкала позора: чат решает, наказывать или миловать ----------
		SHAME.add(new Event("shame_punish", "НАКАЗАТЬ", "случайное унижение", Kind.SHAME, 1, s -> true, (s, ps) -> {
			for (ServerPlayer p : ps) {
				punish(p);
			}
		}));
		SHAME.add(new Event("shame_mercy", "ПОМИЛОВАТЬ", "чай, лечение и аплодисменты", Kind.MERCY, 1, s -> true, (s, ps) -> {
			for (ServerPlayer p : ps) {
				String who = p.getStringUUID();
				ChaosMod.announce(p, "ЧАТ МИЛОСЕРДЕН!", "позор прощён");
				Kit.give(p, Kit.tea(), 1);
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " regeneration 20 1 true");
				ChaosMod.fireworkParty(lv(p), p.position(), 6);
				Voice.say(lv(p), p.position(), "afarin", "Чат", "§a", "Афәрин! Живи, батыр.", 1.0);
				Fx.good(p);
			}
		}));
	}

	// ====== Наказания за позор ======

	private static void punish(ServerPlayer p) {
		ServerLevel level = lv(p);
		String who = p.getStringUUID();
		switch (ThreadLocalRandom.current().nextInt(4)) {
			case 0 -> {
				ChaosMod.announce(p, "КОЛОКОЛ ПОЗОРА!", "30 секунд тебя слышно всем");
				ChaosMod.run(level, p.position(), "effect give " + who + " glowing 30 0 true");
				for (int t = 0; t < 600; t += 60) {
					ChaosMod.later(t, () -> {
						Fx.sound(lv(p), p.position(), "minecraft:block.bell.use", 3, 0.6);
						Fx.particles(lv(p), p.position().add(0, 2.2, 0), "minecraft:angry_villager", 0.4, 0.1, 4);
					});
				}
				Voice.swear(level, p.position(), "Чат", "§4", 0.9);
			}
			case 1 -> {
				ChaosMod.announce(p, "ХАОС В СУМКЕ!", "панель предметов перемешана");
				List<ItemStack> hot = new ArrayList<>();
				for (int i = 0; i < 9; i++) {
					hot.add(p.getInventory().getItem(i));
				}
				Collections.shuffle(hot);
				for (int i = 0; i < 9; i++) {
					p.getInventory().setItem(i, hot.get(i));
				}
				Voice.say(level, p.position(), "sw_jular", "Чат", "§4", "Җүләр! Тинтәк!", 1.0);
			}
			case 2 -> {
				ChaosMod.announce(p, "МОКРЫЙ ПОЗОР!", "тошнит и тянет вниз");
				ChaosMod.run(level, p.position(), "effect give " + who + " nausea 15 0 true");
				ChaosMod.run(level, p.position(), "effect give " + who + " slowness 15 1 true");
				Voice.say(level, p.position(), "pig_calm", "Чат", "§4", "Уф, ардым... Заебал.", 0.9);
			}
			default -> {
				ChaosMod.announce(p, "КУРИНЫЙ КОНВОЙ!", "они идут за тобой");
				ThreadLocalRandom r = ThreadLocalRandom.current();
				for (int i = 0; i < 8; i++) {
					Vec3 pos = p.position().add(r.nextDouble(-3, 3), 0.5, r.nextDouble(-3, 3));
					ChaosMod.run(level, pos, "summon chicken " + ChaosMod.n(pos.x) + " " + ChaosMod.n(pos.y) + " " + ChaosMod.n(pos.z)
							+ " {CustomName:\"Конвой позора\"}");
				}
				Voice.say(level, p.position(), "ne_damsya", "Конвой", "§4", "Не дамся!", 1.3);
			}
		}
		Fx.bad(p);
	}

	// ====== Выбор и запуск ======

	static Event byId(String id) {
		for (Event e : ALL) {
			if (e.id().equals(id)) {
				return e;
			}
		}
		for (Event e : SHAME) {
			if (e.id().equals(id)) {
				return e;
			}
		}
		return null;
	}

	/** n разных событий по весам (недоступные пропускаются). */
	static List<Event> pick(MinecraftServer server, int n) {
		List<Event> pool = new ArrayList<>();
		for (Event e : ALL) {
			if (e.available().test(server)) {
				pool.add(e);
			}
		}
		List<Event> out = new ArrayList<>();
		ThreadLocalRandom r = ThreadLocalRandom.current();
		while (out.size() < n && !pool.isEmpty()) {
			int total = 0;
			for (Event e : pool) {
				total += e.weight();
			}
			int roll = r.nextInt(total);
			for (Event e : pool) {
				roll -= e.weight();
				if (roll < 0) {
					out.add(e);
					pool.remove(e);
					break;
				}
			}
		}
		return out;
	}

	/** Выполнить событие для всех игроков. Ошибки событий никогда не роняют сервер. */
	static void run(MinecraftServer server, Event e) {
		List<ServerPlayer> players = new ArrayList<>(server.getPlayerList().getPlayers());
		players.removeIf(p -> !p.isAlive() || p.isSpectator());
		if (players.isEmpty()) {
			return;
		}
		try {
			e.run().accept(server, players);
		} catch (Exception ex) {
			ChaosMod.LOGGER.error("[chaosmod] событие {} не сработало", e.id(), ex);
		}
	}
}
