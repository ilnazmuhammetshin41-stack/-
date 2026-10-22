package ru.chaos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Сабантуй: 4 разные игры, каждая выпадает один раз в случайном порядке. Победа — два предмета
 * божественного сета (на последней ещё обсидиан и огниво). Таймер запускается заново только
 * после победы. Проигрыш — утешительный эчпочмак и повтор через полторы минуты.
 */
final class Sabantuy {

	/** Первый Сабантуй через (тики): 10 минут. */
	static final int FIRST_DELAY = 20 * 60 * 10;
	/** Следующий Сабантуй после победы в игре через (тики): 10 минут. */
	static final int REPEAT = 20 * 60 * 10;
	/** После проигрыша следующая попытка через (тики). */
	static final int RETRY = 20 * 90;

	private enum Kind {
		SACK("Бег в мешках", "Капчык белән йөгерү: пропрыгай 20 блоков!", 25),
		POT("Разбей горшок", "Чүлмәк вату: найди горшок вслепую по звуку и разбей!", 25),
		POLE("Столб с петухом", "Баганага менү: залезь на столб к петуху!", 30),
		KURASH("Көрәш", "Борьба: ударь Батыра 10 раз, пока он не уложил тебя!", 20);

		final String title;
		final String rules;
		final int seconds;

		Kind(String title, String rules, int seconds) {
			this.title = title;
			this.rules = rules;
			this.seconds = seconds;
		}
	}

	private static final class Contest {
		Kind kind;
		long endAt;
		boolean started;
		Vec3 start;
		BlockPos target;
		UUID entity;
		int hits;
		/** Тестовый запуск: без призов и без записи прогресса. */
		boolean test;
	}

	private static final Map<UUID, Long> NEXT_AT = new HashMap<>();
	private static final Map<UUID, Contest> ACTIVE = new HashMap<>();

	private Sabantuy() {}

	static boolean busy(ServerPlayer p) {
		return ACTIVE.containsKey(p.getUUID());
	}

