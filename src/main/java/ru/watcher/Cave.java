package ru.watcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * «Нора»: закрытый подземный лабиринт 129x129 под землёй (64 узла-перекрёстка), вход через шахту с лестницей.
 * Внутри три зала с Глазами. Чем дольше игрок в пещере, тем хуже (давление растёт с 1-й по 20-ю минуту).
 */
final class Cave {

	static final int HALF = 64;
	static final int GRID = 8;
	static final int STEP = 14;
	/** Сколько ударов нужно, чтобы разбить Глаз. */
	static final int HITS_NEEDED = 6;

	private static boolean building = false;
	private static long lastHit = 0;
	private static long lastHum = -1000;
	private static long nextPain = 0;
	private static long nextWhisper = 0;
	private static long nextScare = 0;
	private static long nextDark = 0;
	private static int lastBand = 0;

	private Cave() {}

	// ====== Где игрок ======

	static boolean inCave(ServerPlayer p) {
		if (!Quest.caveBuilt) {
			return false;
		}
		double dx = Math.abs(p.getX() - Quest.exX);
		double dz = Math.abs(p.getZ() - Quest.exZ);
		boolean slab = p.getY() < Quest.caveY + 9 && dx <= HALF + 2 && dz <= HALF + 2;
		boolean shaft = dx <= 2.5 && dz <= 2.5 && p.getY() < Quest.caveSurface - 1;
		return slab || shaft;
	}

	static boolean atShaft(ServerPlayer p) {
		return Math.abs(p.getX() - (Quest.exX + 0.5)) < 1.6 && Math.abs(p.getZ() - (Quest.exZ + 0.5)) < 1.6
				&& p.getY() < Quest.caveSurface - 1 && p.getY() > Quest.caveY;
	}

	// ====== Ориентир: гул из-под земли (без компаса) ======

	static void guidance(ServerPlayer p, ServerLevel level) {
		if (!Quest.caveBuilt || !Quest.exSet || inCave(p)) {
			return;
		}
		if (Util.now - lastHum < 20 * 21) {
			return;
		}
		lastHum = Util.now;
		// громкость 14 слышна за ~220 блоков; направление слышно по звуку
		Util.play(p, "thewatcher:fx.hum", "master", new Vec3(Quest.exX + 0.5, p.getY(), Quest.exZ + 0.5), 14, 1.0);
	}

	private static boolean beamUp = false;
	private static boolean beamChunk = false;
	private static long nextBeamParticles = 0;

	/**
	 * Свет над входом в Нору (ориентир ночью), виден издалека: высокий белый столб (он есть, пока загружен чанк входа, поэтому
	 * чанк держится загруженным) и столб частиц, который виден за сотни блоков независимо от дальности прорисовки.
	 * Пока сцена у входа не сыграна, держится; потом пропадает.
	 */
	static void beam(ServerLevel level, boolean on) {
		Vec3 at = new Vec3(Quest.exX + 0.5, Quest.caveSurface, Quest.exZ + 0.5);
		if (!on) {
			if (beamUp) {
				Util.tryRun(level, at, "kill @e[tag=watcher_beam]");
			}
			if (beamChunk) {
				Util.tryRun(level, at, "forceload remove " + Quest.exX + " " + Quest.exZ);
			}
			beamUp = false;
			beamChunk = false;
			return;
		}
		if (!Quest.caveBuilt || !Quest.exSet) {
			return;
		}
		if (!beamChunk) {
			beamChunk = true;
			Util.run(level, at, "forceload add " + Quest.exX + " " + Quest.exZ);
		}
		if (Util.now >= nextBeamParticles) {
			nextBeamParticles = Util.now + 20;
			for (int h : new int[] {15, 45, 80}) {
				Util.run(level, at, "particle minecraft:end_rod " + Util.n(at.x) + " " + Util.n(at.y + h) + " " + Util.n(at.z)
						+ " 0.25 18 0.25 0 70 force");
			}
		}
		if (beamUp || !level.hasChunkAt(new BlockPos(Quest.exX, 64, Quest.exZ))) {
			return;
		}
		beamUp = true;
		Util.tryRun(level, at, "kill @e[tag=watcher_beam]");          // остаток прошлой сессии
		Util.run(level, at, "summon block_display " + Util.n(at.x - 0.6) + " " + Util.n(at.y + 1) + " " + Util.n(at.z - 0.6)
				+ " {Tags:[\"watcher_beam\"],block_state:{Name:\"minecraft:white_concrete\"},view_range:8.0f,"
				+ "brightness:{block:15,sky:15},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
				+ "scale:[1.2f,300f,1.2f],translation:[0f,0f,0f]}}");
	}

