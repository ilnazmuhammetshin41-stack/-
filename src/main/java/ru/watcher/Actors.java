package ru.watcher;

import java.util.UUID;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Актёры сценок: жители с никами и Пугало (хаск в тыкве и соломе). Всё через обычные команды. */
final class Actors {

	private Actors() {}

	/** Цвета кожаной одежды: солома и коричневые штаны. */
	private static final int STRAW = 0xDDB84A;
	private static final int BROWN = 0x8B5A2B;

	static float yawTo(Vec3 from, Vec3 to) {
		return (float) Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
	}

	/** Житель-актёр без ИИ. baby: ребёнок (Луна). */
	static UUID villager(ServerLevel l, Vec3 at, String nick, boolean baby) {
		UUID id = UUID.randomUUID();
		Util.run(l, at, "summon villager " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {UUID:" + Util.uuidNbt(id) + ",NoAI:1b,Silent:1b,Invulnerable:1b,PersistenceRequired:1b,"
				+ "Tags:[\"watcher_actor\"]"
				+ (nick == null ? "" : ",CustomName:\"" + Util.esc(nick) + "\",CustomNameVisible:1b")
				+ (baby ? ",Age:-24000" : "") + "}");
		return id;
	}

	private static String dress() {
		return "equipment:{head:{id:\"minecraft:carved_pumpkin\",count:1},"
				+ "chest:{id:\"minecraft:leather_chestplate\",count:1,components:{\"minecraft:dyed_color\":" + STRAW + "}},"
				+ "legs:{id:\"minecraft:leather_leggings\",count:1,components:{\"minecraft:dyed_color\":" + BROWN + "}}},"
				+ "drop_chances:{head:0.0f,chest:0.0f,legs:0.0f,mainhand:0.0f,offhand:0.0f,feet:0.0f}";
	}

	/** Пугало без ИИ (сценки и преследователь). */
	static UUID scarecrow(ServerLevel l, Vec3 at, String tag, double scale) {
		UUID id = UUID.randomUUID();
		Util.run(l, at, "summon husk " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {UUID:" + Util.uuidNbt(id) + ",NoAI:1b,Silent:1b,Invulnerable:1b,PersistenceRequired:1b,"
				+ "Tags:[\"" + tag + "\"]," + dress() + "}");
		Util.run(l, at, "attribute " + id + " minecraft:scale base set " + Util.n(scale));
		return id;
	}

	/** Пугало-босс: живое, с ИИ, уворачиваться можно (медленнее и слабее обычного зомби). */
	static UUID boss(ServerLevel l, Vec3 at, double hp) {
		UUID id = UUID.randomUUID();
		Util.run(l, at, "summon husk " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {UUID:" + Util.uuidNbt(id) + ",PersistenceRequired:1b,Tags:[\"watcher_boss\"]," + dress() + "}");
		Util.run(l, at, "attribute " + id + " minecraft:scale base set 1.6");
		Util.run(l, at, "attribute " + id + " minecraft:max_health base set " + Util.n(hp));
		Util.run(l, at, "attribute " + id + " minecraft:attack_damage base set 5");
		Util.run(l, at, "attribute " + id + " minecraft:movement_speed base set 0.21");
		Util.run(l, at, "attribute " + id + " minecraft:follow_range base set 64");
		Util.run(l, at, "attribute " + id + " minecraft:knockback_resistance base set 0.7");
		Util.run(l, at, "data modify entity " + id + " Health set value " + Util.n(hp) + "f");
		return id;
	}

	static void tp(ServerLevel l, UUID id, Vec3 at, float yaw) {
		Util.run(l, at, "tp " + id + " " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z) + " " + Util.n(yaw) + " 0");
	}

	static void kill(ServerLevel l, UUID id) {
		if (id != null) {
			Util.run(l, Vec3.ZERO, "kill " + id);
		}
	}

	/** Плавно «идёт» из from в to за ticks тиков (телепорт шагами, лицом по ходу). */
	static void walk(ServerLevel l, UUID id, Vec3 from, Vec3 to, int ticks, Runnable done) {
		float yaw = yawTo(from, to);
		int steps = Math.max(1, ticks / 2);
		for (int i = 1; i <= steps; i++) {
			final double t = (double) i / steps;
			final Vec3 at = from.add(to.subtract(from).scale(t));
			Util.later(i * 2, () -> tp(l, id, at, yaw));
		}
		if (done != null) {
			Util.later(steps * 2 + 1, done);
		}
	}
}
