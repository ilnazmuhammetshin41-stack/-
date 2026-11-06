package ru.watcher;

import java.util.ArrayDeque;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Очередь построек. Большие заливки не выполняются все сразу (ноутбук подвисает), а по чуть-чуть за тик:
 * за один тик не больше ~25 000 блоков. Порядок сохраняется, действие then выполняется после всех команд перед ним.
 */
final class Builder {

	private record Job(Runnable run, int cost) {}

	private static final ArrayDeque<Job> QUEUE = new ArrayDeque<>();
	/** Сколько блоков (условно) можно изменить за один тик. */
	private static final int BUDGET = 25000;

	private Builder() {}

	/** Поставить команду в очередь; cost: сколько блоков она меняет (для заливок). */
	static void cmd(ServerLevel l, Vec3 at, String command, int cost) {
		QUEUE.add(new Job(() -> Util.run(l, at, command), cost));
	}

	static void cmd(ServerLevel l, Vec3 at, String command) {
		cmd(l, at, command, 300);
	}

	/** Выполнить действие после всех уже стоящих в очереди команд. */
	static void then(Runnable r) {
		QUEUE.add(new Job(r, 0));
	}

	static boolean busy() {
		return !QUEUE.isEmpty();
	}

	static int size() {
		return QUEUE.size();
	}

	static void reset() {
		QUEUE.clear();
	}

	/** Вызывается каждый тик сервера. */
	static void tick() {
		int spent = 0;
		while (!QUEUE.isEmpty() && spent < BUDGET) {
			Job j = QUEUE.poll();
			spent += Math.max(1, j.cost());
			try {
				j.run().run();
			} catch (Exception e) {
				Util.LOGGER.warn("[watcher] ошибка в постройке: {}", e.toString());
				Util.failures++;
			}
		}
	}
}
