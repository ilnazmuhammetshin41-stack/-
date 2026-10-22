package ru.chaos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Chaos Mod: чисто серверная ересь, клиенту ресурсы не нужны.
 * Большая часть эффектов делается через /summon и /effect, чтобы не зависеть от внутренностей Minecraft.
 */
public class ChaosMod implements ModInitializer {

	// ====== НАСТРОЙКИ (меняй под себя) ======
	/** Шанс случайного хаоса при ломании блока (0.03 = 3%). */
	private static final double BLOCK_BREAK_CHAOS_CHANCE = 0.03;
	/** Раз во сколько тиков происходит случайный хаос на случайном игроке (20 тиков = 1 сек). */
	private static final int PERIODIC_CHAOS_TICKS = 20 * 60 * 3;
	/** Сколько залпов фейерверков выпускает голем. */
	private static final int GOLEM_VOLLEYS = 10;
	/** Сколько секунд верстак бегает. */
	private static final int TABLE_RUN_SECONDS = 12;
	/** Сколько тиков верстак ждёт перед тем, как отрастить ноги (20 = 1 сек). */
	private static final int TABLE_WAIT_TICKS = 20;

	// ====== Простой планировщик задач ======
	private record Task(long at, Runnable run) {}

	private static final List<Task> TASKS = new ArrayList<>();
	private static final Map<UUID, Long> COOLDOWNS = new HashMap<>();
	static long now = 0;

	static void later(int delayTicks, Runnable r) {
		TASKS.add(new Task(now + delayTicks, r));
	}

