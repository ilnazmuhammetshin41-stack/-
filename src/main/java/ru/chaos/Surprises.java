package ru.chaos;

import java.util.HashMap;
import java.util.Map;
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

	private static final Map<UUID, Integer> TRADES = new HashMap<>();

	private Surprises() {}

	static void register() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> TRADES.clear());

		// Торговля с жителями
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp
					&& hand == InteractionHand.MAIN_HAND) {
				EntityType<?> t = entity.getType();
				if (t == EntityType.VILLAGER || t == EntityType.WANDERING_TRADER) {
					int count = TRADES.merge(sp.getUUID(), 1, Integer::sum);
					if (count % TRADES_FOR_CULT == 0) {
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
					if (fire(sp)) pigRocket(sl, sp, entity);
				} else if (t == EntityType.SHEEP) {
					if (fire(sp)) rainbowSheep(sl, sp, entity);
				} else if (t == EntityType.COW) {
					if (fire(sp)) {
						ChaosMod.announce(sp, "КОРОВА УЛЕТАЕТ В КОСМОС!");
						ChaosMod.cowToSpace(sl, entity);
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
				ChaosMod.run(level, pp, "give " + pu + " minecraft:emerald 8");
				ChaosMod.fireworkParty(level, vp, 4);
			}
			case 1 -> {
				say(sp, "ЖИТЕЛЬ ВЫРОС ОТ ЖАДНОСТИ!");
				ChaosMod.run(level, vp, "attribute " + vu + " minecraft:scale base set 3");
				ChaosMod.later(20 * 15, () -> ChaosMod.run(level, v.position(),
						"attribute " + vu + " minecraft:scale base set 1"));
			}
			case 2 -> {
				say(sp, "ЖИТЕЛЬ УЛЕТАЕТ ПО ДЕЛАМ!");
				ChaosMod.run(level, vp, "effect give " + vu + " levitation 6 6 true");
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
				ChaosMod.run(level, sp.position(), "give " + pu + " minecraft:cooked_beef 8");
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
				ChaosMod.run(level, pp, "give " + pu + " minecraft:anvil 1");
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
				ChaosMod.run(level, sp.position(), "give " + sp.getStringUUID() + " minecraft:diamond 1");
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
}
