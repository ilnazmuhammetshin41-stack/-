package ru.watcher;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Поле: вторая локация в небе над стартом (чанки там уже созданы, поэтому нового мира генерировать не нужно),
 * куда игрока переносит в воспоминания. Куда ни посмотри пшеница. Взгляд Пугала смотрит на север:
 * слева (запад) деревня, справа (восток) лес. Поле лёгкое (73x73) и строится заранее, по чуть-чуть за тик.
 */
final class Field {

	/** Центр поля по x и z (задаётся один раз у старта игры). */
	static int CX = 0;
	static int CZ = 0;
	/** Грядка на y=270, пшеница на y=271. Высоко над миром, чтобы поле почти не было видно с земли. */
	static final int GY = 270;
	static final int WY = GY + 1;
	/** Половина стороны поля. */
	static final int R = 36;

	static final float CAM_YAW = 180f;
	static final float CAM_PITCH = 10f;

	/** Глаза Пугала, вход в лес (справа спереди), ворота деревни (слева спереди), место героев сценок. */
	static Vec3 CAM;
	static Vec3 FOREST_MOUTH;
	static Vec3 VILLAGE_GATE;
	static Vec3 STAGE;

	private static boolean building = false;
	private static final List<Runnable> WAITING = new ArrayList<>();

	static {
		setCenter(0, 0);
	}

	private Field() {}

	static void setCenter(int x, int z) {
		CX = x;
		CZ = z;
		CAM = new Vec3(x + 0.5, WY + 2.0, z - 1.5);          // на 2 блока вперёд от центра, руки Пугала оказываются по бокам
		FOREST_MOUTH = new Vec3(x + 31.5, WY, z - 28.5);
		VILLAGE_GATE = new Vec3(x - 19.5, WY, z - 22.5);
		STAGE = new Vec3(x + 0.5, WY, z - 9.5);
	}

	/** Если центр поля ещё не выбран, выбрать над игроком. */
	static void chooseIfNeeded(ServerPlayer p) {
		if (!Quest.fieldSet) {
			Quest.fieldX = (int) Math.floor(p.getX());
			Quest.fieldZ = (int) Math.floor(p.getZ());
			Quest.fieldSet = true;
			Quest.fieldBuilt = false;
			Quest.save(((ServerLevel) p.level()).getServer());
		}
		setCenter(Quest.fieldX, Quest.fieldZ);
	}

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

	/** Построить поле (если ещё не построено) и выполнить done, когда оно готово. */
	static void ensure(ServerLevel level, Runnable done) {
		if (Quest.fieldBuilt) {
			if (done != null) {
				done.run();
			}
			return;
		}
		if (done != null) {
			WAITING.add(done);
		}
		if (building) {
			return;
		}
		building = true;
		setCenter(Quest.fieldX, Quest.fieldZ);
		Vec3 v = new Vec3(CX, WY, CZ);
		Util.run(level, v, "forceload add " + x0() + " " + z0() + " " + x1() + " " + z1());
		List<BlockPos> corners = List.of(new BlockPos(x0(), 100, z0()), new BlockPos(x1(), 100, z1()),
				new BlockPos(x0(), 100, z1()), new BlockPos(x1(), 100, z0()), new BlockPos(CX, 100, CZ));
		Util.whenLoaded(level, corners, 600, () -> {
			build(level);
			Builder.then(() -> {
				Quest.fieldBuilt = true;
				Quest.save(level.getServer());
				building = false;
				Util.later(80, () -> Util.run(level, v, "forceload remove " + x0() + " " + z0() + " " + x1() + " " + z1()));
				flush();
			});
		});
	}

	private static void flush() {
		List<Runnable> run = new ArrayList<>(WAITING);
		WAITING.clear();
		for (Runnable r : run) {
			r.run();
		}
	}

	static void reset() {
		building = false;
		WAITING.clear();
	}

	/** Большая заливка: сама режется по высоте и ставится в очередь. */
	private static void fill(ServerLevel l, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		Vec3 v = new Vec3(CX, WY, CZ);
		long area = (long) (Math.abs(x2 - x1) + 1) * (Math.abs(z2 - z1) + 1);
		int layers = (int) Math.max(1, 30000 / Math.max(1, area));
		for (int y = y1; y <= y2; y += layers) {
			int top = Math.min(y + layers - 1, y2);
			Builder.cmd(l, v, "fill " + x1 + " " + y + " " + z1 + " " + x2 + " " + top + " " + z2 + " " + block,
					(int) (area * (top - y + 1)));
		}
	}

	private static void set(ServerLevel l, int x, int y, int z, String block) {
		Builder.cmd(l, new Vec3(CX, WY, CZ), "setblock " + x + " " + y + " " + z + " " + block, 1);
	}

