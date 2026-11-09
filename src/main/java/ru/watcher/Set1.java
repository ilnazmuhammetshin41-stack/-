package ru.watcher;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Локация главы 1 в настоящем мире, на месте старта (без телепортов): ровное ночное поле 113x113 в кольце леса,
 * шест Пугала, огород пугал, мельница с подвалом, колодец, амбар, ворота с четырьмя столбами, за стеной деревня.
 * Строится по частям за тики (Builder), координаты от центра (Story.cx, gy, cz); север это -z.
 */
final class Set1 {

	static final int R = 56;
	/** Мельница: основание x[-31..-25], z[-13..-7]; рычаги на южной стене; подвал под люком. */
	static final int MX = -28;
	static final int MZ = -10;
	static final int[] LEVER_X = {-30, -28, -26};
	/** Колодец. */
	static final int WX = -12;
	static final int WZ = 18;
	/** Амбар x[24..36], z[16..28]. */
	static final int BX0 = 24;
	static final int BX1 = 36;
	static final int BZ0 = 16;
	static final int BZ1 = 28;
	/** Столбы у ворот. */
	static final int[] PILLAR_X = {-7, -4, 4, 7};
	static final int PILLAR_Z = -48;
	/** Огород пугал: места пугал (смотрят на запад, к полю). */
	static final double[][] GARDEN = {{23.5, -12.5}, {27.5, -12.5}, {31.5, -12.5}, {35.0, -12.5}, {23.5, -8.0}, {27.5, -8.0}, {31.5, -8.0}, {35.0, -8.0}};
	/** Камни с числами на поле (x, z, число): глубина колодца = первое * второе - третье. */
	static final double[][] PLAQUE = {{-6.5, 5.5, 2}, {24.5, -1.5, 4}, {22.5, 13.5, 3}};

	private static boolean building = false;

	private Set1() {}

	static boolean building() {
		return building;
	}

	static Vec3 v(double dx, double dy, double dz) {
		return Story.at(dx, dy, dz);
	}

	private static String xyz(int dx, int dy, int dz) {
		return (Story.cx + dx) + " " + (Story.gy + dy) + " " + (Story.cz + dz);
	}

	/** Заливка по относительным координатам, крупная режется по высоте и идёт в очередь. */
	private static void fill(ServerLevel l, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
		Vec3 at = v(0, 0, 0);
		long area = (long) (Math.abs(x2 - x1) + 1) * (Math.abs(z2 - z1) + 1);
		int layers = (int) Math.max(1, 30000 / Math.max(1, area));
		int lo = Math.min(y1, y2);
		int hi = Math.max(y1, y2);
		for (int y = lo; y <= hi; y += layers) {
			int top = Math.min(y + layers - 1, hi);
			Builder.cmd(l, at, "fill " + xyz(x1, y, z1) + " " + xyz(x2, top, z2) + " " + block, (int) (area * (top - y + 1)));
		}
	}

	private static void set(ServerLevel l, int dx, int dy, int dz, String block) {
		Builder.cmd(l, v(0, 0, 0), "setblock " + xyz(dx, dy, dz) + " " + block, 1);
	}

	private static void forceload(ServerLevel l, boolean add) {
		Util.run(l, v(0, 0, 0), "forceload " + (add ? "add " : "remove ") + (Story.cx - R - 6) + " " + (Story.cz - R - 50) + " "
				+ (Story.cx + R + 6) + " " + (Story.cz + R + 6));
	}

