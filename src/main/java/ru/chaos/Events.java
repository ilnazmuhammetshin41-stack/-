package ru.chaos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

import net.minecraft.core.BlockPos;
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

	/** Изменить рост игрока до конца следующего голосования; потом (и при выключении сервера) вернуть обычный. */
	private static void scaleUntilNextVote(ServerPlayer p, double scale) {
		String who = p.getStringUUID();
		ChaosMod.run(lv(p), p.position(), "attribute " + who + " minecraft:scale base set " + scale);
		Votes.afterNextVote(() -> ChaosMod.run(lv(p), p.position(), "attribute " + who + " minecraft:scale base set 1"));
	}

	/** Все наковальни в кубе вокруг точки (чтобы после «наковальнепада» убрать только упавшие). */
	private static java.util.Set<BlockPos> anvilsAround(ServerLevel level, BlockPos c) {
		java.util.Set<BlockPos> out = new java.util.HashSet<>();
		for (BlockPos bp : BlockPos.betweenClosed(c.offset(-12, -6, -12), c.offset(12, 12, 12))) {
			if (level.getBlockState(bp).is(net.minecraft.tags.BlockTags.ANVIL)) {
				out.add(bp.immutable());
			}
		}
		return out;
	}

	static {
		// ---------- Плохое (ощутимое) ----------
		add("curse", "Проклятая вещь", "один твой инструмент проклянут", Kind.BAD, 14, (s, ps) -> {
			for (ServerPlayer p : ps) {
				if (!Curses.curseRandom(p)) {
					ChaosMod.announce(p, "ЧАТ ПОЖАЛЕЛ", "проклясть было нечего");
				}
			}
		});
		add("living", "Оживший мир", "блок рядом отрастит ноги и убежит или погонится", Kind.BAD, 10, (s, ps) -> {
			for (ServerPlayer p : ps) {
				String title = LivingBlocks.start(p);
				ChaosMod.announce(p, "ОЖИЛ: " + title.toUpperCase(), "он побежал!");
			}
		});
		add("pockets", "Дырявые карманы", "из сумки вывалятся три стопки предметов", Kind.BAD, 10, (s, ps) -> {
			for (ServerPlayer p : ps) {
				List<Integer> slots = new ArrayList<>();
				for (int i = 0; i < 36; i++) {
					ItemStack st = p.getInventory().getItem(i);
					if (!st.isEmpty() && !Gear.isGear(st)) {
						slots.add(i);
					}
				}
				Collections.shuffle(slots);
				int n = Math.min(3, slots.size());
				for (int i = 0; i < n; i++) {
					ItemStack st = p.getInventory().getItem(slots.get(i));
					p.getInventory().setItem(slots.get(i), ItemStack.EMPTY);
					p.drop(st, true);
				}
				ChaosMod.announce(p, "ДЫРЯВЫЕ КАРМАНЫ!", n == 0 ? "ронять было нечего" : "вывалилось стопок: " + n + ", собирай");
				Voice.swear(lv(p), p.position(), "Карманы", "§c", 0.9);
				Fx.bad(p);
			}
		});
		add("zombies", "Налёт зомби", "пять зомби вокруг тебя", Kind.BAD, 8, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "НАЛЁТ ЗОМБИ!", "чат прислал гостей");
				Voice.say(lv(p), p.position(), "pig_angry", "Чат", "§c", "Принимай гостей!", 0.8);
				for (int i = 0; i < 5; i++) {
					double a = 2 * Math.PI * i / 5;
					Vec3 pos = p.position().add(7 * Math.cos(a), 0, 7 * Math.sin(a));
					ChaosMod.run(lv(p), pos, "summon zombie " + ChaosMod.n(pos.x) + " " + ChaosMod.n(pos.y) + " " + ChaosMod.n(pos.z)
							+ " {CustomName:\"Гость от чата\"}");
				}
			}
		});
		add("skeletons", "Снайперы", "три скелета с луками неподалёку", Kind.BAD, 7, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "СНАЙПЕРЫ!", "прячься за блоками");
				for (int i = 0; i < 3; i++) {
					double a = 2 * Math.PI * i / 3 + 0.5;
					Vec3 pos = p.position().add(10 * Math.cos(a), 0, 10 * Math.sin(a));
					ChaosMod.run(lv(p), pos, "summon skeleton " + ChaosMod.n(pos.x) + " " + ChaosMod.n(pos.y) + " " + ChaosMod.n(pos.z)
							+ " {CustomName:\"Снайпер чата\"}");
				}
				Fx.soundTo(p, "minecraft:entity.skeleton.ambient", 1.5, 0.7);
			}
		});
		add("rust", "Ржавчина", "броня и инструмент в руке сильно изнашиваются", Kind.BAD, 8, (s, ps) -> {
			for (ServerPlayer p : ps) {
				int hit = 0;
				net.minecraft.world.entity.EquipmentSlot[] slots = {net.minecraft.world.entity.EquipmentSlot.HEAD,
						net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS,
						net.minecraft.world.entity.EquipmentSlot.FEET, net.minecraft.world.entity.EquipmentSlot.MAINHAND};
				for (net.minecraft.world.entity.EquipmentSlot slot : slots) {
					ItemStack st = p.getItemBySlot(slot);
					if (!st.isEmpty() && st.isDamageableItem()) {
						int max = st.getMaxDamage();
						st.setDamageValue(Math.min(max - 1, st.getDamageValue() + max / 4));
						hit++;
					}
				}
				ChaosMod.announce(p, "РЖАВЧИНА!", hit == 0 ? "ржаветь было нечему" : "вещи потеряли четверть прочности");
				Fx.soundTo(p, "minecraft:block.anvil.land", 0.8, 0.6);
				Fx.bad(p);
			}
		});
		add("tnt", "Опасный подарок", "динамит с горящим фитилём рядом", Kind.BAD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ЧТО-ТО ШИПИТ...", "у тебя 4 секунды");
				Vec3 look = p.getLookAngle();
				double len = Math.max(0.01, Math.sqrt(look.x * look.x + look.z * look.z));
				Vec3 at = p.position().add(look.x / len * 3, 0.5, look.z / len * 3);
				ChaosMod.run(lv(p), at, "summon tnt " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z) + " {fuse:80s}");
				Fx.soundTo(p, "minecraft:entity.creeper.primed", 1.5, 0.8);
			}
		});
		add("fire", "Поджог", "ты загоришься на 8 секунд", Kind.BAD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ПОДЖОГ!", "ты горишь");
				p.setRemainingFireTicks(160);
				Voice.say(lv(p), p.position(), "haram", "Чат", "§c", "Харам! Горячо!", 1.0);
			}
		});
		add("tax", "Налог", "минус 5 уровней опыта", Kind.BAD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "НАЛОГ ЧАТА!", "минус 5 уровней");
				ChaosMod.run(lv(p), p.position(), "xp add " + p.getStringUUID() + " -5 levels");
				Voice.swear(lv(p), p.position(), "Налоговая", "§c", 0.8);
				Fx.bad(p);
			}
		});
		add("weakness", "Слабость", "ты ослабеешь на 50 секунд", Kind.BAD, 7, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "СЛАБОСТЬ!", "руки как макаронины");
				ChaosMod.run(lv(p), p.position(), "effect give " + p.getStringUUID() + " weakness 50 1 true");
				Fx.bad(p);
			}
		});
		add("poison", "Отравление", "яд на 8 секунд", Kind.BAD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ОТРАВЛЕНИЕ!", "что-то не то съел");
				ChaosMod.run(lv(p), p.position(), "effect give " + p.getStringUUID() + " poison 8 1 true");
				Voice.say(lv(p), p.position(), "haram", "Живот", "§c", "Харам! Харам!", 0.9);
			}
		});
		add("blind", "Ослепление", "10 секунд ничего не видно", Kind.BAD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ОСЛЕПЛЕНИЕ!", "10 секунд тьмы");
				ChaosMod.run(lv(p), p.position(), "effect give " + p.getStringUUID() + " blindness 10 0 true");
				Fx.bad(p);
			}
		});
		add("anvils", "Наковальнепад", "8 наковален падают тебе на голову", Kind.BAD, 8, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "НАКОВАЛЬНЕПАД!", "смотри вверх");
				ServerLevel level = lv(p);
				BlockPos c = p.blockPosition();
				java.util.Set<BlockPos> before = anvilsAround(level, c);
				ThreadLocalRandom r = ThreadLocalRandom.current();
				for (int i = 0; i < 8; i++) {
					ChaosMod.later(i * 12, () -> {
						Vec3 at = p.position().add(r.nextDouble(-3, 3), 14, r.nextDouble(-3, 3));
						ChaosMod.run(level, at, "summon falling_block " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z)
								+ " {BlockState:{Name:\"minecraft:anvil\"},HurtEntities:1b,FallHurtAmount:0.4f,FallHurtMax:8,DropItem:0b,Time:1}");
						Fx.soundTo(p, "minecraft:block.anvil.fall", 0.8, 0.8);
					});
				}
				// через 15 секунд убираем только упавшие наковальни, прежние не трогаем
				ChaosMod.later(8 * 12 + 300, () -> {
					for (BlockPos bp : anvilsAround(level, c)) {
						if (!before.contains(bp)) {
							level.setBlock(bp, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
							Fx.particles(level, Vec3.atCenterOf(bp), "minecraft:poof", 0.3, 0.02, 8);
						}
					}
				});
			}
		});
		add("poisonrain", "Ядовитый дождь", "40 секунд дождя: под открытым небом травит", Kind.BAD, 7, (s, ps) -> {
			ChaosMod.run(s.overworld(), Vec3.ZERO, "weather rain 60");
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ЯДОВИТЫЙ ДОЖДЬ!", "прячься под крышу 40 секунд");
				Voice.say(lv(p), p.position(), "haram", "Небо", "§2", "Харам! Прячься!", 1.0);
				for (int t = 20; t <= 800; t += 40) {
					ChaosMod.later(t, () -> {
						ServerLevel level = lv(p);
						if (p.isAlive() && level.isRaining() && level.canSeeSky(p.blockPosition())) {
							ChaosMod.run(level, p.position(), "effect give " + p.getStringUUID() + " poison 3 0 true");
							Fx.particles(level, p.position().add(0, 2.5, 0), "minecraft:happy_villager", 1.2, 0.01, 12);
						}
					});
				}
			}
		});
		add("firedrops", "Огненные капли", "с неба падают горящие шарики", Kind.BAD, 7, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ОГНЕННЫЕ КАПЛИ!", "бегай и не стой на месте");
				ThreadLocalRandom r = ThreadLocalRandom.current();
				for (int i = 0; i < 10; i++) {
					ChaosMod.later(i * 12, () -> {
						Vec3 at = p.position().add(r.nextDouble(-4, 4), 10, r.nextDouble(-4, 4));
						ChaosMod.run(lv(p), at, "summon small_fireball " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z)
								+ " {Motion:[0.0d,-0.9d,0.0d]}");
						Fx.soundTo(p, "minecraft:entity.blaze.shoot", 0.8, 1.0);
					});
				}
			}
		});
		add("cobweb", "Липкие сети", "ты запутаешься в паутине на 15 секунд", Kind.BAD, 5, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ЛИПКИЕ СЕТИ!", "режь паутину");
				BlockPos c = p.blockPosition();
				String box = (c.getX() - 1) + " " + c.getY() + " " + (c.getZ() - 1) + " " + (c.getX() + 1) + " " + (c.getY() + 1) + " " + (c.getZ() + 1);
				ChaosMod.run(lv(p), p.position(), "fill " + box + " minecraft:cobweb replace minecraft:air");
				ChaosMod.later(300, () -> ChaosMod.run(lv(p), p.position(), "fill " + box + " minecraft:air replace minecraft:cobweb"));
				Fx.soundTo(p, "minecraft:entity.spider.ambient", 1.5, 0.7);
			}
		});
		add("arrows", "Стрелопад", "14 стрел падают с неба", Kind.BAD, 7, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "СТРЕЛОПАД!", "прячься под крышу");
				ThreadLocalRandom r = ThreadLocalRandom.current();
				for (int i = 0; i < 14; i++) {
					ChaosMod.later(i * 7, () -> {
						Vec3 at = p.position().add(r.nextDouble(-3, 3), 12, r.nextDouble(-3, 3));
						ChaosMod.run(lv(p), at, "summon arrow " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z)
								+ " {Motion:[0.0d,-2.0d,0.0d],pickup:0b,damage:1.5d}");
					});
				}
				Fx.soundTo(p, "minecraft:entity.arrow.shoot", 1, 0.6);
			}
		});
		add("nausea", "Укачало", "тошнота и замедление на 25 секунд", Kind.BAD, 5, (s, ps) -> {
			for (ServerPlayer p : ps) {
				String who = p.getStringUUID();
				ChaosMod.announce(p, "УКАЧАЛО!", "земля уходит из-под ног");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " nausea 25 0 true");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " slowness 25 0 true");
				Voice.say(lv(p), p.position(), "pig_calm", "Желудок", "§c", "Уф, ардым... Заебал.", 0.8);
			}
		});
		add("rats", "Крысы в запасах", "половину еды в сумке съели", Kind.BAD, 7, (s, ps) -> {
			for (ServerPlayer p : ps) {
				int lost = 0;
				for (int i = 0; i < 36; i++) {
					ItemStack st = p.getInventory().getItem(i);
					if (!st.isEmpty() && st.has(net.minecraft.core.component.DataComponents.FOOD)) {
						int eat = (st.getCount() + 1) / 2;
						st.shrink(eat);
						lost += eat;
					}
				}
				ChaosMod.announce(p, "КРЫСЫ В ЗАПАСАХ!", lost == 0 ? "есть было нечего" : "съедено порций: " + lost);
				Voice.swear(lv(p), p.position(), "Крыса", "§c", 1.4);
				Fx.bad(p);
			}
		});
		add("giant", "Гигант", "ты станешь огромным до конца следующего голосования", Kind.WILD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ТЫ ГИГАНТ!", "пока не кончится следующее голосование");
				Fx.weird(p);
				Voice.say(lv(p), p.position(), "pig_angry", "Гигант", "§e", "Я большой! Хәләл!", 0.7);
				scaleUntilNextVote(p, 2.5);
			}
		});
		add("tiny", "Крошка", "ты станешь крошечным до конца следующего голосования", Kind.WILD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ТЫ КРОШКА!", "пока не кончится следующее голосование");
				Fx.weird(p);
				Voice.say(lv(p), p.position(), "sheep_salam", "Крошка", "§e", "Сәлам туганнарга! Я маленький!", 1.2);
				scaleUntilNextVote(p, 0.4);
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
		add("hunger", "Чат проголодался", "голод на 25 секунд", Kind.BAD, 7, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ЖИВОТ УРЧИТ!", "голод");
				ChaosMod.run(lv(p), p.position(), "effect give " + p.getStringUUID() + " hunger 25 3 true");
				Voice.swear(lv(p), p.position(), "Живот", "§c", 0.8);
			}
		});
		add("slow", "Тяжёлые ноги", "замедление и усталость на 20 секунд", Kind.BAD, 8, (s, ps) -> {
			for (ServerPlayer p : ps) {
				String who = p.getStringUUID();
				ChaosMod.announce(p, "ТЯЖЕЛО...", "ноги как свинец");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " slowness 20 2 true");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " mining_fatigue 20 1 true");
				Voice.say(lv(p), p.position(), "pig_calm", "Ноги", "§c", "Уф, ардым...", 0.8);
			}
		});
		add("night", "Внезапная ночь", "наступит ночь", Kind.BAD, 6, (s, ps) -> {
			ChaosMod.run(s.overworld(), Vec3.ZERO, "time set 13000");
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ВНЕЗАПНАЯ НОЧЬ!", "чат выключил свет");
			}
		});
		add("storm", "Гроза", "небо разразится грозой", Kind.BAD, 6, (s, ps) -> {
			ChaosMod.run(s.overworld(), Vec3.ZERO, "weather thunder 90");
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ГРОЗА!", "небо злится");
				Fx.soundTo(p, "minecraft:entity.lightning_bolt.thunder", 1, 1);
			}
		});
		add("creeper", "Подарок от чата", "крипер за спиной", Kind.BAD, 7, (s, ps) -> {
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

		// ---------- Хорошее (ощутимое) ----------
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
		add("heal", "Исцеление", "здоровье и сытость", Kind.GOOD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				String who = p.getStringUUID();
				ChaosMod.announce(p, "ИСЦЕЛЕНИЕ!", "как новенький");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " instant_health 1 3 true");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " saturation 5 2 true");
				Fx.good(p);
			}
		});
		add("iron", "Дар земли", "12 железных слитков и 8 угля", Kind.GOOD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ДАР ЗЕМЛИ!", "железо и уголь");
				Kit.give(p, "minecraft:iron_ingot", 12);
				Kit.give(p, "minecraft:coal", 8);
				Voice.say(lv(p), p.position(), "afarin", "Чат", "§a", "Афәрин! Работай, батыр.", 1.0);
				Fx.good(p);
			}
		});
		add("spirit", "Боевой дух", "сила и скорость на 90 секунд", Kind.GOOD, 6, (s, ps) -> {
			for (ServerPlayer p : ps) {
				String who = p.getStringUUID();
				ChaosMod.announce(p, "БОЕВОЙ ДУХ!", "сила и скорость");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " strength 90 0 true");
				ChaosMod.run(lv(p), p.position(), "effect give " + who + " speed 90 1 true");
				Fx.good(p);
			}
		});
		add("fireproof", "Огнеупор", "огнестойкость на 3 минуты", Kind.GOOD, 5, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ОГНЕУПОР!", "огонь и лава не страшны 3 минуты");
				ChaosMod.run(lv(p), p.position(), "effect give " + p.getStringUUID() + " fire_resistance 180 0 true");
				Fx.good(p);
			}
		});
		add("megahaste", "Мега-спешка", "любой блок ломается с одного удара 60 секунд", Kind.GOOD, 5, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "МЕГА-СПЕШКА!", "любой блок с одного удара 60 секунд");
				ChaosMod.run(lv(p), p.position(), "effect give " + p.getStringUUID() + " haste 60 200 true");
				Voice.say(lv(p), p.position(), "sabantuy", "Ведущий", "§a", "Сабантуй башлана! Копай!", 1.1);
				Fx.good(p);
			}
		});
		add("vision", "Зоркость", "ночное зрение на 5 минут", Kind.GOOD, 4, (s, ps) -> {
			for (ServerPlayer p : ps) {
				ChaosMod.announce(p, "ЗОРКОСТЬ!", "ночное зрение 5 минут");
				ChaosMod.run(lv(p), p.position(), "effect give " + p.getStringUUID() + " night_vision 300 0 true");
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
