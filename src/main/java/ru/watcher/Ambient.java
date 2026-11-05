package ru.watcher;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

/** Мелкие события: ничего не нападает, но игрок понимает, что он не один. */
final class Ambient {

	private Ambient() {}

	private static final String[] WHISPERS = {
			"ambient.cave",
			"ambient.cave",
			"entity.warden.nearby_close",
			"entity.warden.listening",
			"entity.enderman.ambient",
			"entity.zombie.ambient",
			"entity.cat.hiss"
	};

	private static final String[][] SIGNS = {
			{"", "Я ВИЖУ", "ТВОЙ ДОМ", ""},
			{"НЕ", "ОБОРАЧИВАЙСЯ", "", ""},
			{"ТЫ", "ОДИН?", "", ""},
			{"ОН", "СТОИТ", "ЗА ТОБОЙ", ""},
			{"", "ГАСИ", "СВЕТ", ""},
			{"Я ЗДЕСЬ", "С САМОГО", "НАЧАЛА", ""},
			{"ПОСМОТРИ", "НА МЕНЯ", "", ""}
	};

	static void fire(ServerLevel level, ServerPlayer p, int stage) {
		List<Runnable> pool = new ArrayList<>();
		pool.add(() -> footsteps(level, p));
		pool.add(() -> footsteps(level, p));
		pool.add(() -> whisper(level, p));
		pool.add(() -> distantDoor(level, p));
		pool.add(() -> distantChest(level, p));
		pool.add(() -> stealTorch(level, p));
		if (stage >= 2) {
			pool.add(() -> openDoor(level, p));
			pool.add(() -> sign(level, p));
			pool.add(() -> fakeLeave(level, p));
			pool.add(() -> eyes(level, p));
			pool.add(() -> eyes(level, p));
		}
		pool.get(ThreadLocalRandom.current().nextInt(pool.size())).run();
	}

	// ====== Шаги за спиной ======

	private static String stepSound(ServerLevel level, ServerPlayer p) {
		BlockState st = level.getBlockState(p.blockPosition().below());
		if (st.is(BlockTags.SAND)) {
			return "block.sand.step";
		}
		if (st.is(Blocks.GRAVEL)) {
			return "block.gravel.step";
		}
		if (st.is(BlockTags.DIRT) || st.is(Blocks.GRASS_BLOCK)) {
			return "block.grass.step";
		}
		if (st.is(BlockTags.PLANKS) || st.is(BlockTags.LOGS)) {
			return "block.wood.step";
		}
		return "block.stone.step";
	}

	/** Кто-то идёт за тобой по тому же грунту, приближается и резко замирает. */
	static void footsteps(ServerLevel level, ServerPlayer p) {
		String sound = stepSound(level, p);
		Vec3 look = p.getLookAngle();
		double lx = look.x;
		double lz = look.z;
		double len = Math.hypot(lx, lz);
		if (len < 0.01) {
			lx = 1;
			lz = 0;
			len = 1;
		}
		final double dx = lx / len;
		final double dz = lz / len;
		int steps = 5 + Util.rand(0, 3);
		int t = 0;
		for (int i = 0; i < steps; i++) {
			final double dist = 8 - i * 0.9;
			t += 8 + Util.rand(0, 3);
			Util.later(t, () -> {
				if (!p.isAlive()) {
					return;
				}
				Vec3 at = p.position().add(-dx * dist, 0, -dz * dist);
				Util.play(level, p, sound, "ambient", at, 0.9, 0.75 + ThreadLocalRandom.current().nextDouble(0.2));
			});
		}
	}

	// ====== Звуки ======

	static void whisper(ServerLevel level, ServerPlayer p) {
		String sound = WHISPERS[ThreadLocalRandom.current().nextInt(WHISPERS.length)];
		Vec3 at = Dread.behind(p, Util.rand(3, 6)).add(0, 1, 0);
		Util.play(level, p, sound, "ambient", at, 0.8, 0.6 + ThreadLocalRandom.current().nextDouble(0.3));
	}

	private static Vec3 farPoint(ServerPlayer p, int min, int max) {
		double a = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
		double d = Util.rand(min, max);
		return p.position().add(Math.cos(a) * d, 0, Math.sin(a) * d);
	}

	/** Где-то вдалеке хлопнула дверь, а потом закрылась. Рядом никого нет. */
	static void distantDoor(ServerLevel level, ServerPlayer p) {
		Vec3 at = farPoint(p, 9, 14);
		Util.play(level, p, "block.wooden_door.open", "block", at, 1.6, 0.9);
		Util.later(Util.rand(50, 90), () -> Util.play(level, p, "block.wooden_door.close", "block", at, 1.6, 0.9));
	}

	static void distantChest(ServerLevel level, ServerPlayer p) {
		Vec3 at = farPoint(p, 8, 13);
		Util.play(level, p, "block.chest.open", "block", at, 1.4, 0.8);
		Util.later(Util.rand(40, 80), () -> Util.play(level, p, "block.chest.close", "block", at, 1.4, 0.8));
	}

	// ====== Блоки рядом ======

	private static final int R = 10;