	/** Выбрать центр (если ещё не выбран) и построить всё; done выполнится, когда готово. */
	static void build(ServerLevel l, int x, int z, Runnable done) {
		if (building) {
			return;
		}
		building = true;
		Story.cx = x;
		Story.cz = z;
		Story.centerSet = true;
		Story.gy = Math.max(l.getMinY() + 10, Math.min(250, Story.gy));
		forceload(l, true);
		List<BlockPos> pts = List.of(new BlockPos(x - R, 64, z - R), new BlockPos(x + R, 64, z + R), new BlockPos(x, 64, z),
				new BlockPos(x - R, 64, z + R), new BlockPos(x + R, 64, z - R), new BlockPos(x, 64, z - R - 40));
		Util.whenLoaded(l, pts, 1200, () -> {
			int h = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
			Story.gy = Math.max(l.getMinY() + 12, Math.min(220, h));
			Story.save(l.getServer());
			doBuild(l);
			Builder.then(() -> {
				building = false;
				Story.built = true;
				Story.save(l.getServer());
				spawnProps(l);
				if (done != null) {
					done.run();
				}
			});
		});
	}

	private static void doBuild(ServerLevel l) {
		int r = R;
		// 1) ровная площадка: небо над ней чистое, земля ровная
		fill(l, -r - 3, 1, -r - 3, r + 3, 30, r + 3, "minecraft:air");
		fill(l, -r - 3, -4, -r - 3, r + 3, -1, r + 3, "minecraft:dirt");
		fill(l, -r - 3, 0, -r - 3, r + 3, 0, r + 3, "minecraft:grass_block");
		// 2) поле пшеницы (четыре больших участка) и тропы крестом
		int[][] plots = {{-50, -48, -6, -18}, {6, -48, 50, -16}, {-50, 6, -6, 48}, {6, 6, 50, 14}, {-50, -14, -36, 2}};
		for (int[] p : plots) {
			fill(l, p[0], 0, p[1], p[2], 0, p[3], "minecraft:farmland[moisture=7]");
			fill(l, p[0], 1, p[1], p[2], 1, p[3], "minecraft:wheat[age=7]");
		}
		fill(l, -1, 0, -50, 1, 0, 50, "minecraft:dirt_path");
		fill(l, -50, 0, -1, 50, 0, 1, "minecraft:dirt_path");
		// 3) лес кольцом (края мира не видно) и невидимая стена за ним
		String leaves = "minecraft:spruce_leaves[persistent=true]";
		fill(l, -r, 1, -r, r, 16, -r + 4, leaves);
		fill(l, -r, 1, r - 4, r, 16, r, leaves);
		fill(l, -r, 1, -r, -r + 4, 16, r, leaves);
		fill(l, r - 4, 1, -r, r, 16, r, leaves);
		for (int k = -r + 2; k <= r - 2; k += 6) {
			fill(l, k, 1, -r + 3, k, 12, -r + 3, "minecraft:spruce_log");
			fill(l, k, 1, r - 3, k, 12, r - 3, "minecraft:spruce_log");
			fill(l, -r + 3, 1, k, -r + 3, 12, k, "minecraft:spruce_log");
			fill(l, r - 3, 1, k, r - 3, 12, k, "minecraft:spruce_log");
		}
		int b = r + 1;
		fill(l, -b, 1, -b, b, 40, -b, "minecraft:barrier");
		fill(l, -b, 1, b, b, 40, b, "minecraft:barrier");
		fill(l, -b, 1, -b, -b, 40, b, "minecraft:barrier");
		fill(l, b, 1, -b, b, 40, b, "minecraft:barrier");
		// 4) шест Пугала за спиной героя
		fill(l, 0, 1, 1, 0, 3, 1, "minecraft:oak_fence");
		fill(l, -1, 3, 1, 1, 3, 1, "minecraft:oak_fence");
		set(l, 0, 1, -7, "minecraft:oak_fence");
		// 5) огород пугал: низкий забор
		fill(l, 21, 1, -15, 37, 1, -15, "minecraft:spruce_fence");
		fill(l, 21, 1, -3, 37, 1, -3, "minecraft:spruce_fence");
		fill(l, 37, 1, -15, 37, 1, -3, "minecraft:spruce_fence");
		fill(l, 22, 0, -14, 36, 0, -4, "minecraft:coarse_dirt");
		buildMill(l);
		buildWell(l);
		buildBarn(l);
		buildGate(l);
		buildVillage(l);
	}

