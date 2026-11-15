package ru.watcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Общие помощники: планировщик, команды, звук, поиск места, "смотрит ли игрок". */
final class Util {

	static final Logger LOGGER = LogUtils.getLogger();

	private Util() {}

	private record Task(long at, Runnable run) {}

	private static final List<Task> TASKS = new ArrayList<>();

	/** Счётчик тиков сервера (стоит на паузе вместе с игрой). */
	static long now = 0;
	/** Сколько команд мода не сработало (читает автотест). */
	static int failures = 0;

	static void later(int delayTicks, Runnable r) {
		TASKS.add(new Task(now + Math.max(0, delayTicks), r));
	}

	static void runTasks() {
		if (TASKS.isEmpty()) {
			return;
		}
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
				LOGGER.warn("[watcher] ошибка в отложенной задаче: {}", e.toString());
				failures++;
			}
		}
	}

	static void reset() {
		TASKS.clear();
		now = 0;
	}

	static int rand(int from, int to) {
		return ThreadLocalRandom.current().nextInt(from, to + 1);
	}

	static double randD(double from, double to) {
		return ThreadLocalRandom.current().nextDouble(from, to);
	}

	// ====== Команды ======

	/** Ответы Minecraft, которые не являются ошибкой мода. */
	private static final String[] HARMLESS = {"Nothing changed", "No player was found", "No entity was found",
			"was not visible for anybody", "too far away", "Could not set the", "No targets matched", "already",
			"No blocks were filled", "No chunks were", "No bossbar exists", "have the requested effect", "Unable to apply this effect"};

	/** Источник команд: успехи молчат, ошибки пишутся в лог и считаются. */
	private static CommandSource quiet(String command) {
		return new CommandSource() {
			@Override
			public void sendSystemMessage(Component message) {
				String text = message.getString();
				for (String h : HARMLESS) {
					if (text.contains(h)) {
						return;
					}
				}
				failures++;
				LOGGER.warn("[watcher] команда не сработала: {} -> {}", command, text);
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

	/** Команда от имени сервера в точке pos. */
	static void run(ServerLevel level, Vec3 pos, String command) {
		MinecraftServer server = level.getServer();
		CommandSourceStack src = server.createCommandSourceStack()
				.withSource(quiet(command))
				.withLevel(level)
				.withPosition(pos);
		server.getCommands().performPrefixedCommand(src, command);
	}

	/** Команда, в которой @s это игрок p (так не нужны ни UUID, ни ники). */
	static void runAs(ServerPlayer p, String command) {
		ServerLevel level = (ServerLevel) p.level();
		MinecraftServer server = level.getServer();
		CommandSourceStack src = server.createCommandSourceStack()
				.withSource(quiet(command))
				.withLevel(level)
				.withPosition(p.position())
				.withEntity(p);
		server.getCommands().performPrefixedCommand(src, command);
	}

	/** Выполнить команду и узнать, удалась ли она (для правил игры, у которых в версиях разные названия). */
	static boolean tryRun(ServerLevel level, Vec3 pos, String command) {
		MinecraftServer server = level.getServer();
		CommandSourceStack src = server.createCommandSourceStack()
				.withSource(new CommandSource() {
					@Override
					public void sendSystemMessage(Component message) {
					}

					@Override
					public boolean acceptsSuccess() {
						return false;
					}

					@Override
					public boolean acceptsFailure() {
						return false;
					}

					@Override
					public boolean shouldInformAdmins() {
						return false;
					}
				})
				.withLevel(level)
				.withPosition(pos);
		try {
			server.getCommands().getDispatcher().execute(command, src);
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	/** Как runAs, но молча: ответ и ошибка не считаются (для команд «снять, если было»). */
	static boolean tryAs(ServerPlayer p, String command) {
		ServerLevel level = (ServerLevel) p.level();
		MinecraftServer server = level.getServer();
		CommandSourceStack src = server.createCommandSourceStack()
				.withSource(new CommandSource() {
					@Override
					public void sendSystemMessage(Component message) {
					}

					@Override
					public boolean acceptsSuccess() {
						return false;
					}

					@Override
					public boolean acceptsFailure() {
						return false;
					}

					@Override
					public boolean shouldInformAdmins() {
						return false;
					}
				})
				.withLevel(level)
				.withPosition(p.position())
				.withEntity(p);
		try {
			server.getCommands().getDispatcher().execute(command, src);
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	static String n(double v) {
		return String.format(Locale.ROOT, "%.3f", v);
	}

	static String uuidNbt(UUID u) {
		long m = u.getMostSignificantBits();
		long l = u.getLeastSignificantBits();
		return "[I;" + (int) (m >> 32) + "," + (int) m + "," + (int) (l >> 32) + "," + (int) l + "]";
	}

	// ====== Звук, чат, титры ======

	/** Звук только для игрока p, из точки at (даёт направление). */
	static void play(ServerPlayer p, String sound, String category, Vec3 at, double vol, double pitch) {
		runAs(p, "playsound " + sound + " " + category + " @s " + n(at.x) + " " + n(at.y) + " " + n(at.z) + " "
				+ n(vol) + " " + n(pitch));
	}

	/** Звук прямо в голове игрока. */
	static void playHead(ServerPlayer p, String sound, String category, double vol, double pitch) {
		play(p, sound, category, p.position(), vol, pitch);
	}

	static void chat(ServerPlayer p, String text) {
		try {
			p.sendSystemMessage(Component.literal(text), false);
		} catch (Exception e) {
			LOGGER.warn("[watcher] не удалось отправить в чат: {}", e.toString());
		}
	}

	static void bar(ServerPlayer p, String text) {
		try {
			p.sendSystemMessage(Component.literal(text), true);
		} catch (Exception e) {
			LOGGER.warn("[watcher] не удалось показать над хотбаром: {}", e.toString());
		}
	}

	/** Крупная надпись по центру экрана. snbt: готовый текстовый компонент, например {text:"Привет"}. */
	static void title(ServerPlayer p, String snbt, int fadeIn, int stay, int fadeOut) {
		runAs(p, "title @s times " + fadeIn + " " + stay + " " + fadeOut);
		runAs(p, "title @s subtitle \"\"");
		runAs(p, "title @s title " + snbt);
	}

	static String esc(String s) {
		return s.replace("\\", "\\\\").replace("\"", "\\\"");
	}

	// ====== Взгляд и поиск места ======

	/** true, если точка попадает в конус взгляда игрока (cos угла: 0.8 ~ 37°, 0.975 ~ 13°). */
	static boolean isLooking(ServerPlayer p, Vec3 target, double cos) {
		Vec3 to = target.subtract(p.getEyePosition());
		double len = to.length();
		if (len < 1.0E-4) {
			return true;
		}
		return p.getLookAngle().dot(to.scale(1.0 / len)) > cos;
	}

	/** Единичный вектор «назад» от взгляда игрока (в горизонтали). */
	static Vec3 backDir(ServerPlayer p) {
		Vec3 look = p.getLookAngle();
		double len = Math.hypot(look.x, look.z);
		if (len < 0.01) {
			return new Vec3(-1, 0, 0);
		}
		return new Vec3(-look.x / len, 0, -look.z / len);
	}

	static int brightness(ServerLevel level, BlockPos pos) {
		return level.getMaxLocalRawBrightness(pos);
	}

	/** Можно ли встать: height блоков свободно (без жидкости), снизу твёрдый пол. */
	static boolean standable(ServerLevel level, BlockPos feet, int height) {
		for (int i = 0; i < height; i++) {
			BlockPos q = feet.above(i);
			BlockState st = level.getBlockState(q);
			if (!st.getCollisionShape(level, q).isEmpty() || !st.getFluidState().isEmpty()) {
				return false;
			}
		}
		BlockPos below = feet.below();
		BlockState b = level.getBlockState(below);
		return !b.getCollisionShape(level, below).isEmpty() && b.getFluidState().isEmpty();
	}

	/**
	 * Случайное место вокруг игрока на расстоянии minD..maxD, достаточно тёмное.
	 * view: 0 где угодно, 1 в поле зрения, 2 вне поля зрения.
	 */
	static BlockPos findSpot(ServerLevel level, ServerPlayer p, double minD, double maxD, int maxBright, int height, int view) {
		ThreadLocalRandom r = ThreadLocalRandom.current();
		Vec3 c = p.position();
		int cy = p.getBlockY();
		for (int i = 0; i < 40; i++) {
			double a = r.nextDouble(Math.PI * 2);
			double d = r.nextDouble(minD, maxD);
			int x = (int) Math.floor(c.x + Math.cos(a) * d);
			int z = (int) Math.floor(c.z + Math.sin(a) * d);
			if (!level.hasChunkAt(new BlockPos(x, cy, z))) {
				continue;
			}
			for (int dy = 0; dy <= 8; dy++) {
				for (int sign = 1; sign >= -1; sign -= 2) {
					if (dy == 0 && sign == -1) {
						continue;
					}
					BlockPos feet = new BlockPos(x, cy + dy * sign, z);
					if (!standable(level, feet, height)) {
						continue;
					}
					if (brightness(level, feet) > maxBright) {
						continue;
					}
					Vec3 mid = Vec3.atBottomCenterOf(feet).add(0, 1.5, 0);
					if (view == 1 && !isLooking(p, mid, 0.6)) {
						continue;
					}
					if (view == 2 && isLooking(p, mid, 0.3)) {
						continue;
					}
					return feet;
				}
			}
		}
		return null;
	}

	/** Ждёт, пока блоки в точках загрузятся, потом выполняет действие (до maxTicks, иначе всё равно выполняет). */
	static void whenLoaded(ServerLevel level, List<BlockPos> points, int maxTicks, Runnable then) {
		boolean ok = true;
		for (BlockPos q : points) {
			if (!level.hasChunkAt(q)) {
				ok = false;
				break;
			}
		}
		if (ok || maxTicks <= 0) {
			then.run();
			return;
		}
		later(5, () -> whenLoaded(level, points, maxTicks - 5, then));
	}
}