	/** Факел исчез. Ты не видел, когда. */
	static void stealTorch(ServerLevel level, ServerPlayer p) {
		BlockPos c = p.blockPosition();
		List<BlockPos> found = new ArrayList<>();
		for (int dx = -R; dx <= R; dx++) {
			for (int dy = -4; dy <= 4; dy++) {
				for (int dz = -R; dz <= R; dz++) {
					BlockPos q = c.offset(dx, dy, dz);
					BlockState st = level.getBlockState(q);
					if ((st.is(Blocks.TORCH) || st.is(Blocks.WALL_TORCH))
							&& !Util.isLooking(p, Vec3.atCenterOf(q), 0.5)) {
						found.add(q);
					}
				}
			}
		}
		if (found.isEmpty()) {
			whisper(level, p);
			return;
		}
		BlockPos q = found.get(ThreadLocalRandom.current().nextInt(found.size()));
		level.setBlock(q, Blocks.AIR.defaultBlockState(), 3);
		Vec3 at = Vec3.atCenterOf(q);
		Util.play(level, p, "block.fire.extinguish", "block", at, 0.7, 1.0);
		Util.run(level, at, "particle minecraft:smoke " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " 0.1 0.1 0.1 0.01 6 normal");
	}

	/** Закрытая дверь поблизости открылась сама. */
	static void openDoor(ServerLevel level, ServerPlayer p) {
		BlockPos c = p.blockPosition();
		List<BlockPos> found = new ArrayList<>();
		for (int dx = -R; dx <= R; dx++) {
			for (int dy = -3; dy <= 3; dy++) {
				for (int dz = -R; dz <= R; dz++) {
					BlockPos q = c.offset(dx, dy, dz);
					BlockState st = level.getBlockState(q);
					if (st.is(BlockTags.WOODEN_DOORS)
							&& st.hasProperty(BlockStateProperties.OPEN)
							&& !st.getValue(BlockStateProperties.OPEN)
							&& !Util.isLooking(p, Vec3.atCenterOf(q), 0.3)) {
						found.add(q);
					}
				}
			}
		}
		if (found.isEmpty()) {
			distantDoor(level, p);
			return;
		}
		BlockPos q = found.get(ThreadLocalRandom.current().nextInt(found.size()));
		BlockState st = level.getBlockState(q);
		level.setBlock(q, st.setValue(BlockStateProperties.OPEN, true), 3);
		Util.play(level, p, "block.wooden_door.open", "block", Vec3.atCenterOf(q), 1.2, 0.85);
	}

	/** Табличка, которой тут не было. Повёрнута лицом к тебе. */
	static void sign(ServerLevel level, ServerPlayer p) {
		BlockPos spot = Util.findSpot(level, p, 5, 10, 15, 1, 0);
		if (spot == null) {
			whisper(level, p);
			return;
		}
		Vec3 pp = p.position();
		double dx = pp.x - (spot.getX() + 0.5);
		double dz = pp.z - (spot.getZ() + 0.5);
		int rot = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(-dx, dz)) / 22.5), 16);
		String[] lines = SIGNS[ThreadLocalRandom.current().nextInt(SIGNS.length)];
		Vec3 at = Vec3.atBottomCenterOf(spot);
		Util.run(level, at, "setblock " + spot.getX() + " " + spot.getY() + " " + spot.getZ()
				+ " minecraft:oak_sign[rotation=" + rot + "]{front_text:{messages:[\""
				+ lines[0] + "\",\"" + lines[1] + "\",\"" + lines[2] + "\",\"" + lines[3] + "\"]}}");
	}

	/** В чате: "Ты покинул игру", потом "Ты присоединился к игре". Ты же один в мире. */
	static void fakeLeave(ServerLevel level, ServerPlayer p) {
		String who = p.getStringUUID();
		Vec3 at = p.position();
		Util.run(level, at, "execute as " + who + " run tellraw @s "
				+ "{\"translate\":\"multiplayer.player.left\",\"color\":\"yellow\",\"with\":[{\"selector\":\"@s\"}]}");
		Util.later(Util.rand(180, 360), () -> {
			if (p.isAlive()) {
				Util.run(level, p.position(), "execute as " + who + " run tellraw @s "
						+ "{\"translate\":\"multiplayer.player.joined\",\"color\":\"yellow\",\"with\":[{\"selector\":\"@s\"}]}");
			}
		});
	}

	/** Две красные точки в темноте. Стоит посмотреть прямо, и они гаснут. */
	static void eyes(ServerLevel level, ServerPlayer p) {
		if (Util.brightness(level, p.blockPosition()) > 9) {
			whisper(level, p);
			return;
		}
		BlockPos spot = Util.findSpot(level, p, 9, 18, 3, 3, 1);
		if (spot == null) {
			whisper(level, p);
			return;
		}
		Vec3 eye = Vec3.atBottomCenterOf(spot).add(0, 1.7, 0);
		Vec3 toPlayer = p.position().subtract(eye);
		double len = Math.max(0.1, Math.hypot(toPlayer.x, toPlayer.z));
		double ox = -toPlayer.z / len * 0.2;
		double oz = toPlayer.x / len * 0.2;
		String who = p.getStringUUID();
		int[] seen = {0};
		boolean[] done = {false};
		for (int t = 0; t < 160; t += 4) {
			Util.later(t, () -> {
				if (done[0] || !p.isAlive()) {
					return;
				}
				if (Util.isLooking(p, eye, 0.985)) {
					seen[0] += 4;
				}
				if (seen[0] >= 24 || p.position().distanceTo(eye) < 6) {
					done[0] = true;
					return;
				}
				for (int side = -1; side <= 1; side += 2) {
					Util.run(level, eye, "particle minecraft:dust{color:[1.0,0.0,0.0],scale:0.8} "
							+ Util.n(eye.x + ox * side) + " " + Util.n(eye.y) + " " + Util.n(eye.z + oz * side)
							+ " 0 0 0 0 1 force " + who);
				}
			});
		}
	}
}
