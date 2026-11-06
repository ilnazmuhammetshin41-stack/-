package ru.watcher;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

/** События из пустоты: ничего не нападает, но игрок понимает, что он не один. */
final class Ambient {

	private Ambient() {}

	private static final String[] WHISPER_LINES = {"W_01", "W_02", "W_03", "W_04", "W_05", "N_01", "N_02", "N_03"};

	private static final String[] CREEPY = {"ambient.cave", "ambient.cave", "entity.warden.nearby_close",
			"entity.warden.listening", "entity.enderman.ambient", "entity.zombie.ambient", "entity.cat.hiss"};

	private static final String[][] SIGNS = {
			{"", "Я ВИЖУ", "ТВОЙ ДОМ", ""},
			{"НЕ", "ОБОРАЧИВАЙСЯ", "", ""},
			{"ТЫ", "ОДИН?", "", ""},
			{"ОН", "СТОИТ", "ЗА ТОБОЙ", ""},
			{"ПОСМОТРИ", "НА МЕНЯ", "", ""}
	};

	private static final String[] SELF_SAYS = {"кто здесь", "я не один", "он смотрит", "не оборачивайся", "я слышу дыхание"};

	/** Случайное событие для стадии 1..3. */
	static void fire(ServerPlayer p, int stage) {
		List<Runnable> pool = new ArrayList<>();
		pool.add(() -> footsteps(p));
		pool.add(() -> footsteps(p));
		pool.add(() -> whisperLine(p));
		pool.add(() -> breathBehind(p));
		pool.add(() -> coughBehind(p));
		pool.add(() -> distantDoor(p));
		pool.add(() -> distantChest(p));
		pool.add(() -> stealTorch(p));
		pool.add(() -> silence(p));
		if (stage >= 2) {
			pool.add(() -> openDoor(p));
			pool.add(() -> sign(p));
			pool.add(() -> fakeLeave(p));
			pool.add(() -> eyes(p));
			pool.add(() -> eyes(p));
			pool.add(() -> stare(p));
			pool.add(() -> fakeSelfChat(p));
			pool.add(() -> Scare.dontTurn(p));
		}
		if (stage >= 3) {
			pool.add(() -> Scare.dontTurn(p));
			pool.add(() -> stare(p));
		}
		pool.get(ThreadLocalRandom.current().nextInt(pool.size())).run();
	}

	/** Проверка по имени (команда /watcher event имя). Возвращает false, если такого нет. */
	static boolean byName(ServerPlayer p, String name) {
		switch (name) {
			case "footsteps" -> footsteps(p);
			case "whisper" -> whisperLine(p);
			case "breath" -> breathBehind(p);
			case "cough" -> coughBehind(p);
			case "door" -> distantDoor(p);
			case "chest" -> distantChest(p);
			case "torch" -> stealTorch(p);
			case "silence" -> silence(p);
			case "opendoor" -> openDoor(p);
			case "sign" -> sign(p);
			case "leave" -> fakeLeave(p);
			case "eyes" -> eyes(p);
			case "stare" -> stare(p);
			case "selfchat" -> fakeSelfChat(p);
			case "knock" -> knock(p);
			case "turn" -> Scare.dontTurn(p);
			default -> {
				return false;
			}
		}
		return true;
	}

	static final String NAMES = "footsteps whisper breath cough door chest torch silence opendoor sign leave eyes stare selfchat knock turn";

	// ====== Голос и звуки ======

	/** Шёпот или реплика с именем стримера из-за спины. */
	static void whisperLine(ServerPlayer p) {
		String id = WHISPER_LINES[ThreadLocalRandom.current().nextInt(WHISPER_LINES.length)];
		Vec3 at = p.position().add(Util.backDir(p).scale(Util.rand(2, 4))).add(0, 1.2, 0);
		Voice.say(p, id, at);
	}

	static void breathBehind(ServerPlayer p) {
		Vec3 at = p.position().add(Util.backDir(p).scale(1.5)).add(0, 1.4, 0);
		Voice.fxAt(p, "breath", at, 1.0, 1.0);
	}