	static void resetBeam() {
		beamUp = false;
		beamChunk = false;
	}

	/** Текст с координатами входа (команда coords). */
	static String coords(boolean eyes) {
		if (!Quest.exSet) {
			return "Вход в Нору ещё не выбран";
		}
		String s = "Вход в Нору: X " + Quest.exX + ", Z " + Quest.exZ + (Quest.caveBuilt ? ", Y " + (Quest.caveSurface + 1) : "")
				+ (Quest.caveBuilt ? "" : " (ещё строится)");
		if (eyes && Quest.caveBuilt) {
			for (int k = 0; k < 3; k++) {
				s += "\nЗал с Глазом " + (k + 1) + (Quest.eyeDone[k] ? " (закрыт)" : "") + ": X " + Quest.eyeX[k] + ", Y " + Quest.eyeY[k] + ", Z " + Quest.eyeZ[k];
			}
		}
		return s;
	}

	// ====== Постройка ======

	private static boolean loadedAround(ServerLevel level, int x, int z, int a) {
		return level.hasChunkAt(new BlockPos(x, 64, z)) && level.hasChunkAt(new BlockPos(x - a, 64, z - a))
				&& level.hasChunkAt(new BlockPos(x + a, 64, z + a)) && level.hasChunkAt(new BlockPos(x - a, 64, z + a))
				&& level.hasChunkAt(new BlockPos(x + a, 64, z - a));
	}

	/** Вход ищем рядом со стартом на суше, там, где мир уже создан (не нужно генерировать новые чанки). */
	static int[] chooseEntrance(ServerLevel level, ServerPlayer p) {
		int a = HALF + 4;
		for (int dist : new int[] {70, 90, 110, 60}) {
			for (int k = 0; k < 16; k++) {
				double ang = Util.randD(0, Math.PI * 2);
				int x = (int) Math.floor(p.getX() + Math.cos(ang) * dist);
				int z = (int) Math.floor(p.getZ() + Math.sin(ang) * dist);
				if (!loadedAround(level, x, z, a)) {
					continue;
				}
				int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
				if (sy < 63 || !level.getBlockState(new BlockPos(x, sy - 1, z)).getFluidState().isEmpty()) {
					continue;
				}
				return new int[] {x, z};
			}
		}
		return new int[] {(int) Math.floor(p.getX()) + 70, (int) Math.floor(p.getZ())};
	}

	/** Заранее (в первую минуту дня): выбрать вход и построить Нору понемногу, по чуть-чуть за тик. */
	static void prebuild(ServerPlayer p, ServerLevel level) {
		if (Quest.caveBuilt || building) {
			return;
		}
		int[] spot = chooseEntrance(level, p);
		Quest.exX = spot[0];
		Quest.exZ = spot[1];
		Quest.exSet = true;
		build(level);
	}

