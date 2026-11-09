package ru.watcher;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/**
 * Способность Пугала «Взгляд»: противник (метка wt_gaze), на которого смотрит игрок, замирает.
 * Босс (метка wt_boss) выдерживает взгляд недолго: через 4 секунды сбрасывает его и 6 секунд не замирает.
 */
final class Gaze {

	private static final Set<UUID> FROZEN = new HashSet<>();
	private static final Map<UUID, Long> SINCE = new HashMap<>();
	private static final Map<UUID, Long> RESIST = new HashMap<>();
	/** Вызывается при первом в главе замирании противника (для реплики). */
	static Runnable onFirst = null;
	static boolean enabled = true;

	private Gaze() {}

	static void reset() {
		FROZEN.clear();
		SINCE.clear();
		RESIST.clear();
	}

	static boolean frozen(UUID id) {
		return FROZEN.contains(id);
	}

	/** Смотрит ли игрок на точку (с учётом стен). */
	static boolean looking(ServerPlayer p, net.minecraft.world.entity.Entity e, double cos) {
		Vec3 mid = e.position().add(0, e.getBbHeight() * 0.6, 0);
		return Util.isLooking(p, mid, cos) && p.hasLineOfSight(e);
	}

	static void tick(ServerPlayer p) {
		if (Util.now % 2 != 0) {
			return;
		}
		ServerLevel level = (ServerLevel) p.level();
		boolean can = enabled && !Cine.active(p) && !p.isSpectator() && p.isAlive();
		for (Mob m : level.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(40), e -> e.entityTags().contains("wt_gaze"))) {
			UUID id = m.getUUID();
			boolean boss = m.entityTags().contains("wt_boss");
			boolean see = can && looking(p, m, 0.86);
			if (see && boss && RESIST.getOrDefault(id, 0L) > Util.now) {
				see = false;
			}
			if (see && boss && FROZEN.contains(id) && Util.now - SINCE.getOrDefault(id, Util.now) > 80) {
				see = false;
				RESIST.put(id, Util.now + 120);
				Util.bar(p, "§4Жнец сбросил твой взгляд!");
				Util.play(p, "minecraft:entity.wither_skeleton.ambient", "master", m.position(), 1.6, 0.6);
			}
			if (see && !FROZEN.contains(id)) {
				FROZEN.add(id);
				SINCE.put(id, Util.now);
				m.setNoAi(true);
				m.setDeltaMovement(Vec3.ZERO);
				Vec3 c = m.position().add(0, m.getBbHeight() * 0.7, 0);
				Util.run(level, c, "particle minecraft:end_rod " + Util.n(c.x) + " " + Util.n(c.y) + " " + Util.n(c.z) + " 0.25 0.5 0.25 0.01 8 normal");
				if (onFirst != null) {
					Runnable r = onFirst;
					onFirst = null;
					r.run();
				}
			} else if (!see && FROZEN.contains(id)) {
				FROZEN.remove(id);
				m.setNoAi(false);
			}
		}
	}
}
