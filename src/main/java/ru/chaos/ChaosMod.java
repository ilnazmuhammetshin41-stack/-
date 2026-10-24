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

	// ====== Простой планировщик задач ======
	private record Task(long at, Runnable run) {}

	private static final List<Task> TASKS = new ArrayList<>();
	private static final Map<UUID, Long> COOLDOWNS = new HashMap<>();
	static long now = 0;

	static void later(int delayTicks, Runnable r) {
		TASKS.add(new Task(now + delayTicks, r));
	}

	/** Что нужно вернуть как было при выключении сервера (масштаб игрока, оживший блок и т.п.). */
	private static final List<Runnable> ON_STOP = new ArrayList<>();

	static void onStop(Runnable r) {
		ON_STOP.add(r);
	}

	@Override
	public void onInitialize() {
		ServerTickEvents.END_SERVER_TICK.register(this::onTick);
		Config.load();
		Gear.register();
		Curses.register();
		LivingBlocks.register();
		Shame.register();
		Votes.register();
		Possession.register();
		Selftest.register();
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			for (Runnable r : new ArrayList<>(ON_STOP)) {
				try {
					r.run();
				} catch (Exception e) {
					LOGGER.warn("[chaosmod] не удалось вернуть как было: {}", e.toString());
				}
			}
			ON_STOP.clear();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			TASKS.clear();
			COOLDOWNS.clear();
		});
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
				String text = message.getString();
				// «ничего не изменилось» у шкал и «нет игроков» — это не ошибки
				if (text.startsWith("Nothing changed") || text.startsWith("No player was found")
						|| text.contains("was not visible for anybody")) {
					return;
				}
				LOGGER.warn("[chaosmod] команда не сработала: {} -> {}", command, text);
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
}
