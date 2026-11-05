package ru.watcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Общие помощники: планировщик, команды, звук, поиск места, "смотрит ли игрок". */
final class Util {

	private Util() {}

	private record Task(long at, Runnable run) {}

	private static final List<Task> TASKS = new ArrayList<>();

	/** Счётчик тиков сервера (стоит на паузе вместе с игрой). */
	static long now = 0;

	static void later(int delayTicks, Runnable r) {
		TASKS.add(new Task(now + delayTicks, r));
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
				e.printStackTrace();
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

	// ====== Команды ======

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

	/** Играет звук только для одного игрока, из конкретной точки (даёт направление). */
	static void play(ServerLevel level, ServerPlayer p, String sound, String source, Vec3 at, double vol, double pitch) {
		run(level, at, "playsound minecraft:" + sound + " " + source + " " + p.getStringUUID() + " "
				+ n(at.x) + " " + n(at.y) + " " + n(at.z) + " " + n(vol) + " " + n(pitch));
	}

	static int brightness(ServerLevel level, BlockPos pos) {
		return level.getMaxLocalRawBrightness(pos);
	}

	// ====== Взгляд ======

	/** true, если точка попадает в конус взгляда игрока (cos угла: 0.8 ~ 37°, 0.975 ~ 13°). */
	static boolean isLooking(ServerPlayer p, Vec3 target, double cos) {
		Vec3 to = target.subtract(p.getEyePosition());
		double len = to.length();
		if (len < 1.0E-4) {
			return true;
		}
		return p.getLookAngle().dot(to.scale(1.0 / len)) > cos;
	}

	// ====== Поиск места ======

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
}
