package ru.watcher;

import java.util.UUID;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Татарочка: манекен со своим скином. */
final class Actors {

	private Actors() {}

	static float yawTo(Vec3 from, Vec3 to) {
		return (float) Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
	}

	/** Манекен со своим скином (textures/entity/tatarochka.png), с именем над головой, бессмертный. */
	static UUID companion(ServerLevel l, Vec3 at, String name, float yaw) {
		UUID id = UUID.randomUUID();
		Util.run(l, at, "summon mannequin " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {UUID:" + Util.uuidNbt(id) + ",profile:{texture:\"thewatcher:entity/tatarochka\",model:\"slim\"},"
				+ "hide_description:1b,immovable:1b,Invulnerable:1b,Silent:1b,PersistenceRequired:1b,CustomName:\"" + Util.esc(name)
				+ "\",CustomNameVisible:1b,Rotation:[" + Util.n(yaw) + "f,0f],Tags:[\"wt_tat\"]}");
		return id;
	}
}