	@Override
	public void onInitialize() {
		ServerTickEvents.END_SERVER_TICK.register(this::onTick);
		Surprises.register();
		Cult.register();
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			TASKS.clear();
			COOLDOWNS.clear();
		});

		// Верстак поставили -> через секунду отрастил ноги и убежал
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (level instanceof ServerLevel sl && player.getItemInHand(hand).is(Items.CRAFTING_TABLE)) {
				BlockPos clicked = hit.getBlockPos();
				BlockPos target = sl.getBlockState(clicked).canBeReplaced()
						? clicked
						: clicked.relative(hit.getDirection());
				BlockPos finalTarget = target.immutable();
				later(TABLE_WAIT_TICKS, () -> tableRun(sl, finalTarget));
			}
			return InteractionResult.PASS;
		});

		// Ударили железного голема -> он расстреливает фейерверками
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level instanceof ServerLevel sl && entity.getType() == EntityType.IRON_GOLEM) {
				if (offCooldown(entity.getUUID(), 60)) {
					golemBarrage(sl, entity, player);
				}
			}
			return InteractionResult.PASS;
		});

		// ПКМ пустой рукой по корове -> улетает в космос
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level instanceof ServerLevel sl
					&& hand == InteractionHand.MAIN_HAND
					&& entity.getType() == EntityType.COW
					&& player.getItemInHand(hand).isEmpty()
					&& offCooldown(entity.getUUID(), 200)) {
				cowToSpace(sl, entity);
			}
			return InteractionResult.PASS;
		});

		// Ломаем блоки: алмазы = салют, плюс шанс на случайный хаос
		PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, be) -> {
			if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
				return;
			}
			if (state.is(Blocks.DIAMOND_ORE) || state.is(Blocks.DEEPSLATE_DIAMOND_ORE)) {
				announce(sp, "АЛМАЗЫ!!! СТРИМЕР, ТЫ БОГАТ!");
				fireworkParty(sl, Vec3.atCenterOf(pos), 8);
			}
			if (ThreadLocalRandom.current().nextDouble() < BLOCK_BREAK_CHAOS_CHANCE) {
				roulette(sl, sp);
			}
		});

		// /chaos — вручную запустить случайный хаос на себе (удобно для тестов)
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
				dispatcher.register(Commands.literal("chaos").executes(ctx -> {
					ServerPlayer p = ctx.getSource().getPlayerOrException();
					roulette((ServerLevel) p.level(), p);
					return 1;
				})));
	}

	private void onTick(MinecraftServer server) {
		now = server.getTickCount();

		List<Task> due = new ArrayList<>();
		TASKS.removeIf(t -> {
			if (t.at() <= now) {
				due.add(t);
				return true;
			}
			return false;
		});
		for (Task t : due) {
			try {
				t.run().run();
			} catch (Exception e) {
				e.printStackTrace();
			}
		}

		if (now > 0 && now % PERIODIC_CHAOS_TICKS == 0) {
			List<ServerPlayer> players = server.getPlayerList().getPlayers();
			if (!players.isEmpty()) {
				ServerPlayer p = players.get(ThreadLocalRandom.current().nextInt(players.size()));
				roulette((ServerLevel) p.level(), p);
			}
		}
	}

	static boolean offCooldown(UUID id, int ticks) {
		Long last = COOLDOWNS.get(id);
		if (last != null && now - last < ticks) {
			return false;
		}
		COOLDOWNS.put(id, now);
		return true;
	}

	// ====== Хелперы ======

	static void run(ServerLevel level, Vec3 pos, String command) {
		MinecraftServer server = level.getServer();
		CommandSourceStack src = server.createCommandSourceStack()
				.withLevel(level)
				.withPosition(pos)
				.withSuppressedOutput();
		server.getCommands().performPrefixedCommand(src, command);
	}

	static String n(double v) {
		return String.format(Locale.ROOT, "%.3f", v);
	}

	static String uuidNbt(UUID u) {
		long m = u.getMostSignificantBits();
		long l = u.getLeastSignificantBits();
		return "[I;" + (int) (m >> 32) + "," + (int) m + "," + (int) (l >> 32) + "," + (int) l + "]";
	}

	static void announce(ServerPlayer p, String text) {
		p.connection.send(new ClientboundSetActionBarTextPacket(Component.literal(text)));
	}

	private static final String[] SHAPES = {"small_ball", "large_ball", "star", "creeper", "burst"};
	private static final int[] COLORS = {0xFF0000, 0xFFFF00, 0x00FF00, 0x00FFFF, 0xFF00FF, 0xFF8800, 0xFFFFFF};

	static String fireworkCmd(Vec3 pos, Vec3 motion, boolean atAngle, int lifeTime) {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		String shape = SHAPES[r.nextInt(SHAPES.length)];
		int c1 = COLORS[r.nextInt(COLORS.length)];
		int c2 = COLORS[r.nextInt(COLORS.length)];
		String motionNbt = motion == null
				? ""
				: "Motion:[" + n(motion.x) + "d," + n(motion.y) + "d," + n(motion.z) + "d],";
		return "summon firework_rocket " + n(pos.x) + " " + n(pos.y) + " " + n(pos.z)
				+ " {" + motionNbt
				+ "ShotAtAngle:" + (atAngle ? "1b" : "0b") + ","
				+ "LifeTime:" + lifeTime + ","
				+ "FireworksItem:{id:\"minecraft:firework_rocket\",count:1,components:{"
				+ "\"minecraft:fireworks\":{explosions:[{shape:\"" + shape + "\",colors:[I;" + c1 + "," + c2
				+ "],has_twinkle:1b}],flight_duration:1}}}}";
	}

	static void fireworkParty(ServerLevel level, Vec3 center, int count) {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		for (int i = 0; i < count; i++) {
			Vec3 p = center.add(r.nextDouble(-3, 3), 0.5, r.nextDouble(-3, 3));
			int delay = i * 3;
			later(delay, () -> run(level, p, fireworkCmd(p, null, false, 20 + r.nextInt(15))));
		}
	}

	// ====== Фича 1: железный голем стреляет фейерверками ======

	static void golemBarrage(ServerLevel level, Entity golem, Player target) {
		for (int i = 0; i < GOLEM_VOLLEYS; i++) {
			later(i * 4, () -> {
				if (!golem.isAlive() || !target.isAlive() || golem.level() != level) {
					return;
				}
				Vec3 from = golem.position().add(0, 2.6, 0);
				Vec3 dir = target.getEyePosition().subtract(from).normalize().scale(0.9);
				run(level, from, fireworkCmd(from, dir, true, 40));
			});
		}
	}

	// ====== Фича 2: верстак отращивает ноги и убегает ======

	static void tableRun(ServerLevel level, BlockPos pos) {
		if (!level.getBlockState(pos).is(Blocks.CRAFTING_TABLE)) {
			return;
		}
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);

		Vec3 c = Vec3.atBottomCenterOf(pos);
		UUID chicken = UUID.randomUUID();
		UUID display = UUID.randomUUID();
		String at = n(c.x) + " " + n(c.y) + " " + n(c.z);

		// "ноги" верстака: курица, на которой едет блок-дисплей с верстаком
		run(level, c, "summon chicken " + at + " {UUID:" + uuidNbt(chicken)
				+ ",Invulnerable:1b,PersistenceRequired:1b}");
		run(level, c, "summon block_display " + at + " {UUID:" + uuidNbt(display)
				+ ",block_state:{Name:\"minecraft:crafting_table\"},"
				+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
				+ "scale:[0.9f,0.9f,0.9f],translation:[-0.45f,-0.45f,-0.45f]}}");
		run(level, c, "ride " + display + " mount " + chicken);
		run(level, c, "effect give " + chicken + " speed " + (TABLE_RUN_SECONDS + 2) + " 3 true");

		// убегает от ближайшего игрока
		for (int t = 0; t < TABLE_RUN_SECONDS * 20; t += 4) {
			later(t, () -> {
				if (!(level.getEntity(chicken) instanceof Mob mob)) {
					return;
				}
				Player p = level.getNearestPlayer(mob, 32);
				if (p == null) {
					return;
				}
				Vec3 away = mob.position().subtract(p.position());
				if (away.lengthSqr() < 1.0E-4) {
					away = new Vec3(1, 0, 0);
				}
				away = away.normalize().scale(10);
				mob.getNavigation().moveTo(mob.getX() + away.x, mob.getY(), mob.getZ() + away.z, 2.2);
			});
		}

		// успокоился: ноги исчезли, верстак на месте (или выпал предметом)
		later(TABLE_RUN_SECONDS * 20, () -> {
			Entity e = level.getEntity(chicken);
			Entity d = level.getEntity(display);
			BlockPos end = e != null ? e.blockPosition() : pos;
			if (d != null) {
				d.discard();
			}
			if (e != null) {
				e.discard();
			}
			BlockState there = level.getBlockState(end);
			if (there.isAir()) {
				level.setBlock(end, Blocks.CRAFTING_TABLE.defaultBlockState(), 3);
			} else {
				Vec3 ec = Vec3.atCenterOf(end);
				run(level, ec, "summon item " + n(ec.x) + " " + n(ec.y) + " " + n(ec.z)
						+ " {Item:{id:\"minecraft:crafting_table\",count:1}}");
			}
		});
	}

	// ====== Фича 3: корова улетает в космос ======

	static void cowToSpace(ServerLevel level, Entity cow) {
		Vec3 pos = cow.position();
		run(level, pos, "effect give " + cow.getUUID() + " levitation 5 15 true");
		later(110, () -> {
			if (cow.isAlive()) {
				run(level, cow.position(), "effect give " + cow.getUUID() + " slow_falling 40 0 true");
			}
		});
		fireworkParty(level, pos, 3);
	}

	// ====== Фича 4: рулетка хаоса ======

	static void roulette(ServerLevel level, ServerPlayer p) {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		Vec3 pos = p.position();
		String who = p.getStringUUID();

		switch (r.nextInt(8)) {
			case 0 -> {
				announce(p, "ТЫ ГИГАНТ!");
				run(level, pos, "attribute " + who + " minecraft:scale base set 4");
				later(20 * 15, () -> run(level, p.position(), "attribute " + who + " minecraft:scale base set 1"));
			}
			case 1 -> {
				announce(p, "КУРИНЫЙ ДОЖДЬ!");
				for (int i = 0; i < 12; i++) {
					Vec3 s = pos.add(r.nextDouble(-4, 4), 8, r.nextDouble(-4, 4));
					run(level, s, "summon chicken " + n(s.x) + " " + n(s.y) + " " + n(s.z));
				}
			}
			case 2 -> {
				announce(p, "ЛУННАЯ ГРАВИТАЦИЯ!");
				run(level, pos, "effect give " + who + " jump_boost 25 6 true");
				run(level, pos, "effect give " + who + " slow_falling 25 0 true");
			}
			case 3 -> {
				announce(p, "ЧТО-ТО ШИПИТ...");
				Vec3 s = pos.add(r.nextDouble(-3, 3), 1, r.nextDouble(-3, 3));
				run(level, s, "summon tnt " + n(s.x) + " " + n(s.y) + " " + n(s.z) + " {fuse:80s}");
			}
			case 4 -> {
				announce(p, "ФЕЙЕРВЕРК-ВЕЧЕРИНКА!");
				fireworkParty(level, pos, 12);
			}
			case 5 -> {
				announce(p, "ЛЕВИТАЦИЯ!");
				run(level, pos, "effect give " + who + " levitation 4 8 true");
			}
			case 6 -> {
				announce(p, "СКОРОСТЬ СВЕТА!");
				run(level, pos, "effect give " + who + " speed 30 10 true");
				run(level, pos, "effect give " + who + " glowing 30 0 true");
			}
			default -> {
				announce(p, "ПОДПРЫГИВАЮЩИЙ СТРИМЕР!");
				run(level, pos, "effect give " + who + " jump_boost 20 20 true");
				run(level, pos, "effect give " + who + " slow_falling 20 0 true");
			}
		}
	}
}