	/** Строит пещеру вокруг входа Quest.exX/exZ. */
	static void build(ServerLevel level) {
		if (building) {
			return;
		}
		building = true;
		int ex = Quest.exX;
		int ez = Quest.exZ;
		if (!level.hasChunkAt(new BlockPos(ex, 64, ez))) {
			building = false;
			return;
		}
		final int fx = ex;
		final int fz = ez;
		int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, fx, fz);
		int y0 = Math.max(-40, Math.min(100, sy - 38));
		Quest.caveY = y0;
		Quest.caveSurface = sy;
		Vec3 at = new Vec3(fx, sy, fz);
		int a = HALF + 4;
		Util.run(level, at, "forceload add " + (fx - a) + " " + (fz - a) + " " + (fx + a) + " " + (fz + a));
		List<BlockPos> pts = List.of(new BlockPos(fx - a, y0, fz - a), new BlockPos(fx + a, y0, fz + a),
				new BlockPos(fx - a, y0, fz + a), new BlockPos(fx + a, y0, fz - a), new BlockPos(fx, y0, fz));
		Util.whenLoaded(level, pts, 600, () -> {
			doBuild(level, fx, fz, y0, sy);
			Builder.then(() -> {
				Quest.caveBuilt = true;
				building = false;
				Quest.save(level.getServer());
				Util.later(80, () -> Util.run(level, at, "forceload remove " + (fx - a) + " " + (fz - a) + " " + (fx + a) + " " + (fz + a)));
			});
		});
	}

	private static void fill(ServerLevel l, Vec3 at, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		long area = (long) (Math.abs(x2 - x1) + 1) * (Math.abs(z2 - z1) + 1);
		int layers = (int) Math.max(1, 30000 / Math.max(1, area));
		for (int y = y1; y <= y2; y += layers) {
			int top = Math.min(y + layers - 1, y2);
			Builder.cmd(l, at, "fill " + x1 + " " + y + " " + z1 + " " + x2 + " " + top + " " + z2 + " " + block,
					(int) (area * (top - y + 1)));
		}
	}

	private static void set(ServerLevel l, Vec3 at, int x, int y, int z, String block) {
		Builder.cmd(l, at, "setblock " + x + " " + y + " " + z + " " + block, 1);
	}

	/** Узлы лабиринта по спирали от центра (порядок прохода). Возвращает пары {gx, gz}. */
	static List<int[]> spiral() {
		List<int[]> path = new ArrayList<>();
		int x = 3;
		int z = 3;
		path.add(new int[] {x, z});
		int[][] dirs = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
		int[] lens = {1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 7};   // 63 шага = 64 узла сетки 8x8
		int d = 0;
		for (int len : lens) {
			for (int k = 0; k < len; k++) {
				x += dirs[d][0];
				z += dirs[d][1];
				path.add(new int[] {x, z});
			}
			d = (d + 1) % 4;
		}
		return path;
	}

	private static int nodeX(int ex, int gx) {
		return ex - 3 * STEP + gx * STEP;
	}

	private static int nodeZ(int ez, int gz) {
		return ez - 3 * STEP + gz * STEP;
	}

	private static void carve(ServerLevel l, Vec3 at, int x1, int z1, int x2, int z2, int y0, int halfW, int h) {
		fill(l, at, Math.min(x1, x2) - halfW, y0 + 1, Math.min(z1, z2) - halfW,
				Math.max(x1, x2) + halfW, y0 + h, Math.max(z1, z2) + halfW, "minecraft:air");
	}

	private static final String[] ORES = {"deepslate_coal_ore", "deepslate_coal_ore", "deepslate_coal_ore", "deepslate_iron_ore",
			"deepslate_iron_ore", "deepslate_iron_ore", "deepslate_copper_ore", "deepslate_copper_ore", "deepslate_gold_ore",
			"deepslate_redstone_ore", "deepslate_redstone_ore", "deepslate_lapis_ore", "deepslate_diamond_ore", "deepslate_diamond_ore", "deepslate_emerald_ore"};

	private static void doBuild(ServerLevel l, int ex, int ez, int y0, int sy) {
		Vec3 at = new Vec3(ex, sy, ez);
		// 1) сплошная плита камня: закрывает чужие пещеры, воду и лаву
		fill(l, at, ex - HALF, y0 - 1, ez - HALF, ex + HALF, y0 + 7, ez + HALF, "minecraft:deepslate");

		// 2) шахта: гильза 5x5, внутри 3x3 воздуха, лестница у южной стены
		fill(l, at, ex - 2, y0, ez - 2, ex + 2, sy + 2, ez + 2, "minecraft:deepslate_bricks");
		fill(l, at, ex - 1, y0 + 1, ez - 1, ex + 1, sy + 3, ez + 1, "minecraft:air");

		// 3) лабиринт
		List<int[]> path = spiral();
		for (int i = 0; i < path.size(); i++) {
			int[] n = path.get(i);
			int nx = nodeX(ex, n[0]);
			int nz = nodeZ(ez, n[1]);
			carve(l, at, nx, nz, nx, nz, y0, i == 0 ? 1 : 2, 3);     // у шахты 3x3: опорная стена лестницы остаётся
			if (i + 1 < path.size()) {
				int[] m = path.get(i + 1);
				carve(l, at, nx, nz, nodeX(ex, m[0]), nodeZ(ez, m[1]), y0, 1, 3);
			}
		}
		// ложные ходы между соседними узлами: петли, чтобы можно было заблудиться
		Random rnd = new Random(ex * 31L + ez);
		for (int i = 0; i < path.size(); i++) {
			for (int j = i + 2; j < path.size(); j++) {
				int[] a = path.get(i);
				int[] b = path.get(j);
				if (Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) == 1 && rnd.nextDouble() < 0.3) {
					carve(l, at, nodeX(ex, a[0]), nodeZ(ez, a[1]), nodeX(ex, b[0]), nodeZ(ez, b[1]), y0, 1, 3);
				}
			}
		}
		// дополнительные комнаты 9x9: на каждом пятом узле пути (кроме залов с Глазами)
		for (int i = 5; i < path.size(); i += 5) {
			int rx = nodeX(ex, path.get(i)[0]);
			int rz = nodeZ(ez, path.get(i)[1]);
			fill(l, at, rx - 4, y0 + 1, rz - 4, rx + 4, y0 + 4, rz + 4, "minecraft:air");
		}
		// лестница вдоль южной стены шахты, сверху донизу (после коридоров, чтобы их вырезы её не стёрли)
		fill(l, at, ex, y0 + 1, ez + 1, ex, sy + 1, ez + 1, "minecraft:ladder[facing=north]");
		// паутина в углах
		for (int k = 0; k < 30; k++) {
			int[] n = path.get(rnd.nextInt(path.size()));
			set(l, at, nodeX(ex, n[0]) + (rnd.nextBoolean() ? 2 : -2), y0 + 3, nodeZ(ez, n[1]) + (rnd.nextBoolean() ? 2 : -2), "minecraft:cobweb");
		}
		// руды в стенах коридоров (уголь, железо, медь, золото, редстоун, лазурит, изредка алмазы)
		for (int i = 0; i + 1 < path.size(); i++) {
			int[] a = path.get(i);
			int[] b = path.get(i + 1);
			int ax = nodeX(ex, a[0]);
			int az = nodeZ(ez, a[1]);
			int bx = nodeX(ex, b[0]);
			int bz = nodeZ(ez, b[1]);
			int count = 6 + rnd.nextInt(4);                    // раньше в среднем 1.5 на проход, теперь около 7.5
			for (int c = 0; c < count; c++) {
				int along = 1 + rnd.nextInt(STEP - 2);
				int side = rnd.nextBoolean() ? 2 : -2;
				int ox = ax == bx ? ax + side : ax + Integer.signum(bx - ax) * along;
				int oz = az == bz ? az + side : az + Integer.signum(bz - az) * along;
				set(l, at, ox, y0 + 1 + rnd.nextInt(3), oz, "minecraft:" + ORES[rnd.nextInt(ORES.length)]);
			}
		}

		// сундуки с добычей у стен коридоров
		for (int k = 0; k < 10; k++) {
			int[] n = path.get(3 + rnd.nextInt(path.size() - 6));
			int cx = nodeX(ex, n[0]) + 2;
			int cz = nodeZ(ez, n[1]) + 2 - 4 * rnd.nextInt(2);
			set(l, at, cx, y0 + 1, cz, "minecraft:chest[facing=west]{LootTable:\"thewatcher:chests/cave\"}");
		}

		// 4) три зала с Глазами: на трети, на двух третях и в конце пути (22-й, 43-й и 64-й узел)
		for (int k = 0; k < 3; k++) {
			int[] n = path.get((path.size() - 1) * (k + 1) / 3);
			int nx = nodeX(ex, n[0]);
			int nz = nodeZ(ez, n[1]);
			fill(l, at, nx - 6, y0 + 1, nz - 6, nx + 6, y0 + 5, nz + 6, "minecraft:air");
			fill(l, at, nx - 6, y0, nz - 6, nx + 6, y0, nz + 6, "minecraft:polished_blackstone_bricks");
			set(l, at, nx, y0 + 1, nz, "minecraft:chiseled_deepslate");
			for (int dx = -5; dx <= 5; dx += 10) {
				for (int dz = -5; dz <= 5; dz += 10) {
					fill(l, at, nx + dx, y0 + 1, nz + dz, nx + dx, y0 + 4, nz + dz, "minecraft:polished_blackstone_bricks");
					set(l, at, nx + dx, y0 + 5, nz + dz, "minecraft:wither_skeleton_skull");
				}
			}
			Quest.eyeX[k] = nx;
			Quest.eyeY[k] = y0 + 1;
			Quest.eyeZ[k] = nz;
			if (!Quest.eyeDone[k]) {
				final int kk = k;
				final int fy = y0 + 1;
				Builder.then(() -> spawnEye(l, kk, nx, fy, nz));
			}
		}
	}

	private static void spawnEye(ServerLevel l, int k, int nx, int y, int nz) {
		Vec3 at = new Vec3(nx + 0.5, y + 2, nz + 0.5);
		UUID vis = UUID.randomUUID();
		Util.run(l, at, "summon item_display " + Util.n(nx + 0.5) + " " + Util.n(y + 2.6) + " " + Util.n(nz + 0.5)
				+ " {UUID:" + Util.uuidNbt(vis) + ",Tags:[\"watcher_eye_vis\",\"watcher_eye_" + k + "\"],"
				+ "item:{id:\"minecraft:ender_eye\",count:1},billboard:\"center\","
				+ "brightness:{block:9,sky:0},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
				+ "scale:[1.8f,1.8f,1.8f],translation:[0f,0f,0f]}}");
		Util.run(l, at, "summon interaction " + Util.n(nx + 0.5) + " " + Util.n(y + 1.0) + " " + Util.n(nz + 0.5)
				+ " {Tags:[\"watcher_eye_hit\",\"watcher_eye_" + k + "\"],width:1.6f,height:2.2f}");
	}

	// ====== Путь по коридорам (для Пугала, которое ходит за игроком в пещере) ======

	private static List<Vec3> poly = new ArrayList<>();
	private static int polyEx = Integer.MIN_VALUE;
	private static int polyEz = Integer.MIN_VALUE;

	/** Ломаная вдоль ходов лабиринта, шаг около блока (центры блоков на уровне пола). */
	static List<Vec3> polyline() {
		if (!Quest.caveBuilt) {
			return List.of();
		}
		if (poly.isEmpty() || polyEx != Quest.exX || polyEz != Quest.exZ) {
			polyEx = Quest.exX;
			polyEz = Quest.exZ;
			List<Vec3> out = new ArrayList<>();
			List<int[]> path = spiral();
			double y = Quest.caveY + 1;
			for (int i = 0; i + 1 < path.size(); i++) {
				int ax = nodeX(polyEx, path.get(i)[0]);
				int az = nodeZ(polyEz, path.get(i)[1]);
				int bx = nodeX(polyEx, path.get(i + 1)[0]);
				int bz = nodeZ(polyEz, path.get(i + 1)[1]);
				for (int k = 0; k < STEP; k++) {
					out.add(new Vec3(ax + Integer.signum(bx - ax) * k + 0.5, y, az + Integer.signum(bz - az) * k + 0.5));
				}
			}
			int[] last = path.get(path.size() - 1);
			out.add(new Vec3(nodeX(polyEx, last[0]) + 0.5, y, nodeZ(polyEz, last[1]) + 0.5));
			poly = out;
		}
		return poly;
	}

	/** Номер точки ломаной, ближайшей к pos (по горизонтали). */
	static int nearestIndex(Vec3 pos) {
		List<Vec3> line = polyline();
		int best = 0;
		double bd = Double.MAX_VALUE;
		for (int i = 0; i < line.size(); i++) {
			double dx = line.get(i).x - pos.x;
			double dz = line.get(i).z - pos.z;
			double d = dx * dx + dz * dz;
			if (d < bd) {
				bd = d;
				best = i;
			}
		}
		return best;
	}

	/** Место в коридоре в minD..maxD блоках от игрока, лучше вне поля зрения. null, если не нашлось. */
	static Vec3 spotOnPath(ServerLevel level, ServerPlayer p, double minD, double maxD) {
		List<Vec3> line = polyline();
		if (line.isEmpty()) {
			return null;
		}
		int pi = nearestIndex(p.position());
		Vec3 fallback = null;
		for (int k = 0; k < 60; k++) {
			int i = Util.rand(0, line.size() - 1);
			Vec3 at = line.get(i);
			double d = Math.hypot(at.x - p.getX(), at.z - p.getZ());
			if (d < minD || d > maxD || Math.abs(i - pi) < 8) {
				continue;
			}
			if (!level.hasChunkAt(BlockPos.containing(at.x, at.y, at.z)) || !Util.standable(level, BlockPos.containing(at.x, at.y, at.z), 3)) {
				continue;
			}
			if (!Util.isLooking(p, at.add(0, 1.5, 0), 0.3)) {
				return at;
			}
			fallback = at;
		}
		return fallback;
	}

	// ====== Удары по Глазу ======

	static void hit(ServerPlayer p, Entity eye) {
		int idx = -1;
		for (String t : eye.entityTags()) {
			if (t.startsWith("watcher_eye_") && t.length() == 13 && Character.isDigit(t.charAt(12))) {
				idx = t.charAt(12) - '0';
			}
		}
		if (idx < 0 || idx > 2 || Quest.eyeDone[idx] || Util.now - lastHit < 6) {
			return;
		}
		lastHit = Util.now;
		Quest.eyeHits[idx]++;
		ServerLevel level = (ServerLevel) p.level();
		Vec3 at = eye.position().add(0, 1.5, 0);
		Util.run(level, at, "particle minecraft:dust{color:[1.0,0.0,0.0],scale:1.2} " + Util.n(at.x) + " " + Util.n(at.y) + " "
				+ Util.n(at.z) + " 0.4 0.4 0.4 0 20 force");
		Util.playHead(p, "minecraft:entity.enderman.hurt", "master", 1.2, 0.5 + Quest.eyeHits[idx] * 0.05);
		Util.bar(p, "§4Глаз: " + Quest.eyeHits[idx] + "/" + HITS_NEEDED);
		if (Quest.eyeHits[idx] >= HITS_NEEDED) {
			destroy(p, idx, level, at);
		}
	}

	/** Разрушить Глаз (по ударам или командой). */
	static void destroy(ServerPlayer p, int idx, ServerLevel level, Vec3 at) {
		Util.run(level, at, "kill @e[tag=watcher_eye_" + idx + ",distance=..40]");
		Util.run(level, at, "particle minecraft:large_smoke " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " 0.5 0.8 0.5 0.03 40 force");
		Util.playHead(p, "minecraft:entity.enderman.death", "master", 1.5, 0.5);
		Util.playHead(p, "minecraft:entity.lightning_bolt.thunder", "master", 1.0, 0.7);
		Quest.eyeHits[idx] = HITS_NEEDED;
		Quest.eyeDestroyed(p, idx);
	}

	// ====== Давление: с 1-й по 20-ю минуту всё хуже ======

	/** Минут в пещере до полного давления. */
	static final double FULL_MINUTES = 20.0;
	/** С какой минуты начинает мигать тьма (до этого обзор не мешает). */
	static final double DARK_FROM_MINUTE = 10.0;

	/** 0 до 1-й минуты в пещере, 1.0 на 20-й. */
	static double pressure(long caveTicks) {
		double minutes = caveTicks / 1200.0;
		return Math.max(0, Math.min(1, (minutes - 1.0) / (FULL_MINUTES - 1.0)));
	}

	static double pressureOf(ServerPlayer p) {
		if (Quest.phase != 2 || !inCave(p)) {
			return 0;
		}
		return pressure(Quest.caveTicks);
	}

	private static double lerp(double a, double b, double t) {
		return a + (b - a) * t;
	}

	/** Раз в 5 тиков, пока фаза 2 (пещера). */
	static void tick(ServerPlayer p, ServerLevel level) {
		boolean in = inCave(p);
		if (in) {
			Quest.caveTicks += 5;
		} else {
			Quest.caveTicks = Math.max(0, Quest.caveTicks - 10);   // на поверхности отпускает вдвое быстрее
			if (Quest.caveBuilt && Util.now % 100 == 0) {
				Util.bar(p, "§7Нора ждёт.");
			}
			return;
		}
		double k = pressure(Quest.caveTicks);
		long now = Util.now;

		// предупреждения по ходу нарастания
		int band = (int) Math.floor(k * 4);
		if (band > lastBand) {
			lastBand = band;
			Util.bar(p, switch (band) {
				case 1 -> "§8Воздух становится тяжелее.";
				case 2 -> "§7Стены сжимаются.";
				case 3 -> "§cТебе здесь не дышать.";
				default -> "§4Уходи. Сейчас же.";
			});
		}
		if (k <= 0) {
			lastBand = 0;
			return;
		}

		// тьма пульсирует только после 10-й минуты: сначала редко (раз в 30 с), к 20-й раз в 5 с
		double minutes = Quest.caveTicks / 1200.0;
		if (minutes >= DARK_FROM_MINUTE && now >= nextDark) {
			double d = Math.min(1, (minutes - DARK_FROM_MINUTE) / (FULL_MINUTES - DARK_FROM_MINUTE));
			nextDark = now + (long) lerp(600, 100, d);
			Util.runAs(p, "effect give @s minecraft:darkness " + (int) lerp(3, 9, k) + " 0 true");
		}
		// шёпот (голос Пугала) чаще и чаще
		if (now >= nextWhisper) {
			nextWhisper = now + (long) (20 * lerp(90, 12, k)) + Util.rand(0, 60);
			Ambient.whisperLine(p);
		}
		// боль: полсердца, но не смерть (защита от смерти включена до боя)
		if (k > 0.5 && now >= nextPain) {
			nextPain = now + (long) (20 * lerp(60, 7, (k - 0.5) * 2));
			int dmg = (int) Math.round(lerp(3, 9, k));
			Util.runAs(p, "damage @s " + dmg + " minecraft:magic");
		}
		// экранные страшилки (не чаще раза в ~3 минуты)
		if (k > 0.3 && now >= nextScare) {
			nextScare = now + 20L * Util.rand(60, 120);
			Scare.random(p);
		}
		// после 20-й минуты: слепота, тошнота, замедление
		if (k >= 1.0) {
			if (now % 200 == 0) {
				Util.runAs(p, "effect give @s minecraft:blindness 4 0 true");
				Util.runAs(p, "effect give @s minecraft:nausea 8 0 true");
			}
			Util.runAs(p, "effect give @s minecraft:slowness 6 1 true");
		}
	}
}
