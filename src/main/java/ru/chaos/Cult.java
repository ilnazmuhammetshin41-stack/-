package ru.chaos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Культ Magical: появляется алтарь, вокруг собираются жители-послушники и кланяются.
 * Запускается по таймеру, после каждой N-й торговли, из команды /cult.
 */
final class Cult {

	// ====== НАСТРОЙКИ ======
	/** Как называть героя в тексте (и его падежи). */
	static final String NAME = "Мэджкл";
	static final String NAME_DAT = "Мэджклу";
	static final String NAME_GEN = "Мэджкла";
	/** Ник для головы на алтаре (должен быть настоящим ником Minecraft, иначе будет голова Стива). */
	static final String HEAD_PROFILE = "Magical";
	/** Голова статуи — объёмная модель с фото (видна, если мод стоит и у игрока). false = обычная голова по нику. */
	static final boolean PHOTO_HEAD = true;
	/** Громкость плясовой (голоса громче; 1 = как записано). */
	static final double MUSIC_VOLUME = 0.7;
	/** Длина плясовой в тиках (чтобы крутить по кругу). */
	static final int DANCE_TICKS = 20 * 27;
	/** Через сколько тиков после старта сервера/мира первый культ (20*60*10 = 10 минут). */
	static final int FIRST_DELAY_TICKS = 20 * 60 * 10;
	/** Раз во сколько тиков культ повторяется (20*60*15 = 15 минут). */
	static final int REPEAT_TICKS = 20 * 60 * 15;
	/** Сколько жителей-послушников. */
	static final int WORSHIPPERS = 6;
	/** Сколько секунд длится обряд. */
	static final int RITUAL_SECONDS = 75;

	private static final String[] CHANTS = {
			"Слава " + NAME_DAT + "!",
			NAME + ", ты наш свет!",
			"О великий " + NAME + "!",
			"Чат пишет, " + NAME + " слышит!",
			"Сәлам туганнарга от " + NAME_GEN + "!",
			NAME + " видит всё!",
			"Во имя " + NAME_GEN + " и эчпочмака!",
			"Хмм... " + NAME + "... хмм-хмм!"
	};

	private static boolean active = false;
	private static long nextAt = 0;
	/** Культ выключен командой /cult off (хранится в файле config/chaosmod-cult-off). */
	private static boolean disabled = false;
	/** Номер обряда: при отключении растёт, и все запланированные шаги старого обряда пропускаются. */
	private static int generation = 0;
	private static ServerLevel ritualLevel;
	private static final List<UUID> RITUAL_WORSHIPPERS = new ArrayList<>();

	private static final Path DISABLED_FLAG = FabricLoader.getInstance().getConfigDir().resolve("chaosmod-cult-off");

	private Cult() {}

	static boolean enabled() {
		return !disabled;
	}

	/** Запланировать шаг обряда; если культ отключили, шаг не выполнится. */
	private static void later(int ticks, Runnable r) {
		final int g = generation;
		ChaosMod.later(ticks, () -> {
			if (g == generation) {
				r.run();
			}
		});
	}

	private static void setDisabled(boolean value) {
		disabled = value;
		try {
			if (value) {
				Files.createDirectories(DISABLED_FLAG.getParent());
				Files.writeString(DISABLED_FLAG, "культ Мэджкла отключён командой /cult off\n");
			} else {
				Files.deleteIfExists(DISABLED_FLAG);
			}
		} catch (IOException e) {
			ChaosMod.LOGGER.warn("[chaosmod] не удалось сохранить настройку культа", e);
		}
	}

	/** Немедленно остановить обряд: убрать жителей, шкалу и музыку. Алтарь и статуя остаются. */
	private static void abort(MinecraftServer server) {
		generation++;
		active = false;
		ServerLevel level = ritualLevel != null ? ritualLevel : server.overworld();
		for (UUID id : RITUAL_WORSHIPPERS) {
			Entity e = level.getEntity(id);
			if (e != null) {
				e.discard();
			}
		}
		RITUAL_WORSHIPPERS.clear();
		cmd(level, Vec3.ZERO, "stopsound @a * chaosmod:music.cult_dance");
		cmd(level, Vec3.ZERO, "bossbar remove chaosmod:cult");
	}

