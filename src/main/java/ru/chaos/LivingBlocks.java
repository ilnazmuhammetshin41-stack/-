package ru.chaos;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Оживший мир: безобидный блок рядом (верстак, книжная полка, тюк сена, тыква, арбуз) отращивает ноги и
 * 14 секунд убегает от игрока или гонится за ним, а потом успокаивается и встаёт на место.
 * Блоки с содержимым (сундуки, печки) не трогаем, чтобы ничего не потерялось.
 * Если безопасных блоков рядом нет, появляется временный «призрак» блока, который просто бегает и исчезает.
 */
final class LivingBlocks {

	static final int SECONDS = 14;

	private static final Block[] SAFE = {
			Blocks.CRAFTING_TABLE, Blocks.BOOKSHELF, Blocks.HAY_BLOCK, Blocks.PUMPKIN, Blocks.CARVED_PUMPKIN,
			Blocks.MELON, Blocks.NOTE_BLOCK, Blocks.FLETCHING_TABLE, Blocks.CARTOGRAPHY_TABLE, Blocks.LOOM
	};

	/** Живые блоки, которые нужно вернуть на место при выключении сервера. */
	private static final List<Active> ACTIVE = new ArrayList<>();

	private LivingBlocks() {}

	private static final class Active {
		final ServerLevel level;
		final BlockPos origin;
		final BlockState state;
		final boolean realBlock;
		final UUID chicken = UUID.randomUUID();
		final UUID display = UUID.randomUUID();
		boolean done;

		Active(ServerLevel level, BlockPos origin, BlockState state, boolean realBlock) {
			this.level = level;
			this.origin = origin;
			this.state = state;
			this.realBlock = realBlock;
		}

		/** Убрать ноги и вернуть блок на место (один раз). */
		void finish() {
			if (done) {
				return;
			}
			done = true;
			ACTIVE.remove(this);
			Entity e = level.getEntity(chicken);
			BlockPos end = e != null ? e.blockPosition() : origin;
			discard(display);
			discard(chicken);
			if (!realBlock) {
				return;
			}
			BlockPos spot = canStand(end) ? end : origin;
			if (level.getBlockState(spot).isAir()) {
				level.setBlock(spot, state, 3);
			} else if (level.getBlockState(origin).isAir()) {
				level.setBlock(origin, state, 3);
			} else {
				Vec3 c = Vec3.atCenterOf(spot);
				ChaosMod.run(level, c, "summon item " + ChaosMod.n(c.x) + " " + ChaosMod.n(c.y) + " " + ChaosMod.n(c.z)
						+ " {Item:{id:\"" + id(state) + "\",count:1}}");
			}
			Fx.particles(level, Vec3.atCenterOf(spot), "minecraft:happy_villager", 0.5, 0.1, 15);
			Fx.sound(level, Vec3.atCenterOf(spot), "minecraft:block.wood.place", 1.5, 0.8);
		}

		private void discard(UUID id) {
			Entity e = level.getEntity(id);
			if (e != null) {
				e.discard();
			}
		}

		private boolean canStand(BlockPos pos) {
			return level.getBlockState(pos).isAir() && !level.getBlockState(pos.below()).isAir();
		}
	}

	static void register() {
		ChaosMod.onStop(() -> {
			for (Active a : new ArrayList<>(ACTIVE)) {
				a.finish();
			}
		});
	}

	private static String id(BlockState st) {
		return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()).toString();
	}

	/** Оживить блок рядом с игроком. Возвращает название блока. */
	static String start(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		ThreadLocalRandom r = ThreadLocalRandom.current();

		// ищем безопасные блоки в радиусе 10
		List<BlockPos> found = new ArrayList<>();
		BlockPos c = p.blockPosition();
		for (BlockPos bp : BlockPos.betweenClosed(c.offset(-10, -4, -10), c.offset(10, 4, 10))) {
			BlockState st = level.getBlockState(bp);
			for (Block b : SAFE) {
				if (st.is(b)) {
					found.add(bp.immutable());
					break;
				}
			}
		}

		boolean real = !found.isEmpty();
		BlockPos origin;
		BlockState state;
		if (real) {
			origin = found.get(r.nextInt(found.size()));
			state = level.getBlockState(origin);
			level.setBlock(origin, Blocks.AIR.defaultBlockState(), 3);
		} else {
			double a = r.nextDouble(Math.PI * 2);
			origin = BlockPos.containing(p.getX() + Math.cos(a) * 7, p.getY(), p.getZ() + Math.sin(a) * 7);
			state = SAFE[r.nextInt(SAFE.length)].defaultBlockState();
		}
		String title = state.getBlock().getName().getString();

		Active a = new Active(level, origin, state, real);
		ACTIVE.add(a);
		Vec3 at = Vec3.atBottomCenterOf(origin);
		String pos = ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z);
		ChaosMod.run(level, at, "summon chicken " + pos + " {UUID:" + ChaosMod.uuidNbt(a.chicken)
				+ ",Invulnerable:1b,PersistenceRequired:1b,CustomName:\"Ножки\"}");
		ChaosMod.run(level, at, "summon block_display " + pos + " {UUID:" + ChaosMod.uuidNbt(a.display)
				+ ",block_state:{Name:\"" + id(state) + "\"},"
				+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
				+ "scale:[0.9f,0.9f,0.9f],translation:[-0.45f,-0.45f,-0.45f]}}");
		ChaosMod.run(level, at, "ride " + a.display + " mount " + a.chicken);
		ChaosMod.run(level, at, "effect give " + a.chicken + " speed " + (SECONDS + 2) + " 2 true");

		boolean chase = r.nextBoolean();
		Voice.say(level, at, chase ? "pig_angry" : "salam", "Оживший " + title, "§6",
				chase ? "Я иду за тобой!" : "Сәлам туганнарга! Я побежал!", chase ? 1.3 : 1.0);
		Fx.particles(level, at.add(0, 0.6, 0), "minecraft:poof", 0.5, 0.05, 30);
		Fx.sound(level, at, "minecraft:entity.chicken.egg", 2, 0.5);

		long[] lastBump = {0};
		for (int t = 0; t < SECONDS * 20; t += 4) {
			ChaosMod.later(t, () -> {
				try {
					if (a.done || !(level.getEntity(a.chicken) instanceof Mob mob)) {
						return;
					}
					if (!p.isAlive() || p.level() != level) {
						return;
					}
					Vec3 d = chase ? p.position().subtract(mob.position()) : mob.position().subtract(p.position());
					if (d.lengthSqr() < 1.0E-4) {
						d = new Vec3(1, 0, 0);
					}
					Vec3 go = d.normalize().scale(8);
					mob.getNavigation().moveTo(mob.getX() + go.x, mob.getY(), mob.getZ() + go.z, 1.6);
					// догнал: лёгкий пинок, не чаще раза в 2 секунды
					if (chase && mob.distanceToSqr(p) < 2.4 && ChaosMod.now - lastBump[0] >= 40) {
						lastBump[0] = ChaosMod.now;
						ChaosMod.run(level, p.position(), "damage " + p.getStringUUID() + " 1 minecraft:mob_attack");
						Fx.sound(level, p.position(), "minecraft:entity.chicken.hurt", 1.5, 0.7);
					}
				} catch (Exception e) {
					ChaosMod.LOGGER.warn("[chaosmod] ошибка ожившего блока: {}", e.toString());
				}
			});
		}
		ChaosMod.later(SECONDS * 20, a::finish);
		return title;
	}
}