	static void coughBehind(ServerPlayer p) {
		Vec3 at = p.position().add(Util.backDir(p).scale(2.5)).add(0, 1.3, 0);
		Voice.fxAt(p, "cough", at, 1.0, 1.0);
	}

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
	static void footsteps(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		String sound = "minecraft:" + stepSound(level, p);
		Vec3 back = Util.backDir(p);
		int steps = 5 + Util.rand(0, 3);
		int t = 0;
		for (int i = 0; i < steps; i++) {
			final double dist = 8 - i * 0.9;
			t += 8 + Util.rand(0, 3);
			Util.later(t, () -> {
				if (!p.isAlive()) {
					return;
				}
				Vec3 at = p.position().add(back.scale(dist));
				Util.play(p, sound, "ambient", at, 0.9, 0.75 + ThreadLocalRandom.current().nextDouble(0.2));
			});
		}
	}

	private static Vec3 farPoint(ServerPlayer p, int min, int max) {
		double a = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
		double d = Util.rand(min, max);
		return p.position().add(Math.cos(a) * d, 0, Math.sin(a) * d);
	}

	static void distantDoor(ServerPlayer p) {
		Vec3 at = farPoint(p, 9, 14);
		Util.play(p, "minecraft:block.wooden_door.open", "block", at, 1.6, 0.9);
		Util.later(Util.rand(50, 90), () -> Util.play(p, "minecraft:block.wooden_door.close", "block", at, 1.6, 0.9));
	}

	static void distantChest(ServerPlayer p) {
		Vec3 at = farPoint(p, 8, 13);
		Util.play(p, "minecraft:block.chest.open", "block", at, 1.4, 0.8);
		Util.later(Util.rand(40, 80), () -> Util.play(p, "minecraft:block.chest.close", "block", at, 1.4, 0.8));
	}

	/** Мёртвая тишина 6–10 секунд, потом один громкий шаг за спиной. */
	static void silence(ServerPlayer p) {
		int dur = Util.rand(120, 200);
		for (int t = 0; t < dur; t += 4) {
			Util.later(t, () -> {
				if (p.isAlive()) {
					Util.runAs(p, "stopsound @s");
				}
			});
		}
		Util.later(dur + 10, () -> {
			Vec3 at = p.position().add(Util.backDir(p).scale(2.5));
			Util.play(p, "minecraft:block.stone.step", "ambient", at, 2.0, 0.6);
			Util.playHead(p, "minecraft:entity.warden.heartbeat", "master", 1.5, 0.8);
		});
	}

	/** Стук в дверь, пока игрок спит. */
	static void knock(ServerPlayer p) {
		Vec3 at = p.position().add(Util.backDir(p).scale(3)).add(0, 1, 0);
		for (int i = 0; i < 3; i++) {
			Util.later(i * 16, () -> Util.play(p, "minecraft:entity.zombie.attack_wooden_door", "block", at, 1.6, 0.7));
		}
	}