	static void build(ServerLevel l) {
		int x0 = x0(), x1 = x1(), z0 = z0(), z1 = z1();
		Vec3 v = new Vec3(CX, WY, CZ);
		// чистое небо над полем, земля, грядки и пшеница
		fill(l, x0, WY, z0, x1, WY + 24, z1, "minecraft:air");
		fill(l, x0, GY - 5, z0, x1, GY - 1, z1, "minecraft:dirt");
		fill(l, x0, GY, z0, x1, GY, z1, "minecraft:farmland[moisture=7]");
		fill(l, x0, WY, z0, x1, WY, z1, "minecraft:wheat[age=7]");

		// лес: тонкие стены из хвои со всех сторон (края неба не видно); с востока толще
		String leaves = "minecraft:spruce_leaves[persistent=true]";
		fill(l, x0, WY, z0, x1, WY + 20, z0 + 1, leaves);
		fill(l, x0, WY, z1 - 1, x1, WY + 20, z1, leaves);
		fill(l, x0, WY, z0, x0 + 1, WY + 20, z1, leaves);
		fill(l, x1 - 3, WY, z0, x1, WY + 22, z1, leaves);
		for (int x = x0 + 3; x < x1; x += 6) {
			fill(l, x, WY, z0 + 2, x, WY + 9, z0 + 2, "minecraft:spruce_log");
			fill(l, x, WY, z1 - 2, x, WY + 9, z1 - 2, "minecraft:spruce_log");
		}
		for (int z = z0 + 3; z < z1; z += 6) {
			fill(l, x0 + 2, WY, z, x0 + 2, WY + 9, z, "minecraft:spruce_log");
			fill(l, x1 - 4, WY, z, x1 - 4, WY + 10, z, "minecraft:spruce_log");
		}
		// тропа в лес на северо-востоке: короткий тоннель в хвое
		int tz = CZ - 29;
		fill(l, x1 - 3, WY, tz - 1, x1 - 1, WY + 2, tz + 1, "minecraft:air");
		fill(l, x1 - 3, GY, tz - 1, x1 - 1, GY, tz + 1, "minecraft:dirt_path");

		// деревня на западе: четыре дома с тёплым светом в окнах
		for (int i = 0; i < 4; i++) {
			int hx = CX - 27;
			int hz = CZ - 31 + i * 10;
			fill(l, hx, GY, hz, hx + 6, GY, hz + 6, "minecraft:oak_planks");
			Builder.cmd(l, v, "fill " + hx + " " + WY + " " + hz + " " + (hx + 6) + " " + (WY + 4) + " " + (hz + 6)
					+ " minecraft:oak_planks hollow", 245);
			fill(l, hx - 1, WY + 5, hz - 1, hx + 7, WY + 5, hz + 7, "minecraft:spruce_slab[type=bottom]");
			set(l, hx + 6, WY, hz + 3, "minecraft:air");
			set(l, hx + 6, WY + 1, hz + 3, "minecraft:air");
			set(l, hx + 6, WY + 1, hz + 1, "minecraft:glass");
			set(l, hx + 6, WY + 1, hz + 5, "minecraft:glass");
			set(l, hx + 3, WY, hz + 3, "minecraft:lantern");
		}

		// «руки» Пугала и опора под ногами ставятся отдельно (props), только на время сценок
	}
	/**
	 * Реквизит сценок: «руки» Пугала сразу перед глазами (по бокам, на 2 блока вперёд, чуть ниже глаз) и невидимая опора
	 * под ногами камеры. В бою с боссом реквизит убирается. Заодно стираются руки старой версии (4 блока вперёд).
	 */
	static void props(ServerLevel l, boolean on, Runnable done) {
		Vec3 v = new Vec3(CX, WY, CZ);
		int x0 = CX - 7;
		int x1 = CX + 7;
		int z0 = CZ - 7;
		int z1 = CZ + 7;
		Util.run(l, v, "forceload add " + x0 + " " + z0 + " " + x1 + " " + z1);
		List<BlockPos> pts = List.of(new BlockPos(x0, 100, z0), new BlockPos(x1, 100, z1), new BlockPos(CX, 100, CZ));
		Util.whenLoaded(l, pts, 100, () -> {
			// старые руки (z-4, y+3 и y+2) и новые места
			Util.run(l, v, "fill " + (CX - 6) + " " + (WY + 2) + " " + (CZ - 5) + " " + (CX + 6) + " " + (WY + 3) + " " + (CZ + 1) + " minecraft:air");
			Util.run(l, v, "setblock " + CX + " " + (WY + 1) + " " + CZ + " minecraft:air");
			Util.run(l, v, "setblock " + CX + " " + (WY + 1) + " " + (CZ - 2) + " " + (on ? "minecraft:barrier" : "minecraft:air"));
			if (on) {
				Util.run(l, v, "fill " + (CX - 4) + " " + (WY + 2) + " " + (CZ - 2) + " " + (CX - 1) + " " + (WY + 2) + " " + (CZ - 2) + " minecraft:oak_fence");
				Util.run(l, v, "fill " + (CX + 1) + " " + (WY + 2) + " " + (CZ - 2) + " " + (CX + 4) + " " + (WY + 2) + " " + (CZ - 2) + " minecraft:oak_fence");
				Util.run(l, v, "setblock " + (CX - 5) + " " + (WY + 2) + " " + (CZ - 2) + " minecraft:hay_block");
				Util.run(l, v, "setblock " + (CX + 5) + " " + (WY + 2) + " " + (CZ - 2) + " minecraft:hay_block");
			}
			Util.later(10, () -> Util.run(l, v, "forceload remove " + x0 + " " + z0 + " " + x1 + " " + z1));
			if (done != null) {
				done.run();
			}
		});
	}
}