	private static void buildMill(ServerLevel l) {
		// подвал (под землёй), стены каменного кирпича
		fill(l, -31, -5, -13, -25, -1, -7, "minecraft:stone_bricks");
		fill(l, -30, -4, -12, -26, -1, -8, "minecraft:air");
		set(l, -29, -2, -12, "minecraft:cobweb");
		set(l, -26, -2, -8, "minecraft:cobweb");
		// башня
		fill(l, -31, 1, -13, -25, 12, -7, "minecraft:cobblestone");
		fill(l, -30, 1, -12, -26, 11, -8, "minecraft:air");
		fill(l, -31, 0, -13, -25, 0, -7, "minecraft:spruce_planks");
		fill(l, -32, 13, -14, -24, 13, -6, "minecraft:dark_oak_slab");
		fill(l, -25, 1, -10, -25, 2, -10, "minecraft:air");
		set(l, -28, 0, -10, "minecraft:iron_trapdoor[half=top,facing=north]");
		fill(l, -28, -4, -11, -28, -1, -11, "minecraft:stone_bricks");
		// рычаги на южной стене (цвета для лопастей закодированы в надписи, которую нужно прочесть)
		for (int x : LEVER_X) {
			set(l, x, 1, -6, "minecraft:lever[face=wall,facing=south]");
		}
	}

	private static void buildWell(ServerLevel l) {
		fill(l, WX - 1, -6, WZ - 1, WX + 1, 1, WZ + 1, "minecraft:cobblestone");
		fill(l, WX, -5, WZ, WX, 0, WZ, "minecraft:water");
		set(l, WX, 1, WZ, "minecraft:air");
		fill(l, WX - 1, 2, WZ, WX - 1, 3, WZ, "minecraft:oak_fence");
		fill(l, WX + 1, 2, WZ, WX + 1, 3, WZ, "minecraft:oak_fence");
		fill(l, WX - 1, 4, WZ, WX + 1, 4, WZ, "minecraft:oak_slab");
	}

	private static void buildBarn(ServerLevel l) {
		fill(l, BX0, 0, BZ0, BX1, 0, BZ1, "minecraft:dark_oak_planks");
		fill(l, BX0, 1, BZ0, BX1, 6, BZ1, "minecraft:spruce_planks hollow");
		fill(l, BX0 - 1, 7, BZ0 - 1, BX1 + 1, 7, BZ1 + 1, "minecraft:dark_oak_slab");
		fill(l, BX0, 1, 21, BX0, 3, 23, "minecraft:air");
		fill(l, BX0 + 1, 1, BZ0 + 1, BX0 + 1, 1, BZ0 + 2, "minecraft:hay_block");
		fill(l, BX1 - 2, 1, BZ1 - 1, BX1 - 1, 2, BZ1 - 1, "minecraft:hay_block");
	}

	private static void buildGate(ServerLevel l) {
		fill(l, -2, 1, -r(), 2, 6, -r() + 4, "minecraft:air");
		fill(l, -3, 1, -53, -3, 7, -53, "minecraft:stripped_dark_oak_log");
		fill(l, 3, 1, -53, 3, 7, -53, "minecraft:stripped_dark_oak_log");
		fill(l, -3, 7, -53, 3, 7, -53, "minecraft:stripped_dark_oak_log");
		closeGate(l, true);
		for (int x : PILLAR_X) {
			fill(l, x, 1, PILLAR_Z, x, 2, PILLAR_Z, "minecraft:stone_bricks");
			set(l, x, 3, PILLAR_Z, "minecraft:chiseled_stone_bricks");
		}
	}

	private static int r() {
		return R;
	}

	/** Створки ворот: закрыть (тёмные доски) или открыть (воздух). */
	static void closeGate(ServerLevel l, boolean queued) {
		String cmd = "fill " + xyz(-2, 1, -53) + " " + xyz(2, 6, -53) + " minecraft:dark_oak_planks";
		if (queued) {
			Builder.cmd(l, v(0, 0, 0), cmd, 30);
		} else {
			Util.run(l, v(0, 0, -53), cmd);
		}
	}

