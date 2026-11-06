package ru.watcher;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Поле: вторая локация (в небе, y=200), куда игрока переносит в воспоминания.
 * Куда ни посмотри пшеница. Взгляд Пугала смотрит на север: слева (запад) деревня, справа (восток) лес.
 */
final class Field {

	static final int CX = 1200;
	static final int CZ = 1200;
	/** Земля (грядка) на y=199, пшеница на y=200. */
	static final int GY = 199;
	/** Половина стороны поля. */
	static final int R = 46;

	/** Глаза Пугала: стоит на невидимом барьере, смотрит на север и чуть вниз. */
	static final Vec3 CAM = new Vec3(CX + 0.5, 202.0, CZ + 0.5);
	static final float CAM_YAW = 180f;
	static final float CAM_PITCH = 10f;

	/** Вход в лес (северо-восток, виден справа спереди) и деревня (слева спереди). */
	static final Vec3 FOREST_MOUTH = new Vec3(CX + 31.5, 200, CZ - 36.5);
	static final Vec3 VILLAGE_GATE = new Vec3(CX - 24.5, 200, CZ - 30.5);
	/** Место перед камерой, где «стоят» герои сценок (10 блоков впереди). */
	static final Vec3 STAGE = new Vec3(CX + 0.5, 200, CZ - 9.5);

	private static final Vec3 V = new Vec3(CX, 200, CZ);
	private static boolean building = false;

	private Field() {}

	static int x0() {
		return CX - R;
	}

	static int x1() {
		return CX + R;
	}

	static int z0() {
		return CZ - R;
	}

	static int z1() {
		return CZ + R;
	}

	/** Построить поле, если ещё не построено, потом выполнить done. */
	static void ensure(ServerLevel level, Runnable done) {
		if (Quest.fieldBuilt) {
			done.run();
			return;
		}
		if (building) {
			Util.later(20, () -> ensure(level, done));
			return;
		}
		building = true;
		Util.run(level, V, "forceload add " + x0() + " " + z0() + " " + x1() + " " + z1());
		List<BlockPos> corners = List.of(new BlockPos(x0(), 200, z0()), new BlockPos(x1(), 200, z1()),
				new BlockPos(x0(), 200, z1()), new BlockPos(x1(), 200, z0()), new BlockPos(CX, 200, CZ));
		Util.whenLoaded(level, corners, 600, () -> {
			build(level);
			Quest.fieldBuilt = true;
			building = false;
			Quest.save(level.getServer());
			// ещё немного держим загрузку, чтобы блоки точно записались, потом отпускаем
			Util.later(60, () -> Util.run(level, V, "forceload remove " + x0() + " " + z0() + " " + x1() + " " + z1()));
			done.run();
		});
	}

	/** Большая заливка: сама режется по высоте, чтобы не упереться в предел блоков за одну команду. */
	private static void fill(ServerLevel l, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		long area = (long) (Math.abs(x2 - x1) + 1) * (Math.abs(z2 - z1) + 1);
		int layers = (int) Math.max(1, 30000 / Math.max(1, area));
		for (int y = y1; y <= y2; y += layers) {
			Util.run(l, V, "fill " + x1 + " " + y + " " + z1 + " " + x2 + " " + Math.min(y + layers - 1, y2) + " " + z2 + " " + block);
		}
	}

	private static void set(ServerLevel l, int x, int y, int z, String block) {
		Util.run(l, V, "setblock " + x + " " + y + " " + z + " " + block);
	}

	static void build(ServerLevel l) {
		int x0 = x0(), x1 = x1(), z0 = z0(), z1 = z1();
		// чистое небо над полем, земля, грядки и пшеница
		fill(l, x0, 200, z0, x1, 236, z1, "minecraft:air");
		fill(l, x0, 190, z0, x1, 198, z1, "minecraft:dirt");
		fill(l, x0, GY, z0, x1, GY, z1, "minecraft:farmland[moisture=7]");
		fill(l, x0, 200, z0, x1, 200, z1, "minecraft:wheat[age=7]");

		// лес: стены из хвои со всех сторон, чтобы не было видно края неба; с востока толще
		String leaves = "minecraft:spruce_leaves[persistent=true]";
		fill(l, x0, 200, z0, x1, 226, z0 + 4, leaves);
		fill(l, x0, 200, z1 - 4, x1, 226, z1, leaves);
		fill(l, x0, 200, z0, x0 + 4, 226, z1, leaves);
		fill(l, x1 - 13, 200, z0, x1, 232, z1, leaves);
		for (int x = x0 + 2; x < x1; x += 5) {
			fill(l, x, 200, z0 + 5, x, 214, z0 + 5, "minecraft:spruce_log");
			fill(l, x, 200, z1 - 5, x, 214, z1 - 5, "minecraft:spruce_log");
		}
		for (int z = z0 + 2; z < z1; z += 5) {
			fill(l, x0 + 5, 200, z, x0 + 5, 214, z, "minecraft:spruce_log");
			fill(l, x1 - 14, 200, z, x1 - 14, 216, z, "minecraft:spruce_log");
		}
		// тропа в лес на северо-востоке: тоннель в хвое
		int tz = (int) Math.floor(FOREST_MOUTH.z);
		fill(l, x1 - 14, 200, tz - 1, x1 - 4, 203, tz + 1, "minecraft:air");
		fill(l, x1 - 14, GY, tz - 1, x1 - 4, GY, tz + 1, "minecraft:dirt_path");

		// деревня на западе: четыре дома с тёплым светом в окнах
		for (int i = 0; i < 4; i++) {
			int hx = CX - 30;
			int hz = CZ - 38 + i * 12;
			fill(l, hx, GY, hz, hx + 6, GY, hz + 6, "minecraft:oak_planks");
			Util.run(l, V, "fill " + hx + " 200 " + hz + " " + (hx + 6) + " 204 " + (hz + 6) + " minecraft:oak_planks hollow");
			fill(l, hx - 1, 205, hz - 1, hx + 7, 205, hz + 7, "minecraft:spruce_slab[type=bottom]");
			set(l, hx + 6, 200, hz + 3, "minecraft:air");
			set(l, hx + 6, 201, hz + 3, "minecraft:air");
			set(l, hx + 6, 201, hz + 1, "minecraft:glass");
			set(l, hx + 6, 201, hz + 5, "minecraft:glass");
			set(l, hx + 3, 200, hz + 3, "minecraft:lantern");
		}

		// «руки» Пугала по краям поля зрения и невидимая опора под ногами
		fill(l, CX - 5, 203, CZ - 4, CX - 2, 203, CZ - 4, "minecraft:oak_fence");
		fill(l, CX + 2, 203, CZ - 4, CX + 5, 203, CZ - 4, "minecraft:oak_fence");
		set(l, CX - 5, 202, CZ - 4, "minecraft:hay_block");
		set(l, CX + 5, 202, CZ - 4, "minecraft:hay_block");
		set(l, CX, 201, CZ, "minecraft:barrier");
	}
}
