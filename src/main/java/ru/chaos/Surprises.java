package ru.chaos;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Сюрпризы на ОБЫЧНЫЕ действия: торговля, печка, наковальня, зачарование, цветы и т.д.
 * Каждое действие с шансом CHANCE запускает случайную глупость.
 */
final class Surprises {

	/** Шанс сюрприза на обычное действие (0.35 = 35%). Поставь 1.0, чтобы срабатывало всегда. */
	static final double CHANCE = 0.35;
	/** Минимальная пауза между сюрпризами у одного игрока (тики, 20 = 1 сек). */
	static final int PLAYER_COOLDOWN_TICKS = 100;
	/** Каждая N-я торговля с жителем вызывает Культ Magical. */
	static final int TRADES_FOR_CULT = 8;

	/** Шанс, что ударенная свинья наденет тюбетейку и пойдёт мстить. */
	static final double ANGRY_PIG_CHANCE = 0.5;
	/** Сколько секунд свинья злится. */
	static final int ANGRY_PIG_SECONDS = 15;

	private static final Map<UUID, Integer> TRADES = new HashMap<>();
	private static final Set<UUID> ANGRY = new HashSet<>();

	private Surprises() {}

	static void register() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			TRADES.clear();
			ANGRY.clear();
		});

		// Торговля с жителями
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp
					&& hand == InteractionHand.MAIN_HAND) {
				EntityType<?> t = entity.getType();
				if (t == EntityType.VILLAGER || t == EntityType.WANDERING_TRADER) {
					int count = TRADES.merge(sp.getUUID(), 1, Integer::sum);
					if (count % TRADES_FOR_CULT == 0 && Cult.enabled()) {
						Cult.start(sl, sp);
					} else if (fire(sp)) {
						villager(sl, sp, entity);
					}
				}
			}
			return InteractionResult.PASS;
		});

		// Блоки, на которые кликаем
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)
					|| hand != InteractionHand.MAIN_HAND) {
				return InteractionResult.PASS;
			}
			BlockPos pos = hit.getBlockPos();
			BlockState st = sl.getBlockState(pos);

			if (st.is(Blocks.FURNACE) || st.is(Blocks.BLAST_FURNACE) || st.is(Blocks.SMOKER)) {
				if (fire(sp)) furnace(sl, sp, pos);
			} else if (st.is(BlockTags.ANVIL)) {
				if (fire(sp)) anvil(sl, sp, pos);
			} else if (st.is(Blocks.ENCHANTING_TABLE)) {
				if (fire(sp)) enchanting(sl, sp, pos);
			} else if (st.is(Blocks.BREWING_STAND)) {
				if (fire(sp)) brewing(sl, sp);
			} else if (st.is(Blocks.CHEST) || st.is(Blocks.TRAPPED_CHEST) || st.is(Blocks.BARREL)
					|| st.is(Blocks.ENDER_CHEST)) {
				if (fire(sp)) chest(sl, sp, pos);
			} else if (st.is(BlockTags.BEDS)) {
				if (fire(sp)) bed(sl, sp);
			} else if (st.is(BlockTags.DOORS)) {
				if (fire(sp)) door(sl, sp, pos);
			} else if (st.is(BlockTags.BUTTONS) || st.is(Blocks.LEVER)) {
				if (fire(sp)) button(sl, sp, pos);
			} else if (st.is(Blocks.CRAFTING_TABLE)) {
				if (fire(sp)) craftingOpen(sl, sp, pos);
			}
			return InteractionResult.PASS;
		});

		// Ломаем цветочки
		PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, be) -> {
			if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp
					&& state.is(BlockTags.FLOWERS)) {
				if (ThreadLocalRandom.current().nextDouble() < 0.6) {
					flower(sl, sp, pos, state);
				}
			}
		});

		// Бьём животных
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
				EntityType<?> t = entity.getType();
				if (t == EntityType.PIG) {
					if (entity instanceof Mob pig && !ANGRY.contains(pig.getUUID())
							&& ThreadLocalRandom.current().nextDouble() < ANGRY_PIG_CHANCE) {
						angryPig(sl, sp, pig);
					} else if (fire(sp)) {
						pigRocket(sl, sp, entity);
					}
				} else if (t == EntityType.SHEEP) {
					// первый удар по каждой овце срабатывает всегда
					if (Mobs.firstHit(entity) || fire(sp)) {
						if (ThreadLocalRandom.current().nextBoolean() && sp.getVehicle() == null) {
							sheepRevenge(sl, sp, entity);
						} else {
							rainbowSheep(sl, sp, entity);
						}
					}
				} else if (t == EntityType.COW) {
					// корова подкупает чаем; первый удар по каждой корове срабатывает всегда
					if (Mobs.firstHit(entity) || fire(sp)) {
						Mobs.cowTea(sl, sp, entity);
					}
				}
			}
			return InteractionResult.PASS;
		});
	}

	private static boolean fire(ServerPlayer sp) {
		return ThreadLocalRandom.current().nextDouble() < CHANCE
				&& ChaosMod.offCooldown(sp.getUUID(), PLAYER_COOLDOWN_TICKS);
	}

	private static String xyz(Vec3 v) {
		return ChaosMod.n(v.x) + " " + ChaosMod.n(v.y) + " " + ChaosMod.n(v.z);
	}

	private static void say(ServerPlayer sp, String text) {
		ChaosMod.announce(sp, text);
	}

	// ====== Жители ======

	private static void villager(ServerLevel level, ServerPlayer sp, Entity v) {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		Vec3 vp = v.position();
		Vec3 pp = sp.position();
		String vu = v.getStringUUID();
		String pu = sp.getStringUUID();

		switch (r.nextInt(6)) {
			case 0 -> {
				say(sp, "ЖИТЕЛЬ В ШОКЕ ОТ ТВОЕЙ ЩЕДРОСТИ. СКИДКА!");
				Kit.give(sp, "minecraft:emerald", 8);
				ChaosMod.fireworkParty(level, vp, 4);
			}
			case 1 -> {
				say(sp, "ЖИТЕЛЬ ВЫРОС ОТ ЖАДНОСТИ!");
				ChaosMod.run(level, vp, "attribute " + vu + " minecraft:scale base set 3");
				Fx.particles(level, vp.add(0, 1, 0), "minecraft:explosion", 1, 0, 3);
				Fx.sound(level, vp, "minecraft:entity.ravager.roar", 2, 1.4);
				Voice.swear(level, vp, "Огромный житель", "§2", 0.7);
				ChaosMod.later(20 * 15, () -> ChaosMod.run(level, v.position(),
						"attribute " + vu + " minecraft:scale base set 1"));
			}
			case 2 -> {
				say(sp, "ЖИТЕЛЬ УЛЕТАЕТ ПО ДЕЛАМ!");
				ChaosMod.run(level, vp, "effect give " + vu + " levitation 6 6 true");
				Fx.trail(level, vu, "minecraft:firework", 120, 3);
				Fx.trail(level, vu, "minecraft:happy_villager", 120, 1);
				Fx.sound(level, vp, "minecraft:entity.villager.celebrate", 2, 1.3);
				Voice.say(level, vp, "salam", "Житель", "§2", "Сәлам туганнарга! Я по делам!", 1.15);
				ChaosMod.later(130, () -> ChaosMod.run(level, v.position(),
						"effect give " + vu + " slow_falling 30 0 true"));
			}
			case 3 -> {
				say(sp, "ВЫ ПОМЕНЯЛИСЬ МЕСТАМИ!");
				ChaosMod.run(level, pp, "tp " + pu + " " + xyz(vp));
				ChaosMod.run(level, vp, "tp " + vu + " " + xyz(pp));
			}
			case 4 -> {
				say(sp, "ЖИТЕЛЬ ВЗБЕСИЛСЯ!");
				Voice.swear(level, vp, "Бешеный житель", "§2", 1.1);
				ChaosMod.golemBarrage(level, v, sp);
			}
			default -> {
				say(sp, "ТОРГОВЕЦ ЧТО-ТО ЗАДУМАЛ...");
				ChaosMod.run(level, vp, "summon lightning_bolt " + xyz(vp));
			}
		}
	}

	// ====== Печка ======

	private static void furnace(ServerLevel level, ServerPlayer sp, BlockPos pos) {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		Vec3 c = Vec3.atCenterOf(pos).add(0, 1, 0);
		String pu = sp.getStringUUID();

		switch (r.nextInt(4)) {
			case 0 -> {
				say(sp, "ПЕЧКА ЧИХНУЛА!");
				ChaosMod.run(level, sp.position(), "effect give " + pu + " levitation 1 25 true");
				ChaosMod.fireworkParty(level, c, 6);
			}
			case 1 -> {
				say(sp, "ИЗ ПЕЧКИ ВЫЛЕЗЛИ ЖУКИ!");
				for (int i = 0; i < 4; i++) {
					ChaosMod.run(level, c, "summon silverfish " + xyz(c));
				}
			}
			case 2 -> {
				say(sp, "ПЕЧКА ПЛЮНУЛА ОГНЁМ!");
				Vec3 f = sp.position();
				ChaosMod.run(level, f, "setblock " + (int) Math.floor(f.x) + " " + (int) Math.floor(f.y) + " "
						+ (int) Math.floor(f.z) + " minecraft:fire keep");
			}
			default -> {
				say(sp, "ПЕЧКА ПОКОРМИЛА ТЕБЯ!");
				Kit.give(sp, "minecraft:cooked_beef", 8);
			}
		}
	}

	// ====== Наковальня ======

	private static void anvil(ServerLevel level, ServerPlayer sp, BlockPos pos) {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		Vec3 pp = sp.position();
		String pu = sp.getStringUUID();

		switch (r.nextInt(4)) {
			case 0 -> {
				say(sp, "НАКОВАЛЬНЯ С НЕБА!");
				Vec3 a = pp.add(0, 12, 0);
				ChaosMod.run(level, a, "summon falling_block " + xyz(a)
						+ " {BlockState:{Name:\"minecraft:anvil\"},HurtEntities:1b,FallHurtAmount:2.0f,FallHurtMax:40,Time:1}");
			}
			case 1 -> {
				say(sp, "НАКОВАЛЬНЯ: ТЫ НЕ ПРОЙДЁШЬ!");
				ChaosMod.run(level, pp, "effect give " + pu + " slowness 6 5 true");
				ChaosMod.fireworkParty(level, Vec3.atCenterOf(pos).add(0, 1, 0), 5);
			}
			case 2 -> {
				say(sp, "ПОЛЕТЕЛИ!");
				ChaosMod.run(level, pp, "effect give " + pu + " levitation 3 10 true");
			}
			default -> {
				say(sp, "ТЕБЕ ПОДАРИЛИ НАКОВАЛЬНЮ. ТЯЖЕЛО!");
				Kit.give(sp, "minecraft:anvil", 1);
				ChaosMod.run(level, pp, "effect give " + pu + " slowness 20 2 true");
			}
		}
	}

	// ====== Стол зачарований ======

	private static void enchanting(ServerLevel level, ServerPlayer sp, BlockPos pos) {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		Vec3 c = Vec3.atCenterOf(pos).add(0, 1, 0);
		Vec3 pp = sp.position();
		String pu = sp.getStringUUID();

		switch (r.nextInt(5)) {
			case 0 -> {
				say(sp, "НАХЛЫНУЛИ ЗНАНИЯ!");
				ChaosMod.run(level, pp, "xp add " + pu + " 30 levels");
			}
			case 1 -> {
				say(sp, "ГОЛОВА КРУЖИТСЯ...");
				ChaosMod.run(level, pp, "effect give " + pu + " nausea 10 0 true");
				ChaosMod.run(level, pp, "effect give " + pu + " glowing 10 0 true");
			}
			case 2 -> {
				say(sp, "ИЗ КНИГ ВЫЛЕТЕЛИ ДУШИ!");
				for (int i = 0; i < 3; i++) {
					ChaosMod.run(level, c, "summon allay " + xyz(c));
				}
			}
			case 3 -> {
				say(sp, "СТОЛ ЗАМИНИРОВАН...");
				ChaosMod.run(level, c, "summon tnt " + xyz(c) + " {fuse:60s}");
			}
			default -> {
				say(sp, "ТЬМА НАСТУПАЕТ.");
				ChaosMod.run(level, pp, "effect give " + pu + " darkness 10 0 true");
			}
		}
	}

	// ====== Зельеварка ======

	private static final String[] POTION_EFFECTS = {
			"speed", "jump_boost", "night_vision", "glowing", "levitation",
			"slow_falling", "invisibility", "haste", "hero_of_the_village"
	};

	private static void brewing(ServerLevel level, ServerPlayer sp) {
		String effect = POTION_EFFECTS[ThreadLocalRandom.current().nextInt(POTION_EFFECTS.length)];
		say(sp, "ВАРЕВО ПО ИМЕНИ СЮРПРИЗ: " + effect.toUpperCase());
		ChaosMod.run(level, sp.position(), "effect give " + sp.getStringUUID() + " " + effect + " 20 2 true");
	}

	// ====== Сундуки ======

	private static void chest(ServerLevel level, ServerPlayer sp, BlockPos pos) {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		Vec3 c = Vec3.atCenterOf(pos).add(0, 1, 0);

		switch (r.nextInt(3)) {
			case 0 -> {
				say(sp, "МИМИК!!!");
				for (int i = 0; i < 3; i++) {
					ChaosMod.run(level, c, "summon silverfish " + xyz(c));
				}
			}
			case 1 -> {
				say(sp, "СЮРПРИЗ-КОРОБКА!");
				ChaosMod.fireworkParty(level, c, 8);
			}
			default -> {
				say(sp, "ПОДАРОК ОТ СУНДУКА!");
				Kit.give(sp, "minecraft:diamond", 1);
			}
		}
	}

	// ====== Кровать, дверь, кнопки, верстак ======

	private static void bed(ServerLevel level, ServerPlayer sp) {
		say(sp, "КРОВАТЬ-БАТУТ!");
		String pu = sp.getStringUUID();
		ChaosMod.run(level, sp.position(), "effect give " + pu + " jump_boost 15 12 true");
		ChaosMod.run(level, sp.position(), "effect give " + pu + " slow_falling 20 0 true");
	}

	private static void door(ServerLevel level, ServerPlayer sp, BlockPos pos) {
		say(sp, "ДВЕРЬ: ТУК-ТУК! КТО ТАМ?");
		Vec3 c = Vec3.atCenterOf(pos);
		ChaosMod.run(level, c, "playsound minecraft:entity.villager.no master @a " + xyz(c) + " 1 0.6");
		ChaosMod.run(level, c, "playsound minecraft:entity.ghast.scream master @a " + xyz(c) + " 0.6 1.5");
	}

	private static void button(ServerLevel level, ServerPlayer sp, BlockPos pos) {
		say(sp, "ЗАПУСК!");
		ChaosMod.fireworkParty(level, Vec3.atCenterOf(pos).add(0, 1, 0), 3);
	}

	private static void craftingOpen(ServerLevel level, ServerPlayer sp, BlockPos pos) {
		say(sp, "ВЕРСТАК: НЕ ТРОГАЙ МЕНЯ!");
		ChaosMod.run(level, sp.position(), "effect give " + sp.getStringUUID() + " nausea 5 0 true");
	}

	// ====== Цветочки ======

	private static void flower(ServerLevel level, ServerPlayer sp, BlockPos pos, BlockState state) {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		Vec3 c = Vec3.atCenterOf(pos);

		switch (r.nextInt(4)) {
			case 0 -> {
				say(sp, "ТЫ ЧТО, ЦВЕТОЧЕК СЛОМАЛ?! РОЙ!");
				for (int i = 0; i < 4; i++) {
					ChaosMod.run(level, c, "summon bee " + xyz(c.add(0, 1, 0)));
				}
			}
			case 1 -> {
				say(sp, "ЦВЕТОК ВОСКРЕС!");
				level.setBlock(pos, state, 3);
				ChaosMod.fireworkParty(level, c, 4);
			}
			case 2 -> {
				say(sp, "ЦВЕТОК ПРОКЛЯЛ ТЕБЯ!");
				ChaosMod.run(level, sp.position(), "effect give " + sp.getStringUUID() + " levitation 3 6 true");
			}
			default -> {
				say(sp, "ЦВЕТОЧНЫЙ САЛЮТ!");
				ChaosMod.fireworkParty(level, c, 10);
			}
		}
	}

	// ====== Животные ======

	private static void pigRocket(ServerLevel level, ServerPlayer sp, Entity pig) {
		say(sp, "СВИНЬЯ-РАКЕТА!");
		ChaosMod.run(level, pig.position(), "effect give " + pig.getStringUUID() + " levitation 6 15 true");
		ChaosMod.fireworkParty(level, pig.position(), 3);
	}

	private static void rainbowSheep(ServerLevel level, ServerPlayer sp, Entity sheep) {
		say(sp, "РАДУЖНАЯ ОВЦА!");
		ChaosMod.run(level, sheep.position(), "data merge entity " + sheep.getStringUUID() + " {CustomName:\"jeb_\"}");
	}

	// ====== Злая свинья в тюбетейке ======

	private static void angryPig(ServerLevel level, ServerPlayer target, Mob pig) {
		UUID pigId = pig.getUUID();
		ANGRY.add(pigId);
		String pu = pig.getStringUUID();
		String who = target.getStringUUID();

		ChaosMod.announce(target, "СВИНЬЯ В ЯРОСТИ!", "она надела тюбетейку...");
		Voice.say(level, pig.position(), "pig_angry", "Свинья в тюбетейке", "§d",
				"Авызыңны шакылдатып сөгәм! Хәләлне күрсәтәм мин сиңа, сучка!", 1);
		Fx.particles(level, pig.position().add(0, 1, 0), "minecraft:angry_villager", 0.5, 0.1, 12);
		Fx.sound(level, pig.position(), "minecraft:entity.ravager.roar", 1.5, 1.8);
		ChaosMod.run(level, pig.position(), "effect give " + pu + " speed " + ANGRY_PIG_SECONDS + " 2 true");

		// тюбетейка: зелёная шапочка с золотой вышивкой (два блок-дисплея, едут за головой)
		UUID cap = UUID.randomUUID();
		UUID trim = UUID.randomUUID();
		Vec3 p0 = pig.position();
		String at = ChaosMod.n(p0.x) + " " + ChaosMod.n(p0.y) + " " + ChaosMod.n(p0.z);
		ChaosMod.run(level, p0, "summon block_display " + at + " {UUID:" + ChaosMod.uuidNbt(cap)
				+ ",teleport_duration:2,block_state:{Name:\"minecraft:green_concrete\"},"
				+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
				+ "scale:[0.56f,0.2f,0.56f],translation:[-0.28f,0f,-0.28f]}}");
		ChaosMod.run(level, p0, "summon block_display " + at + " {UUID:" + ChaosMod.uuidNbt(trim)
				+ ",teleport_duration:2,block_state:{Name:\"minecraft:gold_block\"},"
				+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
				+ "scale:[0.6f,0.06f,0.6f],translation:[-0.3f,0f,-0.3f]}}");

		int total = ANGRY_PIG_SECONDS * 20;
		final long[] lastBite = {0};
		for (int t = 0; t < total; t += 2) {
			final int tick = t;
			ChaosMod.later(t, () -> {
				if (!pig.isAlive()) {
					return;
				}
				// шапка на голове
				double yaw = Math.toRadians(pig.getYRot());
				double fx = -Math.sin(yaw) * 0.55;
				double fz = Math.cos(yaw) * 0.55;
				Vec3 head = pig.position().add(fx, 0.82, fz);
				String hp = ChaosMod.n(head.x) + " " + ChaosMod.n(head.y) + " " + ChaosMod.n(head.z);
				ChaosMod.run(level, head, "tp " + cap + " " + hp + " " + ChaosMod.n(pig.getYRot()) + " 0");
				ChaosMod.run(level, head, "tp " + trim + " " + ChaosMod.n(head.x) + " " + ChaosMod.n(head.y + 0.03) + " "
						+ ChaosMod.n(head.z) + " " + ChaosMod.n(pig.getYRot()) + " 0");

				if (!target.isAlive() || target.level() != level) {
					return;
				}
				// погоня
				if (tick % 6 == 0) {
					pig.getNavigation().moveTo(target.getX(), target.getY(), target.getZ(), 2.0);
				}
				// укус: полсердечка
				if (pig.distanceToSqr(target) < 2.6 && ChaosMod.now - lastBite[0] >= 20) {
					lastBite[0] = ChaosMod.now;
					ChaosMod.run(level, target.position(), "damage " + who + " 1 minecraft:mob_attack by " + pu);
					Fx.sound(level, pig.position(), "minecraft:entity.pig.hurt", 1.5, 0.6);
					Fx.particles(level, target.position().add(0, 1, 0), "minecraft:angry_villager", 0.4, 0.1, 3);
				}
				// ругань каждые 5 секунд
				if (tick > 0 && tick % 100 == 0) {
					Voice.swear(level, pig.position(), "Свинья в тюбетейке", "§d", 1.2);
				}
			});
		}

		// успокоилась
		ChaosMod.later(total, () -> {
			ANGRY.remove(pigId);
			ChaosMod.run(level, Vec3.ZERO, "kill " + cap);
			ChaosMod.run(level, Vec3.ZERO, "kill " + trim);
			if (!pig.isAlive()) {
				return;
			}
			pig.getNavigation().stop();
			ChaosMod.run(level, pig.position(), "effect clear " + pu);
			Voice.say(level, pig.position(), "pig_calm", "Свинья в тюбетейке", "§d", "Уф, ардым... Заебал.", 1);
			Fx.particles(level, pig.position().add(0, 1, 0), "minecraft:cloud", 0.4, 0.02, 15);
			Fx.sound(level, pig.position(), "minecraft:entity.pig.ambient", 1.5, 0.6);
			String near = "@a[x=" + ChaosMod.n(pig.getX()) + ",y=" + ChaosMod.n(pig.getY()) + ",z=" + ChaosMod.n(pig.getZ())
					+ ",distance=..24]";
			Fx.title(level, near, Fx.colored("Уф, ардым...", "light_purple", true), Fx.colored("свинья устала и сняла тюбетейку", "gray", false), 40);
		});
	}

	// ====== Месть овцы: лодка, поршень и свечка ======

	private static String at(Vec3 v) {
		return ChaosMod.n(v.x) + " " + ChaosMod.n(v.y) + " " + ChaosMod.n(v.z);
	}

	private static void sheepRevenge(ServerLevel level, ServerPlayer sp, Entity sheep) {
		Vec3 pos = sp.position();
		String who = sp.getStringUUID();
		String su = sheep.getStringUUID();

		// куда смотрит игрок (по сторонам света)
		Vec3 look = sp.getLookAngle();
		int dx = 0;
		int dz = 0;
		String facing;
		if (Math.abs(look.x) > Math.abs(look.z)) {
			dx = look.x > 0 ? 1 : -1;
			facing = dx > 0 ? "east" : "west";
		} else {
			dz = look.z > 0 ? 1 : -1;
			facing = dz > 0 ? "south" : "north";
		}

		final int fdx = dx;
		final int fdz = dz;
		ChaosMod.announce(sp, "МЕСТЬ ОВЦЫ!", "5 секунд поршня");
		Voice.swear(level, sheep.position(), "Обиженная овца", "§f", 1.4);
		ChaosMod.run(level, sheep.position(), "data merge entity " + su + " {NoAI:1b}");

		// лодка
		UUID boat = UUID.randomUUID();
		ChaosMod.run(level, pos, "summon oak_boat " + ChaosMod.n(pos.x) + " " + ChaosMod.n(pos.y) + " " + ChaosMod.n(pos.z)
				+ " {UUID:" + ChaosMod.uuidNbt(boat) + ",Rotation:[" + ChaosMod.n(sp.getYRot()) + "f,0f]}");
		ChaosMod.run(level, pos, "ride " + who + " mount " + boat);
		Fx.particles(level, pos, "minecraft:poof", 0.8, 0.05, 20);

		// поршень сзади (смотрит на игрока), на его головке крепится стержень Края: оба ездят вместе
		Vec3 b0 = pos.add(-dx * 3.5 - 0.5, 0.15, -dz * 3.5 - 0.5);
		UUID piston = UUID.randomUUID();
		UUID head = UUID.randomUUID();
		UUID candle = UUID.randomUUID(); // стержень Края (имя переменной осталось от первой версии)
		ChaosMod.run(level, b0, "summon block_display " + at(b0) + " {UUID:" + ChaosMod.uuidNbt(piston)
				+ ",block_state:{Name:\"minecraft:piston\",Properties:{facing:\"" + facing + "\",extended:\"true\"}}}");
		Vec3 h0 = b0.add(dx, 0, dz);
		ChaosMod.run(level, h0, "summon block_display " + at(h0) + " {UUID:" + ChaosMod.uuidNbt(head)
				+ ",block_state:{Name:\"minecraft:piston_head\",Properties:{facing:\"" + facing + "\",type:\"normal\",short:\"false\"}},"
				+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[1f,1f,1f],"
				+ "translation:[" + ChaosMod.n(-dx * 0.5) + "f,0f," + ChaosMod.n(-dz * 0.5) + "f]}}");
		Vec3 r0 = b0.add(dx * 2, 0, dz * 2);
		ChaosMod.run(level, r0, "summon block_display " + at(r0) + " {UUID:" + ChaosMod.uuidNbt(candle)
				+ ",block_state:{Name:\"minecraft:end_rod\",Properties:{facing:\"" + facing + "\"}},"
				+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[1f,1f,1f],"
				+ "translation:[" + ChaosMod.n(-dx * 0.5) + "f,0f," + ChaosMod.n(-dz * 0.5) + "f]}}");
		Vec3 cBase = b0;

		// овечка рядом и смотрит
		Vec3 side = pos.add(dz * 1.8, 0, -dx * 1.8);
		ChaosMod.run(level, side, "tp " + su + " " + ChaosMod.n(side.x) + " " + ChaosMod.n(side.y) + " " + ChaosMod.n(side.z)
				+ " facing entity " + who);

		String near = "@a[x=" + ChaosMod.n(pos.x) + ",y=" + ChaosMod.n(pos.y) + ",z=" + ChaosMod.n(pos.z) + ",distance=..24]";
		for (int t = 4; t < 104; t += 4) {
			final boolean push = (t / 4) % 2 == 1;
			ChaosMod.later(t, () -> {
				double off = push ? 0 : -0.5;
				String tr = "{start_interpolation:0,interpolation_duration:3,transformation:{left_rotation:[0f,0f,0f,1f],"
						+ "right_rotation:[0f,0f,0f,1f],scale:[1f,1f,1f],translation:["
						+ ChaosMod.n(fdx * off) + "f,0f," + ChaosMod.n(fdz * off) + "f]}}";
				ChaosMod.run(level, cBase, "data merge entity " + head + " " + tr);
				ChaosMod.run(level, cBase, "data merge entity " + candle + " " + tr);
				Fx.sound(level, cBase, push ? "minecraft:block.piston.extend" : "minecraft:block.piston.contract", 0.8, 1.2);
			});
		}
		ChaosMod.later(20, () -> Fx.title(level, near, Fx.rainbow("ТУК-ТУК-ТУК", true), Fx.colored("овца отомщена", "gray", false), 50));

		ChaosMod.later(108, () -> {
			ChaosMod.run(level, Vec3.ZERO, "kill " + piston);
			ChaosMod.run(level, Vec3.ZERO, "kill " + head);
			ChaosMod.run(level, Vec3.ZERO, "kill " + candle);
			ChaosMod.run(level, Vec3.ZERO, "ride " + who + " dismount");
			ChaosMod.run(level, Vec3.ZERO, "kill " + boat);
			ChaosMod.run(level, sheep.position(), "data merge entity " + su + " {NoAI:0b,Color:"
					+ ThreadLocalRandom.current().nextInt(16) + "b}");
			Fx.particles(level, sheep.position().add(0, 1, 0), "minecraft:heart", 0.4, 0.1, 8);
			Voice.say(level, sheep.position(), "sheep_salam", "Довольная овца", "§f", "Сәлам туганнарга!", 1);
		});
	}
}