	/** Все звери вокруг разом поворачиваются к игроку и замирают на 20 секунд. */
	static void stare(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		List<Mob> mobs = level.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(22));
		List<UUID> frozen = new ArrayList<>();
		for (Mob m : mobs) {
			if (m.isNoAi() || m.entityTags().contains("watcher_figure") || m.entityTags().contains("watcher_boss")
					|| m.entityTags().contains("watcher_actor")) {
				continue;
			}
			frozen.add(m.getUUID());
		}
		if (frozen.size() < 2) {
			whisperLine(p);
			return;
		}
		for (UUID id : frozen) {
			Util.run(level, p.position(), "tag " + id + " add watcher_froze");
			Util.run(level, p.position(), "data merge entity " + id + " {NoAI:1b}");
			Entity e = level.getEntity(id);
			if (e != null) {
				Actors.tp(level, id, e.position(), Actors.yawTo(e.position(), p.position()));
			}
		}
		Util.runAs(p, "stopsound @s");
		Util.playHead(p, "minecraft:entity.warden.heartbeat", "master", 1.4, 0.8);
		Util.later(20 * 3, () -> whisperLine(p));
		Util.later(20 * 20, () -> unfreeze(level, frozen));
	}

	static void unfreeze(ServerLevel level, List<UUID> ids) {
		for (UUID id : ids) {
			Util.run(level, Vec3.ZERO, "data merge entity " + id + " {NoAI:0b}");
			Util.run(level, Vec3.ZERO, "tag " + id + " remove watcher_froze");
		}
	}

	// ====== Блоки рядом ======

	private static final int R = 10;

	/** Факел исчез. Ты не видел, когда. */
	static void stealTorch(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		BlockPos c = p.blockPosition();
		List<BlockPos> found = new ArrayList<>();
		for (int dx = -R; dx <= R; dx++) {
			for (int dy = -4; dy <= 4; dy++) {
				for (int dz = -R; dz <= R; dz++) {
					BlockPos q = c.offset(dx, dy, dz);
					BlockState st = level.getBlockState(q);
					if ((st.is(Blocks.TORCH) || st.is(Blocks.WALL_TORCH)) && !Util.isLooking(p, Vec3.atCenterOf(q), 0.5)) {
						found.add(q);
					}
				}
			}
		}
		if (found.isEmpty()) {
			whisperLine(p);
			return;
		}
		BlockPos q = found.get(ThreadLocalRandom.current().nextInt(found.size()));
		level.setBlock(q, Blocks.AIR.defaultBlockState(), 3);
		Vec3 at = Vec3.atCenterOf(q);
		Util.play(p, "minecraft:block.fire.extinguish", "block", at, 0.7, 1.0);
		Util.run(level, at, "particle minecraft:smoke " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " 0.1 0.1 0.1 0.01 6 normal");
	}

	/** Закрытая дверь поблизости открылась сама. */
	static void openDoor(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		BlockPos c = p.blockPosition();
		List<BlockPos> found = new ArrayList<>();
		for (int dx = -R; dx <= R; dx++) {
			for (int dy = -3; dy <= 3; dy++) {
				for (int dz = -R; dz <= R; dz++) {
					BlockPos q = c.offset(dx, dy, dz);
					BlockState st = level.getBlockState(q);
					if (st.is(BlockTags.WOODEN_DOORS) && st.hasProperty(BlockStateProperties.OPEN)
							&& !st.getValue(BlockStateProperties.OPEN) && !Util.isLooking(p, Vec3.atCenterOf(q), 0.3)) {
						found.add(q);
					}
				}
			}
		}
		if (found.isEmpty()) {
			distantDoor(p);
			return;
		}
		BlockPos q = found.get(ThreadLocalRandom.current().nextInt(found.size()));
		BlockState st = level.getBlockState(q);
		level.setBlock(q, st.setValue(BlockStateProperties.OPEN, true), 3);
		Util.play(p, "minecraft:block.wooden_door.open", "block", Vec3.atCenterOf(q), 1.2, 0.85);
	}

	/** Табличка, которой тут не было. Повёрнута лицом к тебе. */
	static void sign(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		BlockPos spot = Util.findSpot(level, p, 5, 10, 15, 1, 0);
		if (spot == null) {
			whisperLine(p);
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

	/** «Ник вышел из игры», потом «Ник зашёл в игру». Ты же один в мире. */
	static void fakeLeave(ServerPlayer p) {
		String name = p.getName().getString();
		Util.chat(p, "§e" + name + " left the game");
		Util.later(Util.rand(180, 360), () -> {
			if (p.isAlive()) {
				Util.chat(p, "§e" + name + " joined the game");
			}
		});
	}

	/** В чате появляется фраза «от тебя». */
	static void fakeSelfChat(ServerPlayer p) {
		String name = p.getName().getString();
		Util.chat(p, "<" + name + "> " + SELF_SAYS[ThreadLocalRandom.current().nextInt(SELF_SAYS.length)]);
	}

	/** Две красные точки в темноте. Стоит посмотреть прямо, и они гаснут. */
	static void eyes(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		if (Util.brightness(level, p.blockPosition()) > 9) {
			whisperLine(p);
			return;
		}
		BlockPos spot = Util.findSpot(level, p, 9, 18, 3, 3, 1);
		if (spot == null) {
			whisperLine(p);
			return;
		}
		Vec3 eye = Vec3.atBottomCenterOf(spot).add(0, 1.7, 0);
		Vec3 toPlayer = p.position().subtract(eye);
		double len = Math.max(0.1, Math.hypot(toPlayer.x, toPlayer.z));
		double ox = -toPlayer.z / len * 0.2;
		double oz = toPlayer.x / len * 0.2;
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
					Util.runAs(p, "particle minecraft:dust{color:[1.0,0.0,0.0],scale:0.8} " + Util.n(eye.x + ox * side) + " "
							+ Util.n(eye.y) + " " + Util.n(eye.z + oz * side) + " 0 0 0 0 1 force @s");
				}
			});
		}
	}
}