	static void openGate(ServerLevel l) {
		Util.run(l, v(0, 0, -53), "fill " + xyz(-2, 1, -53) + " " + xyz(2, 6, -53) + " minecraft:air");
		Util.run(l, v(0, 3, -53), "particle minecraft:poof " + Util.n(Story.cx + 0.5) + " " + Util.n(Story.gy + 3) + " "
				+ Util.n(Story.cz - 52.5) + " 2 2 0.3 0.02 60 force");
	}

	/** Деревня за стеной (видна через ворота): три тёмных дома, в одном горит окно. */
	private static void buildVillage(ServerLevel l) {
		int[][] houses = {{-12, -80}, {1, -88}, {12, -79}};
		for (int i = 0; i < houses.length; i++) {
			int hx = houses[i][0];
			int hz = houses[i][1];
			int sy = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Story.cx + hx, Story.cz + hz) - Story.gy;
			sy = Math.max(-8, Math.min(8, sy));
			fill(l, hx - 3, sy - 3, hz - 3, hx + 3, sy - 1, hz + 3, "minecraft:cobblestone");
			fill(l, hx - 3, sy, hz - 3, hx + 3, sy + 4, hz + 3, "minecraft:dark_oak_planks hollow");
			fill(l, hx - 4, sy + 5, hz - 4, hx + 4, sy + 5, hz + 4, "minecraft:spruce_slab");
			if (i == 1) {
				set(l, hx, sy + 2, hz + 3, "minecraft:glass");
				set(l, hx, sy + 2, hz + 2, "minecraft:lantern");
				set(l, hx, sy + 1, hz + 2, "minecraft:glowstone");
			}
		}
	}

	/** Сущности-реквизит: лопасти мельницы, ведро колодца, места знаков на столбах. */
	static void spawnProps(ServerLevel l) {
		Util.tryRun(l, v(0, 0, 0), "kill @e[tag=wt_prop]");
		// лопасти: четыре доски крестом на южной стене мельницы, концы цветные
		Vec3 hub = v(MX + 0.5, 11.5, -5.85);
		String[] rot = {"[0f,0f,0f,1f]", "[0f,0f,-0.7071f,0.7071f]", "[0f,0f,1f,0f]", "[0f,0f,0.7071f,0.7071f]"};
		// сдвиг после поворота, чтобы каждая доска шла ровно от центра
		String[] tr = {"[-0.35f,0f,0f]", "[0f,0.35f,0f]", "[0.35f,0f,0f]", "[0f,-0.35f,0f]"};
		for (int k = 0; k < 4; k++) {
			Util.run(l, hub, "summon block_display " + Util.n(hub.x) + " " + Util.n(hub.y) + " " + Util.n(hub.z)
					+ " {Tags:[\"wt_prop\",\"wt_sail\"],block_state:{Name:\"minecraft:spruce_planks\"},"
					+ "transformation:{left_rotation:" + rot[k] + ",right_rotation:[0f,0f,0f,1f],scale:[0.7f,4f,0.12f],translation:" + tr[k] + "}}");
		}
		Util.run(l, hub, "summon block_display " + Util.n(hub.x) + " " + Util.n(hub.y) + " " + Util.n(hub.z)
				+ " {Tags:[\"wt_prop\"],block_state:{Name:\"minecraft:dark_oak_log\"},"
				+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[0.8f,0.8f,0.3f],translation:[-0.4f,-0.4f,-0.05f]}}");
		Mill.paint(l);
		// ведро над колодцем
		Vec3 bucket = v(WX + 0.5, 3.2, WZ + 0.5);
		Util.run(l, bucket, "summon item_display " + Util.n(bucket.x) + " " + Util.n(bucket.y) + " " + Util.n(bucket.z)
				+ " {Tags:[\"wt_prop\",\"wt_bucket\"],item:{id:\"minecraft:bucket\",count:1},teleport_duration:3,"
				+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[0.7f,0.7f,0.7f],translation:[0f,0f,0f]}}");
		Vec3 crank = v(WX + 0.5, 1, WZ + 0.5);
		Util.run(l, crank, "summon interaction " + Util.n(crank.x) + " " + Util.n(crank.y) + " " + Util.n(crank.z)
				+ " {Tags:[\"wt_prop\",\"wt_well\"],width:1.6f,height:2.6f,response:1b}");
		// камни с числами для колодца
		for (int k = 0; k < PLAQUE.length; k++) {
			Vec3 pq = v(PLAQUE[k][0], 0, PLAQUE[k][1]);
			Util.run(l, pq, "summon block_display " + Util.n(pq.x - 0.35) + " " + Util.n(pq.y + 1) + " " + Util.n(pq.z - 0.35)
					+ " {Tags:[\"wt_prop\"],block_state:{Name:\"minecraft:chiseled_stone_bricks\"},brightness:{block:8,sky:4},"
					+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[0.7f,1.1f,0.7f],translation:[0f,0f,0f]}}");
			Util.run(l, pq, "summon interaction " + Util.n(pq.x) + " " + Util.n(pq.y + 1) + " " + Util.n(pq.z)
					+ " {Tags:[\"wt_prop\",\"wt_plaque\",\"wt_plaque_" + k + "\"],width:1.1f,height:1.4f,response:1b}");
		}
		// рычаг подъёма ведра, надпись у мельницы и надпись над воротами
		Vec3 up = v(WX + 2.4, 1, WZ + 0.5);
		Util.run(l, up, "summon block_display " + Util.n(up.x - 0.15) + " " + Util.n(up.y) + " " + Util.n(up.z - 0.15)
				+ " {Tags:[\"wt_prop\"],block_state:{Name:\"minecraft:dark_oak_log\"},transformation:{left_rotation:[0f,0f,0f,1f],"
				+ "right_rotation:[0f,0f,0f,1f],scale:[0.3f,1.2f,0.3f],translation:[0f,0f,0f]}}");
		Util.run(l, up, "summon interaction " + Util.n(up.x) + " " + Util.n(up.y) + " " + Util.n(up.z)
				+ " {Tags:[\"wt_prop\",\"wt_wellup\"],width:0.9f,height:1.4f,response:1b}");
		Vec3 nm = v(MX + 3.0, 1, -6.4);
		Util.run(l, nm, "summon interaction " + Util.n(nm.x) + " " + Util.n(nm.y) + " " + Util.n(nm.z)
				+ " {Tags:[\"wt_prop\",\"wt_note_mill\"],width:1.0f,height:1.6f,response:1b}");
		Util.run(l, nm, "summon block_display " + Util.n(nm.x - 0.3) + " " + Util.n(nm.y + 0.4) + " " + Util.n(nm.z - 0.1)
				+ " {Tags:[\"wt_prop\"],block_state:{Name:\"minecraft:oak_wall_sign\",Properties:{facing:\"south\"}},transformation:{left_rotation:[0f,0f,0f,1f],"
				+ "right_rotation:[0f,0f,0f,1f],scale:[0.8f,0.8f,0.1f],translation:[0f,0f,0f]}}");
		Vec3 gn = v(0.5, 1, -46.5);
		Util.run(l, gn, "summon interaction " + Util.n(gn.x) + " " + Util.n(gn.y) + " " + Util.n(gn.z)
				+ " {Tags:[\"wt_prop\",\"wt_gatenote\"],width:0.9f,height:1.6f,response:1b}");
		// столбы у ворот: невидимые «кнопки» для знаков
		for (int k = 0; k < 4; k++) {
			Vec3 pc = v(PILLAR_X[k] + 0.5, 0.9, PILLAR_Z + 0.5);
			Util.run(l, pc, "summon interaction " + Util.n(pc.x) + " " + Util.n(pc.y) + " " + Util.n(pc.z)
					+ " {Tags:[\"wt_prop\",\"wt_pillar\",\"wt_pillar_" + k + "\"],width:1.3f,height:3.4f,response:1b}");
		}
		Ch1.restorePillars(l);
	}

	/** Лопасти мельницы: состояние цветов и обновление кончиков. */
	static final class Mill {
		static final String[] WOOL = {"red_wool", "yellow_wool", "blue_wool", "lime_wool"};
		static final int[] TARGET = {1, 3, 2, 0};      // верх жёлтый, право зелёный, низ синий, лево красный
		private static final double[][] TIP = {{0, 4}, {4, 0}, {0, -4}, {-4, 0}};

		private Mill() {}

		static boolean solved() {
			for (int k = 0; k < 4; k++) {
				if (Story.mill[k] != TARGET[k]) {
					return false;
				}
			}
			return true;
		}

		static int correct() {
			int n = 0;
			for (int k = 0; k < 4; k++) {
				if (Story.mill[k] == TARGET[k]) {
					n++;
				}
			}
			return n;
		}

		/** Рычаг 0: повернуть по часовой; 1: поменять верх и низ; 2: поменять верх и право. Вместе дают все 24 расстановки. */
		static void press(int lever) {
			int[] m = Story.mill;
			switch (lever) {
				case 0 -> {
					int up = m[0];
					m[0] = m[3];
					m[3] = m[2];
					m[2] = m[1];
					m[1] = up;
				}
				case 1 -> {
					int t = m[0];
					m[0] = m[2];
					m[2] = t;
				}
				default -> {
					int t = m[0];
					m[0] = m[1];
					m[1] = t;
				}
			}
		}

		/** Поиск кратчайшего решения: {первый рычаг, число нажатий}; {-1, 0}, если уже решено. */
		static int[] bfs() {
			if (solved()) {
				return new int[] {-1, 0};
			}
			java.util.Map<String, int[]> seen = new java.util.HashMap<>();
			java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
			int[] start = Story.mill.clone();
			seen.put(java.util.Arrays.toString(start), new int[] {-1, 0});
			q.add(start);
			int[] keep = Story.mill.clone();
			try {
				while (!q.isEmpty()) {
					int[] cur = q.poll();
					int[] info = seen.get(java.util.Arrays.toString(cur));
					for (int lv = 0; lv < 3; lv++) {
						System.arraycopy(cur, 0, Story.mill, 0, 4);
						press(lv);
						int[] nxt = Story.mill.clone();
						String key = java.util.Arrays.toString(nxt);
						if (seen.containsKey(key)) {
							continue;
						}
						int[] rec = new int[] {info[0] < 0 ? lv : info[0], info[1] + 1};
						seen.put(key, rec);
						if (java.util.Arrays.equals(nxt, TARGET)) {
							return rec;
						}
						q.add(nxt);
					}
				}
			} finally {
				System.arraycopy(keep, 0, Story.mill, 0, 4);
			}
			return new int[] {0, 0};
		}

		static int nextLever() {
			return bfs()[0];
		}

		static int distance() {
			return bfs()[1];
		}

		/** Перекрасить кончики лопастей по Story.mill. */
		static void paint(ServerLevel l) {
			Vec3 hub = v(MX + 0.5, 11.5, -5.8);
			Util.tryRun(l, hub, "kill @e[tag=wt_tip]");
			for (int k = 0; k < 4; k++) {
				Vec3 c = hub.add(TIP[k][0], TIP[k][1], 0);
				Util.run(l, c, "summon block_display " + Util.n(c.x) + " " + Util.n(c.y) + " " + Util.n(c.z)
						+ " {Tags:[\"wt_prop\",\"wt_tip\"],block_state:{Name:\"minecraft:" + WOOL[Story.mill[k]] + "\"},"
						+ "brightness:{block:10,sky:6},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
						+ "scale:[1.2f,1.2f,0.2f],translation:[-0.6f,-0.6f,0f]}}");
			}
		}
	}
}