	static void register() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			NEXT_AT.clear();
			ACTIVE.clear();
		});
		ServerTickEvents.END_SERVER_TICK.register(Sabantuy::tick);

		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (player instanceof ServerPlayer sp) {
				Contest c = ACTIVE.get(sp.getUUID());
				if (c != null && c.started && c.kind == Kind.KURASH && entity.getUUID().equals(c.entity)) {
					c.hits++;
					ServerLevel sl = (ServerLevel) level;
					Fx.particles(sl, entity.position().add(0, 1.5, 0), "minecraft:crit", 0.4, 0.3, 15);
					Fx.sound(sl, entity.position(), "minecraft:entity.player.attack.strong", 1, 0.8 + c.hits * 0.05);
					ChaosMod.hint(sp, "§6§lКөрәш: §f" + c.hits + "/10");
					return InteractionResult.FAIL;
				}
			}
			return InteractionResult.PASS;
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
				dispatcher.register(Commands.literal("sabantuy")
						.executes(ctx -> {
							start(ctx.getSource().getPlayerOrException());
							return 1;
						})
						.then(testCommand())
						.then(Commands.literal("prize").executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayerOrException();
							if (Gear.allDone(p)) {
								ChaosMod.hint(p, "§cВсе призы уже получены (/sabantuy reset сбросит)");
								return 0;
							}
							int stage = Gear.wonCount(p);
							Gear.markWon(p, "manual" + stage);
							Gear.giveStage(p, stage);
							return 1;
						}))
						.then(Commands.literal("reset").executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayerOrException();
							Gear.reset(p);
							NEXT_AT.put(p.getUUID(), ChaosMod.now + FIRST_DELAY);
							p.sendSystemMessage(Component.literal("§aПрогресс Сабантуя сброшен. Таймер: 10 минут."));
							return 1;
						}))
						.then(Commands.literal("status").executes(ctx -> {
							status(ctx.getSource().getPlayerOrException());
							return 1;
						}))
						.then(Commands.literal("gear").executes(ctx -> {
							Gear.giveAll(ctx.getSource().getPlayerOrException());
							return 1;
						}))));
	}

	/** /sabantuy test <sack|pot|pole|kurash>: запустить игру для проверки, без призов. */
	private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> testCommand() {
		var test = Commands.literal("test");
		for (Kind k : Kind.values()) {
			test.then(Commands.literal(k.name().toLowerCase()).executes(ctx -> {
				ServerPlayer p = ctx.getSource().getPlayerOrException();
				if (busy(p)) {
					ChaosMod.hint(p, "§cСабантуй уже идёт");
					return 0;
				}
				return start(p, k, true) ? 1 : 0;
			}));
		}
		return test;
	}

	private static void status(ServerPlayer p) {
		StringBuilder sb = new StringBuilder("§6Сабантуй: §fпройдено " + Gear.wonCount(p) + " из " + Gear.STAGES + ". ");
		for (Kind k : Kind.values()) {
			sb.append(Gear.hasWon(p, k.name()) ? "§a✔ " : "§7· ").append(k.title).append("  ");
		}
		Long next = NEXT_AT.get(p.getUUID());
		if (Gear.allDone(p)) {
			sb.append("§aВсё получено.");
		} else if (next != null && next > ChaosMod.now) {
			long sec = (next - ChaosMod.now) / 20;
			sb.append("§eСледующая игра через ").append(sec / 60).append(":").append(String.format("%02d", sec % 60));
		}
		p.sendSystemMessage(Component.literal(sb.toString()));
	}

	private static void tick(MinecraftServer server) {
		long now = ChaosMod.now;
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			UUID id = p.getUUID();
			Contest c = ACTIVE.get(id);
			if (c != null) {
				if (now % 5 == 0) {
					update(p, c);
				}
				continue;
			}
			if (Gear.allDone(p)) {
				continue;
			}
			Long next = NEXT_AT.get(id);
			if (next == null) {
				NEXT_AT.put(id, now + FIRST_DELAY);
			} else if (now >= next) {
				start(p);
			} else if (next - now == 20 * 30) {
				ChaosMod.hint(p, "§a§lСабантуй через 30 секунд! Готовься, батыр!");
			}
		}
	}

	/** Начать следующую игру Сабантуя (случайную из ещё не пройденных). */
	static void start(ServerPlayer p) {
		if (busy(p) || !p.isAlive()) {
			return;
		}
		if (Gear.allDone(p)) {
			ChaosMod.hint(p, "§aВсе призы Сабантуя уже получены");
			return;
		}
		if (!start(p, null, false)) {
			// нет места перед игроком для оставшихся игр — попробуем позже
			NEXT_AT.put(p.getUUID(), ChaosMod.now + 20 * 30);
		}
	}

	/** kind == null: выбрать случайную непройденную. Возвращает false, если запуск не удался. */
	private static boolean start(ServerPlayer p, Kind forced, boolean test) {
		ServerLevel level = (ServerLevel) p.level();
		Contest c = new Contest();
		c.test = test;
		BlockPos spot = freeSpotAhead(level, p);
		c.target = spot;
		if (forced != null) {
			c.kind = forced;
		} else {
			List<Kind> left = new ArrayList<>();
			for (Kind k : Kind.values()) {
				boolean needsSpot = k == Kind.POT || k == Kind.POLE;
				if (!Gear.hasWon(p, k.name()) && (!needsSpot || spot != null)) {
					left.add(k);
				}
			}
			if (left.isEmpty()) {
				return false;
			}
			c.kind = left.get(ThreadLocalRandom.current().nextInt(left.size()));
		}
		if ((c.kind == Kind.POT || c.kind == Kind.POLE) && spot == null) {
			ChaosMod.hint(p, "§cНужно свободное место в 3–5 блоках перед тобой");
			return false;
		}
		c.start = p.position();
		ACTIVE.put(p.getUUID(), c);

		String label = test ? "ТЕСТ" : "ИГРА " + (Gear.wonCount(p) + 1) + " ИЗ " + Gear.STAGES;
		Fx.title(level, p.getStringUUID(), Fx.rainbow("САБАНТУЙ!", true), Fx.colored(c.kind.title + " (" + label.toLowerCase() + ")", "green", true), 50);
		p.sendSystemMessage(Component.literal("§a§l✦ САБАНТУЙ! ✦ §r§7[" + label + "] §e" + c.kind.title + " §7— " + c.kind.rules));
		Voice.say(level, p.position(), "sabantuy", "Ведущий Сабантуя", "§a", "Сабантуй башлана! " + c.kind.rules);
		Fx.soundTo(p, "chaosmod:music.cult_dance", 0.8, 1);
		ChaosMod.fireworkParty(level, p.position(), 5);

		// 3 секунды на подготовку
		ChaosMod.later(60, () -> begin(p, c));
		return true;
	}

	/** Свободная клетка с полом в 3–5 блоках перед игроком. */
	private static BlockPos freeSpotAhead(ServerLevel level, ServerPlayer p) {
		Vec3 look = p.getLookAngle();
		double len = Math.sqrt(look.x * look.x + look.z * look.z);
		if (len < 0.01) {
			return null;
		}
		for (int d = 5; d >= 3; d--) {
			BlockPos bp = BlockPos.containing(p.getX() + look.x / len * d, p.getY(), p.getZ() + look.z / len * d);
			if (level.getBlockState(bp).isAir() && level.getBlockState(bp.above()).isAir()
					&& !level.getBlockState(bp.below()).isAir()) {
				return bp;
			}
		}
		return null;
	}

	private static void begin(ServerPlayer p, Contest c) {
		if (!p.isAlive() || p.isRemoved()) {
			ACTIVE.remove(p.getUUID());
			return;
		}
		ServerLevel level = (ServerLevel) p.level();
		String who = p.getStringUUID();
		c.started = true;
		c.start = p.position();
		c.endAt = ChaosMod.now + c.kind.seconds * 20L;
		Fx.title(level, who, Fx.rainbow("ПОЕХАЛИ!", true), Fx.colored(c.kind.rules, "yellow", false), 30);
		Fx.soundTo(p, "minecraft:event.raid.horn", 1, 1.3);

		switch (c.kind) {
			case SACK -> {
				ChaosMod.run(level, c.start, "effect give " + who + " jump_boost " + c.kind.seconds + " 2 true");
				ChaosMod.run(level, c.start, "effect give " + who + " slowness " + c.kind.seconds + " 2 true");
			}
			case POT -> {
				BlockPos t = c.target;
				ChaosMod.run(level, Vec3.atCenterOf(t), "setblock " + t.getX() + " " + t.getY() + " " + t.getZ() + " minecraft:decorated_pot keep");
				ChaosMod.run(level, c.start, "effect give " + who + " blindness " + c.kind.seconds + " 0 true");
				ChaosMod.run(level, c.start, "give " + who + " minecraft:stick[custom_name={text:\"Палка Сабантуя\",color:\"gold\",italic:false}] 1");
			}
			case POLE -> {
				BlockPos t = c.target;
				ChaosMod.run(level, Vec3.atCenterOf(t), "fill " + t.getX() + " " + t.getY() + " " + t.getZ() + " " + t.getX() + " "
						+ (t.getY() + 7) + " " + t.getZ() + " minecraft:scaffolding replace air");
				Vec3 top = Vec3.atBottomCenterOf(t.above(8));
				c.entity = UUID.randomUUID();
				ChaosMod.run(level, top, "summon chicken " + ChaosMod.n(top.x) + " " + ChaosMod.n(top.y) + " " + ChaosMod.n(top.z)
						+ " {UUID:" + ChaosMod.uuidNbt(c.entity) + ",NoAI:1b,Invulnerable:1b,CustomName:\"Әтәч\",CustomNameVisible:1b}");
			}
			case KURASH -> {
				Vec3 look = p.getLookAngle();
				double len = Math.max(0.01, Math.sqrt(look.x * look.x + look.z * look.z));
				Vec3 at = c.start.add(look.x / len * 2.5, 0, look.z / len * 2.5);
				c.entity = UUID.randomUUID();
				ChaosMod.run(level, at, "summon villager " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z)
						+ " {UUID:" + ChaosMod.uuidNbt(c.entity) + ",NoAI:1b,Invulnerable:1b,"
						+ "CustomName:\"Батыр Сабантуя\",CustomNameVisible:1b,"
						+ "attributes:[{id:\"minecraft:scale\",base:1.5d}]}");
				ChaosMod.run(level, at, "execute as " + c.entity + " at @s run tp @s ~ ~ ~ facing entity " + who);
				Voice.swear(level, at, "Батыр Сабантуя", "§6", 0.8);
			}
		}
	}

	private static void update(ServerPlayer p, Contest c) {
		if (!c.started) {
			return;
		}
		ServerLevel level = (ServerLevel) p.level();
		long left = c.endAt - ChaosMod.now;
		int sec = (int) Math.max(0, left / 20);
		boolean won = false;

		switch (c.kind) {
			case SACK -> {
				double dx = p.getX() - c.start.x;
				double dz = p.getZ() - c.start.z;
				int dist = (int) Math.sqrt(dx * dx + dz * dz);
				ChaosMod.hint(p, "§e§lБег в мешках: §f" + Math.min(dist, 20) + "/20 блоков §7· " + sec + " с");
				won = dist >= 20;
			}
			case POT -> {
				won = !level.getBlockState(c.target).is(Blocks.DECORATED_POT);
				if (!won && ChaosMod.now % 20 == 0) {
					Fx.sound(level, Vec3.atCenterOf(c.target), "minecraft:block.note_block.bell", 1.2, 1.4);
				}
				ChaosMod.hint(p, "§e§lЧүлмәк вату: §fищи горшок по звуку колокольчика §7· " + sec + " с");
			}
			case POLE -> {
				won = p.getY() >= c.target.getY() + 7.5;
				ChaosMod.hint(p, "§e§lБаганага менү: §fлезь к петуху! §7· " + sec + " с");
			}
			case KURASH -> {
				won = c.hits >= 10;
				if (!won && ChaosMod.now % 40 == 0) {
					ChaosMod.run(level, p.position(), "damage " + p.getStringUUID() + " 1 minecraft:mob_attack by " + c.entity);
					ChaosMod.run(level, p.position(), "execute as " + c.entity + " at @s run tp @s ~ ~ ~ facing entity " + p.getStringUUID());
					Fx.sound(level, p.position(), "minecraft:entity.villager.no", 1.5, 0.6);
				}
				if (c.hits < 10) {
					ChaosMod.hint(p, "§6§lКөрәш: §f" + c.hits + "/10 ударов §7· " + sec + " с");
				}
			}
		}

		if (won) {
			finish(p, c, true);
		} else if (left <= 0 || !p.isAlive()) {
			finish(p, c, false);
		}
	}

	private static void finish(ServerPlayer p, Contest c, boolean won) {
		ACTIVE.remove(p.getUUID());
		ServerLevel level = (ServerLevel) p.level();
		String who = p.getStringUUID();
		ChaosMod.run(level, p.position(), "stopsound " + who + " master chaosmod:music.cult_dance");

		// уборка
		switch (c.kind) {
			case SACK -> {
				ChaosMod.run(level, p.position(), "effect clear " + who + " slowness");
				ChaosMod.run(level, p.position(), "effect clear " + who + " jump_boost");
			}
			case POT -> {
				ChaosMod.run(level, p.position(), "effect clear " + who + " blindness");
				BlockPos t = c.target;
				if (level.getBlockState(t).is(Blocks.DECORATED_POT)) {
					level.setBlock(t, Blocks.AIR.defaultBlockState(), 3);
				}
			}
			case POLE -> {
				BlockPos t = c.target;
				ChaosMod.later(won ? 60 : 0, () -> ChaosMod.run(level, Vec3.atCenterOf(t), "fill " + t.getX() + " " + t.getY() + " " + t.getZ() + " "
						+ t.getX() + " " + (t.getY() + 7) + " " + t.getZ() + " minecraft:air replace minecraft:scaffolding"));
				ChaosMod.run(level, Vec3.ZERO, "kill " + c.entity);
				if (won) {
					ChaosMod.run(level, p.position(), "effect give " + who + " slow_falling 8 0 true");
				}
			}
			case KURASH -> {
				ChaosMod.run(level, Vec3.ZERO, "execute as " + c.entity + " at @s run particle minecraft:poof ~ ~1 ~ 0.5 0.8 0.5 0.05 30 force");
				ChaosMod.run(level, Vec3.ZERO, "kill " + c.entity);
			}
		}

		if (c.test) {
			Fx.title(level, who, Fx.colored(won ? "ТЕСТ ПРОЙДЕН" : "ТЕСТ: время вышло", won ? "green" : "red", true), null, 40);
			p.sendSystemMessage(Component.literal("§7[Тест игры «" + c.kind.title + "»] " + (won ? "§aпобеда" : "§cпроигрыш")
					+ " §7(призы и прогресс не затронуты)"));
		} else if (won) {
			Fx.title(level, who, Fx.rainbow("АФӘРИН!", true), Fx.colored("ты победил в конкурсе «" + c.kind.title + "»", "green", false), 50);
			Voice.say(level, p.position(), "afarin", "Ведущий Сабантуя", "§a", "Афәрин! Молодец, батыр!");
			int stage = Gear.wonCount(p);
			Gear.markWon(p, c.kind.name());
			NEXT_AT.put(p.getUUID(), ChaosMod.now + REPEAT);
			ChaosMod.later(40, () -> Gear.giveStage(p, stage));
			if (stage < Gear.STAGES - 1) {
				ChaosMod.later(120, () -> ChaosMod.hint(p, "§aСледующая игра Сабантуя через 10 минут"));
			}
		} else {
			Fx.title(level, who, Fx.colored("Кутак калганнарга...", "red", true), Fx.colored("попробуешь ещё раз через 1.5 минуты", "gray", false), 50);
			Voice.say(level, p.position(), "kutak", "Ведущий Сабантуя", "§a", "Кутак калганнарга! Держи утешительный эчпочмак.");
			Halal.giveFood(p, 0, 2);
			NEXT_AT.put(p.getUUID(), ChaosMod.now + RETRY);
		}
	}
}
