package ru.chaos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.commands.CommandSource;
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
		ChaosBar.register();
		Halal.register();
		Sabantuy.register();
		Gear.register();
		Selftest.register();
		Dragon.register();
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

		// /chaos — случайный хаос на себе (удобно для тестов), /chaos now — сразу заполнить шкалу хаоса
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
				dispatcher.register(Commands.literal("chaos")
						.executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayerOrException();
							roulette((ServerLevel) p.level(), p);
							return 1;
						})
						.then(Commands.literal("now").executes(ctx -> {
							ChaosBar.fillNow();
							return 1;
						}))));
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

	static final Logger LOGGER = LogUtils.getLogger();

	/** Источник команд мода: успехи молчат, а ошибки пишутся в лог (раньше они пропадали без следа). */
	private static CommandSource quiet(String command) {
		return new CommandSource() {
			@Override
			public void sendSystemMessage(Component message) {
				LOGGER.warn("[chaosmod] команда не сработала: {} -> {}", command, message.getString());
			}

			@Override
			public boolean acceptsSuccess() {
				return false;
			}

			@Override
			public boolean acceptsFailure() {
				return true;
			}

			@Override
			public boolean shouldInformAdmins() {
				return false;
			}
		};
	}

	/** Команды, которые принимают только игроков: UUID в них Minecraft отвергает, нужен ник. */
	private static final Pattern PLAYERS_ONLY = Pattern.compile(
			"^(title|stopsound|xp|give|clear|experience) ([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}) ");

	/** Заменить UUID игрока на его ник в командах, которые работают только с игроками. */
	static String fixTargets(MinecraftServer server, String command) {
		Matcher m = PLAYERS_ONLY.matcher(command);
		if (!m.find()) {
			return command;
		}
		ServerPlayer sp = server.getPlayerList().getPlayer(UUID.fromString(m.group(2)));
		if (sp == null) {
			return command;
		}
		return m.group(1) + " " + sp.getName().getString() + " " + command.substring(m.end());
	}

	static void run(ServerLevel level, Vec3 pos, String command) {
		MinecraftServer server = level.getServer();
		command = fixTargets(server, command);
		CommandSourceStack src = server.createCommandSourceStack()
				.withSource(quiet(command))
				.withLevel(level)
				.withPosition(pos);
		server.getCommands().performPrefixedCommand(src, command);
	}

	/** Выполнить команду с правами сервера, но ответ показать игроку (например, /locate). */
	static void runFor(ServerPlayer p, String command) {
		MinecraftServer server = ((ServerLevel) p.level()).getServer();
		CommandSourceStack src = server.createCommandSourceStack()
				.withSource(new CommandSource() {
					@Override
					public void sendSystemMessage(Component message) {
						p.sendSystemMessage(message);
					}

					@Override
					public boolean acceptsSuccess() {
						return true;
					}

					@Override
					public boolean acceptsFailure() {
						return true;
					}

					@Override
					public boolean shouldInformAdmins() {
						return false;
					}
				})
				.withLevel((ServerLevel) p.level())
				.withPosition(p.position());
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

	/** Большая разноцветная надпись по центру экрана + дубль в чат. */
	static void announce(ServerPlayer p, String text) {
		announce(p, text, null);
	}

	static void announce(ServerPlayer p, String text, String subtitle) {
		Fx.bigTitle(p, text, subtitle);
		Fx.soundTo(p, "minecraft:entity.firework_rocket.twinkle", 0.8, 1.0);
		p.sendSystemMessage(Component.literal("§d§l» §r§e§l" + text + (subtitle == null ? "" : " §r§7— " + subtitle)));
	}

	/** Маленькая надпись над хотбаром. */
	static void hint(ServerPlayer p, String text) {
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
		if (target instanceof ServerPlayer sp) {
			announce(sp, "ОН В ЯРОСТИ!!!", "беги, пока цел");
			Fx.soundTo(sp, "minecraft:entity.ravager.roar", 1, 1.2);
		}
		Voice.swear(level, golem.position(), "Железный голем", "§7", 0.6);
		Fx.sound(level, golem.position(), "minecraft:entity.iron_golem.damage", 2, 0.5);
		Fx.particles(level, golem.position().add(0, 2.2, 0), "minecraft:angry_villager", 0.6, 0.1, 10);
		Fx.trail(level, golem.getStringUUID(), "minecraft:flame", GOLEM_VOLLEYS * 4, 3);
		for (int i = 0; i < GOLEM_VOLLEYS; i++) {
			later(i * 4, () -> {
				if (!golem.isAlive() || !target.isAlive() || golem.level() != level) {
					return;
				}
				Vec3 from = golem.position().add(0, 2.6, 0);
				Vec3 dir = target.getEyePosition().subtract(from).normalize().scale(0.9);
				run(level, from, fireworkCmd(from, dir, true, 40));
				Fx.sound(level, from, "minecraft:entity.firework_rocket.launch", 2, 0.7);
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

		String near = "@a[x=" + n(c.x) + ",y=" + n(c.y) + ",z=" + n(c.z) + ",distance=..24]";
		Fx.title(level, near, Fx.rainbow("ВЕРСТАК СБЕЖАЛ!", true), Fx.colored("у него выросли ноги", "yellow", false), 40);
		Voice.chat(level, c, "§6<Верстак> §fШайтан алгыры! Не догонишь!");
		Fx.particles(level, c.add(0, 0.5, 0), "minecraft:poof", 0.6, 0.05, 30);
		Fx.sound(level, c, "minecraft:entity.chicken.egg", 2, 0.5);
		Fx.sound(level, c, "minecraft:entity.goat.screaming.ambient", 2, 1.4);
		Fx.trail(level, chicken.toString(), "minecraft:crit", TABLE_RUN_SECONDS * 20, 2);
		for (int t = 20; t < TABLE_RUN_SECONDS * 20; t += 30) {
			later(t, () -> {
				if (level.getEntity(chicken) instanceof Mob mob) {
					Fx.sound(level, mob.position(), "minecraft:entity.chicken.ambient", 1.5, 0.6);
				}
			});
		}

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
			Fx.particles(level, Vec3.atCenterOf(end), "minecraft:happy_villager", 0.6, 0.1, 20);
			Fx.sound(level, Vec3.atCenterOf(end), "minecraft:block.wood.place", 1.5, 0.8);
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
		String near = "@a[x=" + n(pos.x) + ",y=" + n(pos.y) + ",z=" + n(pos.z) + ",distance=..24]";
		Fx.title(level, near, Fx.rainbow("КОРОВА В КОСМОС!", true), Fx.colored("3... 2... 1... ПУСК!", "aqua", true), 40);
		Voice.chat(level, pos, "§6<Корова> §fМууу! Сәлам туганнарга, я в космос!");
		Fx.sound(level, pos, "minecraft:entity.cow.hurt", 2, 0.5);
		Fx.sound(level, pos, "minecraft:entity.firework_rocket.large_blast_far", 2, 0.6);
		Fx.particles(level, pos, "minecraft:explosion", 1, 0, 3);
		Fx.trail(level, cow.getStringUUID(), "minecraft:flame", 100, 4);
		Fx.trail(level, cow.getStringUUID(), "minecraft:firework", 100, 2);
		later(100, () -> {
			if (cow.isAlive()) {
				fireworkParty(level, cow.position().add(0, 2, 0), 5);
				Fx.sound(level, cow.position(), "minecraft:entity.cow.ambient", 4, 1.8);
			}
		});
		later(110, () -> {
			if (cow.isAlive()) {
				run(level, cow.position(), "effect give " + cow.getUUID() + " slow_falling 40 0 true");
			}
		});
		fireworkParty(level, pos, 3);
	}

	// ====== Фича 4: рулетка хаоса (плохое, странное и хорошее) ======

	static void roulette(ServerLevel level, ServerPlayer p) {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		Vec3 pos = p.position();
		String who = p.getStringUUID();

		switch (r.nextInt(26)) {
			// ---------- Хаос ----------
			case 0 -> {
				announce(p, "ТЫ ГИГАНТ!", "15 секунд величия");
				Fx.weird(p);
				Fx.soundTo(p, "minecraft:entity.ravager.roar", 1, 0.6);
				run(level, pos, "attribute " + who + " minecraft:scale base set 4");
				later(20 * 15, () -> run(level, p.position(), "attribute " + who + " minecraft:scale base set 1"));
			}
			case 1 -> {
				announce(p, "ТЫ КРОШКА!", "мир стал огромным");
				Fx.weird(p);
				Fx.soundTo(p, "minecraft:entity.bat.ambient", 1, 2);
				run(level, pos, "attribute " + who + " minecraft:scale base set 0.25");
				later(20 * 20, () -> run(level, p.position(), "attribute " + who + " minecraft:scale base set 1"));
			}
			case 2 -> {
				announce(p, "КУРИНЫЙ ДОЖДЬ!", "небо кудахчет");
				Fx.soundTo(p, "minecraft:entity.chicken.ambient", 1, 0.5);
				for (int i = 0; i < 16; i++) {
					Vec3 s = pos.add(r.nextDouble(-5, 5), 10 + r.nextDouble(4), r.nextDouble(-5, 5));
					later(i * 3, () -> {
						run(level, s, "summon chicken " + n(s.x) + " " + n(s.y) + " " + n(s.z));
						Fx.particles(level, s, "minecraft:cloud", 0.3, 0.02, 6);
					});
				}
			}
			case 3 -> {
				announce(p, "ЛУННАЯ ГРАВИТАЦИЯ!", "прыгай!");
				Fx.weird(p);
				run(level, pos, "attribute " + who + " minecraft:gravity base set 0.01");
				later(20 * 20, () -> run(level, p.position(), "attribute " + who + " minecraft:gravity base set 0.08"));
			}
			case 4 -> {
				announce(p, "ЧТО-ТО ШИПИТ...", "оглянись");
				Vec3 s = pos.add(r.nextDouble(-3, 3), 1, r.nextDouble(-3, 3));
				Fx.soundTo(p, "minecraft:entity.creeper.primed", 1, 0.8);
				run(level, s, "summon tnt " + n(s.x) + " " + n(s.y) + " " + n(s.z) + " {fuse:80s}");
			}
			case 5 -> {
				announce(p, "ФЕЙК-КРИПЕР", "ш-ш-ш-ш... шутка!");
				Fx.soundTo(p, "minecraft:entity.creeper.primed", 1.5, 0.9);
				later(30, () -> {
					Fx.soundTo(p, "minecraft:entity.generic.explode", 0.4, 1.8);
					Fx.particles(level, p.position().add(0, 1, 0), "minecraft:heart", 1, 0.1, 12);
				});
			}
			case 6 -> {
				announce(p, "ЛЕВИТАЦИЯ!", "держись за воздух");
				Fx.weird(p);
				run(level, pos, "effect give " + who + " levitation 4 8 true");
				Fx.trail(level, who, "minecraft:end_rod", 80, 2);
			}
			case 7 -> {
				announce(p, "ПРЫЖОК С НЕБЕС!", "парашют выдан");
				Fx.soundTo(p, "minecraft:entity.phantom.swoop", 1, 0.8);
				run(level, pos, "effect give " + who + " slow_falling 25 0 true");
				run(level, pos, "tp " + who + " ~ ~30 ~");
				Fx.trail(level, who, "minecraft:cloud", 120, 2);
			}
			case 8 -> {
				announce(p, "ВЕРХ НОГАМИ!", "мобы перевернулись");
				Fx.weird(p);
				for (Mob m : level.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(24))) {
					m.setCustomName(Component.literal("Dinnerbone"));
				}
			}
			case 9 -> {
				announce(p, "ОНО РЯДОМ...", "не шуми");
				run(level, pos, "effect give " + who + " darkness 12 0 true");
				for (int t = 0; t < 200; t += 25) {
					later(t, () -> Fx.soundTo(p, "minecraft:entity.warden.heartbeat", 1.5, 1));
				}
				later(100, () -> Fx.soundTo(p, "minecraft:entity.warden.roar", 0.6, 1));
			}
			case 10 -> {
				announce(p, "НАКОВАЛЬНЕПАД!", "смотри вверх");
				for (int i = 0; i < 6; i++) {
					Vec3 a = pos.add(r.nextDouble(-6, 6), 15, r.nextDouble(-6, 6));
					if (a.distanceToSqr(pos.add(0, 15, 0)) < 4) {
						continue;
					}
					later(i * 5, () -> run(level, a, "summon falling_block " + n(a.x) + " " + n(a.y) + " " + n(a.z)
							+ " {BlockState:{Name:\"minecraft:anvil\"},DropItem:0b,Time:1}"));
				}
			}
			case 11 -> {
				announce(p, "РАДУЖНЫЕ ОВЦЫ!", "jeb_ одобряет");
				Fx.soundTo(p, "minecraft:entity.sheep.ambient", 1, 1.5);
				for (int i = 0; i < 6; i++) {
					double a = 2 * Math.PI * i / 6;
					Vec3 s = pos.add(3 * Math.cos(a), 0.5, 3 * Math.sin(a));
					run(level, s, "summon sheep " + n(s.x) + " " + n(s.y) + " " + n(s.z) + " {CustomName:\"jeb_\"}");
					Fx.particles(level, s, "minecraft:poof", 0.3, 0.02, 8);
				}
			}
			// ---------- Безумие ----------
			case 12 -> {
				announce(p, "СКОРОСТЬ СВЕТА!", "Соник нервно курит");
				Fx.weird(p);
				run(level, pos, "effect give " + who + " speed 30 10 true");
				run(level, pos, "effect give " + who + " glowing 30 0 true");
				Fx.trail(level, who, "minecraft:electric_spark", 200, 3);
			}
			case 13 -> {
				announce(p, "ПОДПРЫГИВАЮЩИЙ СТРИМЕР!", "боинг-боинг");
				run(level, pos, "effect give " + who + " jump_boost 20 20 true");
				run(level, pos, "effect give " + who + " slow_falling 20 0 true");
				Fx.soundTo(p, "minecraft:entity.slime.jump", 1, 0.6);
			}
			case 14 -> {
				announce(p, "ФЕЙЕРВЕРК-ВЕЧЕРИНКА!", "все смотрят на тебя");
				fireworkParty(level, pos, 16);
				Fx.soundTo(p, "minecraft:music_disc.pigstep", 0.5, 1);
				later(20 * 10, () -> run(level, p.position(), "stopsound " + who + " * minecraft:music_disc.pigstep"));
			}
			// ---------- Подарки ----------
			case 15 -> {
				announce(p, "АЛМАЗНЫЙ ДОЖДЬ!", "собирай быстрее");
				Fx.good(p);
				int count = 4 + r.nextInt(5);
				for (int i = 0; i < count; i++) {
					Vec3 s = pos.add(r.nextDouble(-3, 3), 6, r.nextDouble(-3, 3));
					later(i * 4, () -> {
						run(level, s, "summon item " + n(s.x) + " " + n(s.y) + " " + n(s.z)
								+ " {Item:{id:\"minecraft:diamond\",count:1},Glowing:1b}");
						Fx.particles(level, s, "minecraft:end_rod", 0.2, 0.05, 6);
					});
				}
			}
			case 16 -> {
				announce(p, "БЛАГОСЛОВЕНИЕ!", "ты непобедим 60 секунд");
				Fx.good(p);
				run(level, pos, "effect give " + who + " regeneration 60 1 true");
				run(level, pos, "effect give " + who + " resistance 60 1 true");
				run(level, pos, "effect give " + who + " strength 60 1 true");
				run(level, pos, "effect give " + who + " haste 60 2 true");
				run(level, pos, "effect give " + who + " absorption 60 3 true");
			}
			case 17 -> {
				announce(p, "ЗОЛОТЫЕ ЯБЛОКИ!", "хрум-хрум");
				Fx.good(p);
				Kit.give(p, "minecraft:golden_apple", 4);
				Kit.give(p, "minecraft:enchanted_golden_apple", 1);
			}
			case 18 -> {
				announce(p, "ПОЛНОЕ ИСЦЕЛЕНИЕ!", "как новенький");
				Fx.good(p);
				run(level, pos, "effect give " + who + " instant_health 1 10 true");
				run(level, pos, "effect give " + who + " saturation 1 20 true");
				run(level, pos, "effect give " + who + " fire_resistance 120 0 true");
			}
			case 19 -> {
				announce(p, "ФОНТАН ОПЫТА!", "+ куча уровней");
				Fx.good(p);
				for (int i = 0; i < 20; i++) {
					later(i * 2, () -> {
						Vec3 s = p.position().add(r.nextDouble(-1, 1), 3, r.nextDouble(-1, 1));
						run(level, s, "summon experience_orb " + n(s.x) + " " + n(s.y) + " " + n(s.z) + " {Value:50s}");
					});
				}
			}
			case 20 -> {
				announce(p, "ВЕРНЫЙ ПЁС!", "он теперь твой");
				Fx.good(p);
				Vec3 s = pos.add(1, 0.2, 0);
				run(level, s, "summon wolf " + n(s.x) + " " + n(s.y) + " " + n(s.z) + " {Owner:" + uuidNbt(p.getUUID())
						+ ",CustomName:\"Хаос-пёс\",CustomNameVisible:1b}");
				Fx.particles(level, s, "minecraft:heart", 0.6, 0.1, 12);
			}
			case 21 -> {
				announce(p, "МЕЧ ХАОСА!", "острота V, добыча III");
				Fx.good(p);
				Kit.give(p, Kit.sword(), 1);
			}
			case 22 -> {
				announce(p, "ВЕЗУНЧИК!", "изумруды и удача");
				Fx.good(p);
				Kit.give(p, "minecraft:emerald", 16);
				run(level, pos, "effect give " + who + " luck 300 2 true");
				run(level, pos, "effect give " + who + " hero_of_the_village 300 2 true");
			}
			case 23 -> {
				announce(p, "ЭЧПОЧМАК-ДОЖДЬ!", "әни пекла");
				Voice.say(level, pos, "salam", "Небо", "§b", "Сәлам туганнарга! Ловите эчпочмаки!");
				for (int i = 0; i < 10; i++) {
					Vec3 s = pos.add(r.nextDouble(-4, 4), 7, r.nextDouble(-4, 4));
					later(i * 3, () -> {
						run(level, s, "summon item " + n(s.x) + " " + n(s.y) + " " + n(s.z) + " {Item:" + Halal.food(r.nextInt(4)) + "}");
						Fx.particles(level, s, "minecraft:happy_villager", 0.3, 0.05, 6);
					});
				}
			}
			case 24 -> {
				announce(p, "САБАНТУЙ!", "внеочередной праздник");
				Sabantuy.start(p);
			}
			default -> {
				announce(p, "КРЫЛЬЯ!", "элитры на память");
				Fx.good(p);
				Kit.give(p, "minecraft:elytra", 1);
				Kit.give(p, "minecraft:firework_rocket", 16);
			}
		}
	}
}