	static void register() {
		disabled = Files.exists(DISABLED_FLAG);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			active = false;
			nextAt = 0;
			generation++;
			RITUAL_WORSHIPPERS.clear();
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			long now = ChaosMod.now;
			if (nextAt == 0) {
				nextAt = now + FIRST_DELAY_TICKS;
				return;
			}
			if (now >= nextAt) {
				nextAt = now + REPEAT_TICKS;
				List<ServerPlayer> players = server.getPlayerList().getPlayers();
				if (!disabled && !active && !players.isEmpty()) {
					ServerPlayer p = players.get(ThreadLocalRandom.current().nextInt(players.size()));
					start((ServerLevel) p.level(), p);
				}
			}
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
				dispatcher.register(Commands.literal("cult")
						.executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayerOrException();
							start((ServerLevel) p.level(), p);
							return 1;
						})
						.then(Commands.literal("off").executes(ctx -> {
							setDisabled(true);
							abort(ctx.getSource().getServer());
							ctx.getSource().sendSuccess(() -> Component.literal(
									"§6[Культ] §eКульт " + NAME_GEN + " отключён навсегда (и после перезапуска). Включить: /cult on"), true);
							return 1;
						}))
						.then(Commands.literal("on").executes(ctx -> {
							setDisabled(false);
							ctx.getSource().sendSuccess(() -> Component.literal("§6[Культ] §eКульт " + NAME_GEN + " снова включён."), true);
							return 1;
						}))));
	}

	static void start(ServerLevel level, ServerPlayer player) {
		if (disabled) {
			ChaosMod.hint(player, "§cКульт " + NAME_GEN + " отключён (/cult on, чтобы включить)");
			return;
		}
		if (active) {
			ChaosMod.announce(player, "Культ " + NAME_GEN + " уже собрался!");
			return;
		}
		active = true;
		ritualLevel = level;
		RITUAL_WORSHIPPERS.clear();
		MinecraftServer server = level.getServer();

		// Место: 14 блоков перед игроком
		Vec3 look = player.getLookAngle();
		double hx = look.x;
		double hz = look.z;
		double len = Math.sqrt(hx * hx + hz * hz);
		if (len < 0.01) {
			hx = 1;
			hz = 0;
			len = 1;
		}
		int bx = (int) Math.floor(player.getX() + hx / len * 14);
		int bz = (int) Math.floor(player.getZ() + hz / len * 14);
		int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
		int by = Math.abs(surface - player.getBlockY()) > 8 ? player.getBlockY() : surface;

		Vec3 center = new Vec3(bx + 0.5, by, bz + 0.5);

		// Алтарь
		cmd(level, center, "fill " + (bx - 4) + " " + by + " " + (bz - 4) + " " + (bx + 4) + " " + (by + 5) + " "
				+ (bz + 4) + " minecraft:air");
		cmd(level, center, "fill " + (bx - 4) + " " + (by - 1) + " " + (bz - 4) + " " + (bx + 4) + " " + (by - 1) + " "
				+ (bz + 4) + " minecraft:polished_blackstone_bricks");
		cmd(level, center, "fill " + (bx - 1) + " " + (by - 1) + " " + (bz - 1) + " " + (bx + 1) + " " + (by - 1) + " "
				+ (bz + 1) + " minecraft:gold_block");
		cmd(level, center, "setblock " + bx + " " + by + " " + bz + " minecraft:chiseled_quartz_block");
		for (int dx : new int[] {-3, 3}) {
			for (int dz : new int[] {-3, 3}) {
				cmd(level, center, "setblock " + (bx + dx) + " " + by + " " + (bz + dz)
						+ " minecraft:red_candle[candles=4,lit=true]");
			}
		}

		// Статуя Magical на алтаре
		UUID statue = UUID.randomUUID();
		Vec3 top = new Vec3(bx + 0.5, by + 1, bz + 0.5);
		cmd(level, top, "summon armor_stand " + ChaosMod.n(top.x) + " " + ChaosMod.n(top.y) + " " + ChaosMod.n(top.z)
				+ " {UUID:" + ChaosMod.uuidNbt(statue) + ",Invulnerable:1b,ShowArms:1b,"
				+ "CustomName:\"" + NAME.toUpperCase() + " ВЕЛИЧАЙШИЙ\",CustomNameVisible:1b}");
		cmd(level, top, "item replace entity " + statue + " armor.head with " + (PHOTO_HEAD
				? "minecraft:paper[item_model=\"chaosmod:magical_head\"]"
				: "minecraft:player_head[profile=\"" + HEAD_PROFILE + "\"]"));
		// голова по нику на постаменте перед статуей
		cmd(level, center, "setblock " + bx + " " + by + " " + (bz - 1) + " minecraft:player_head[rotation=8]{profile:\""
				+ HEAD_PROFILE + "\"}");
		cmd(level, top, "item replace entity " + statue + " armor.chest with minecraft:golden_chestplate");
		cmd(level, top, "item replace entity " + statue + " weapon.mainhand with minecraft:totem_of_undying");

		// Послушники-жители вокруг алтаря
		List<UUID> worshippers = new ArrayList<>();
		for (int i = 0; i < WORSHIPPERS; i++) {
			double a = 2 * Math.PI * i / WORSHIPPERS;
			Vec3 p = new Vec3(bx + 0.5 + 3 * Math.cos(a), by, bz + 0.5 + 3 * Math.sin(a));
			UUID id = UUID.randomUUID();
			worshippers.add(id);
			RITUAL_WORSHIPPERS.add(id);
			cmd(level, p, "summon villager " + ChaosMod.n(p.x) + " " + ChaosMod.n(p.y) + " " + ChaosMod.n(p.z)
					+ " {UUID:" + ChaosMod.uuidNbt(id) + ",NoAI:1b,Invulnerable:1b,PersistenceRequired:1b,"
					+ "CustomName:\"Послушник " + NAME_GEN + "\"}");
			cmd(level, p, "execute as " + id + " at @s run tp @s ~ ~ ~ facing " + ChaosMod.n(top.x) + " "
					+ ChaosMod.n(top.y) + " " + ChaosMod.n(top.z));
		}

		// Эффект появления
		Fx.title(level, "@a", Fx.rainbow("КУЛЬТ " + NAME_GEN.toUpperCase() + " ПРОБУЖДАЕТСЯ", true),
				Fx.colored("Жители собрались на обряд...", "yellow", false), 70);
		cmd(level, center, "playsound minecraft:block.beacon.activate master @a " + ChaosMod.n(center.x) + " "
				+ ChaosMod.n(center.y) + " " + ChaosMod.n(center.z) + " 4");
		server.getPlayerList().broadcastSystemMessage(
				Component.literal("§6[Культ] §eВ мире возник алтарь " + NAME_GEN + ". Жители собираются на поклонение!"),
				false);
		ChaosMod.fireworkParty(level, top, 8);

		// Плясовая по кругу + шкала обряда
		int totalTicks = RITUAL_SECONDS * 20;
		for (int t = 0; t < totalTicks; t += DANCE_TICKS) {
			later(t, () -> Fx.soundCat(level, center, "chaosmod:music.cult_dance", "music", MUSIC_VOLUME, 1));
		}
		cmd(level, center, "bossbar remove chaosmod:cult");
		cmd(level, center, "bossbar add chaosmod:cult " + Fx.rainbow("Обряд культа " + NAME_GEN, true));
		cmd(level, center, "bossbar set chaosmod:cult color purple");
		cmd(level, center, "bossbar set chaosmod:cult max " + totalTicks);
		cmd(level, center, "bossbar set chaosmod:cult value " + totalTicks);
		cmd(level, center, "bossbar set chaosmod:cult players @a");
		for (int t = 20; t < totalTicks; t += 20) {
			final int left = totalTicks - t;
			later(t, () -> {
				cmd(level, center, "bossbar set chaosmod:cult value " + left);
				Fx.particles(level, top.add(0, 2.5, 0), "minecraft:end_rod", 0.2, 0.15, 12);
				Fx.particles(level, center.add(0, 0.5, 0), "minecraft:enchant", 3, 0.5, 40);
				Fx.particles(level, center.add(0, 0.3, 0), "minecraft:soul_fire_flame", 3.5, 0.01, 8);
			});
		}

		// Поклоны: каждые 15 тиков чередуем наклон вниз и прямо
		int total = RITUAL_SECONDS * 20;
		for (int t = 10; t < total; t += 15) {
			final boolean bow = (t / 15) % 2 == 0;
			later(t, () -> {
				for (UUID id : worshippers) {
					cmd(level, center, "execute as " + id + " at @s run tp @s ~ ~ ~ ~ " + (bow ? "70" : "0"));
				}
			});
		}

		// Песнопения: хор голосом «Слава Мэджклу!» + остальные кричалки в чат
		for (int t = 60; t < total; t += 80) {
			final boolean choir = (t / 80) % 2 == 0;
			later(t, () -> {
				if (choir) {
					Voice.say(level, center, "cult_slava", "Хор послушников", "§7", "Слава " + NAME_DAT + "! Слава " + NAME_DAT + "!");
				} else {
					String chant = CHANTS[ThreadLocalRandom.current().nextInt(CHANTS.length)];
					server.getPlayerList().broadcastSystemMessage(
							Component.literal("§7<Послушник " + NAME_GEN + "> §f" + chant), false);
					Fx.sound(level, center, "minecraft:entity.villager.celebrate", 3, 0.8);
					Fx.sound(level, center, "minecraft:block.bell.use", 3, 0.7);
				}
			});
		}
		for (int t = 100; t < total; t += 100) {
			later(t, () -> ChaosMod.fireworkParty(level, top, 3));
		}

		// Конец обряда: жители расходятся, алтарь остаётся навсегда
		later(total, () -> {
			for (UUID id : worshippers) {
				Entity e = level.getEntity(id);
				if (e != null) {
					e.discard();
				}
			}
			server.getPlayerList().broadcastSystemMessage(
					Component.literal("§6[Культ] §eОбряд окончен. Алтарь " + NAME_GEN + " остался навеки. Слава " + NAME_DAT + "!"), false);
			cmd(level, center, "stopsound @a * chaosmod:music.cult_dance");
			cmd(level, center, "bossbar remove chaosmod:cult");
			active = false;
			RITUAL_WORSHIPPERS.clear();
		});
	}

	private static void cmd(ServerLevel level, Vec3 at, String command) {
		ChaosMod.run(level, at, command);
	}
}
