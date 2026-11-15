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

	/** Пугало-босс: живое, с ИИ, быстрое (в 2 раза быстрее прежнего), бьёт на 8. */
	static UUID boss(ServerLevel l, Vec3 at, double hp) {
		UUID id = UUID.randomUUID();
		Util.run(l, at, "summon husk " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {UUID:" + Util.uuidNbt(id) + ",PersistenceRequired:1b,Tags:[\"watcher_boss\"]," + dress() + "}");
		Util.run(l, at, "attribute " + id + " minecraft:scale base set 1.6");
		Util.run(l, at, "attribute " + id + " minecraft:max_health base set " + Util.n(hp));
		Util.run(l, at, "attribute " + id + " minecraft:attack_damage base set 8");
		Util.run(l, at, "attribute " + id + " minecraft:movement_speed base set 0.42");
		Util.run(l, at, "attribute " + id + " minecraft:follow_range base set 64");
		Util.run(l, at, "attribute " + id + " minecraft:knockback_resistance base set 0.7");
		Util.run(l, at, "data modify entity " + id + " Health set value " + Util.n(hp) + "f");
		return id;
	}

	/** Сколько раз призрак получился манекеном со скином, а сколько раз запасным жителем (для автотеста). */
	static int ghostsMannequin = 0;
	static int ghostsFallback = 0;

	/**
	 * Призрак со своим скином (манекен с текстурой из мода: textures/entity/SKIN.png), светится голубым.
	 * Если в этой версии манекен не создаётся, вместо него появится житель-актёр.
	 */
	static UUID ghost(ServerLevel l, Vec3 at, String skin, String tag, float yaw) {
		UUID id = UUID.randomUUID();
		String model = skin.equals("luna") ? "slim" : "wide";
		Util.tryRun(l, at, "team add wt_ghost");
		Util.tryRun(l, at, "team modify wt_ghost color aqua");
		Util.tryRun(l, at, "team modify wt_ghost seeFriendlyInvisibles false");
		boolean ok = Util.tryRun(l, at, "summon mannequin " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {UUID:" + Util.uuidNbt(id) + ",profile:{texture:\"thewatcher:entity/" + skin + "\",model:\"" + model + "\"},"
				+ "hide_description:1b,immovable:1b,Invulnerable:1b,Silent:1b,PersistenceRequired:1b,"
				+ (skin.equals("luna") ? "Glowing:1b," : "") + "Rotation:[" + Util.n(yaw) + "f,0f],"
				+ "Tags:[\"wt_actor\",\"wt_step\",\"" + tag + "\"]}");
		if (ok && l.getEntity(id) != null) {
			ghostsMannequin++;
		} else {
			ghostsFallback++;
			Util.run(l, at, "summon villager " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
					+ " {UUID:" + Util.uuidNbt(id) + ",NoAI:1b,Silent:1b,Invulnerable:1b,PersistenceRequired:1b,"
					+ (skin.equals("luna") ? "Age:-24000,Glowing:1b," : "") + "Rotation:[" + Util.n(yaw) + "f,0f],"
					+ "Tags:[\"wt_actor\",\"wt_step\",\"" + tag + "\"]}");
		}
		if (skin.equals("luna")) {
			Util.tryRun(l, at, "team join wt_ghost " + id);
		}
		if (skin.equals("reaper")) {
			Util.tryRun(l, at, "attribute " + id + " minecraft:scale base set 1.25");
		}
		return id;
	}

	/** Татарочка: манекен со своим скином (textures/entity/tatarochka.png), с именем над головой, неподвижный и бессмертный. */
	static UUID companion(ServerLevel l, Vec3 at, String name, float yaw) {
		UUID id = UUID.randomUUID();
		Util.run(l, at, "summon mannequin " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {UUID:" + Util.uuidNbt(id) + ",profile:{texture:\"thewatcher:entity/tatarochka\",model:\"slim\"},"
				+ "hide_description:1b,immovable:1b,Invulnerable:1b,Silent:1b,PersistenceRequired:1b,CustomName:\"" + Util.esc(name)
				+ "\",CustomNameVisible:1b,Rotation:[" + Util.n(yaw) + "f,0f],Tags:[\"wt_tat\"]}");
		return id;
	}

	/** Ворон (серый попугай без ИИ: летает только когда его двигают). */
	static UUID raven(ServerLevel l, Vec3 at, String tag) {
		UUID id = UUID.randomUUID();
		Util.run(l, at, "summon parrot " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {UUID:" + Util.uuidNbt(id) + ",Variant:4,NoAI:1b,NoGravity:1b,Invulnerable:1b,PersistenceRequired:1b,"
				+ "CustomName:\"Ворон\",Tags:[\"wt_actor\",\"wt_step\",\"" + tag + "\"]}");
		return id;
	}

	private static String black(String slot, String item) {
		return slot + ":{id:\"minecraft:" + item + "\",count:1,components:{\"minecraft:dyed_color\":1118481}}";
	}

	/** Тень: невидимый зомби в чёрной коже (видна только одежда), с ИИ, замирает от Взгляда. */
	static UUID shadow(ServerLevel l, Vec3 at) {
		UUID id = UUID.randomUUID();
		Util.run(l, at, "summon zombie " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {UUID:" + Util.uuidNbt(id) + ",PersistenceRequired:1b,CanPickUpLoot:0b,IsBaby:0b,"
				+ "Tags:[\"wt_enemy\",\"wt_gaze\",\"wt_step\",\"wt_shadow\"],"
				+ "active_effects:[{id:\"minecraft:invisibility\",duration:-1,amplifier:0,show_particles:0b}],"
				+ "equipment:{" + black("head", "leather_helmet") + "," + black("chest", "leather_chestplate") + ","
				+ black("legs", "leather_leggings") + "," + black("feet", "leather_boots") + "},"
				+ "drop_chances:{head:0.0f,chest:0.0f,legs:0.0f,feet:0.0f,mainhand:0.0f,offhand:0.0f}}");
		Util.run(l, at, "particle minecraft:large_smoke " + Util.n(at.x) + " " + Util.n(at.y + 1) + " " + Util.n(at.z) + " 0.3 0.8 0.3 0.02 25 normal");
		return id;
	}

	/** Жнец-босс: высокий скелет-иссушитель с косой (мотыгой), с ИИ. */
	static UUID reaperBoss(ServerLevel l, Vec3 at, double hp) {
		UUID id = UUID.randomUUID();
		Util.run(l, at, "summon wither_skeleton " + Util.n(at.x) + " " + Util.n(at.y) + " " + Util.n(at.z)
				+ " {UUID:" + Util.uuidNbt(id) + ",PersistenceRequired:1b,CanPickUpLoot:0b,CustomName:\"Жнец\",CustomNameVisible:1b,"
				+ "Tags:[\"wt_enemy\",\"wt_gaze\",\"wt_boss\",\"wt_step\"],"
				+ "equipment:{mainhand:{id:\"minecraft:netherite_hoe\",count:1},head:{id:\"minecraft:carved_pumpkin\",count:1}},"
				+ "drop_chances:{head:0.0f,chest:0.0f,legs:0.0f,feet:0.0f,mainhand:0.0f,offhand:0.0f}}");
		Util.run(l, at, "attribute " + id + " minecraft:scale base set 1.35");
		Util.run(l, at, "attribute " + id + " minecraft:max_health base set " + Util.n(hp));
		Util.run(l, at, "attribute " + id + " minecraft:attack_damage base set 7");
		Util.run(l, at, "attribute " + id + " minecraft:movement_speed base set 0.3");
		Util.run(l, at, "attribute " + id + " minecraft:knockback_resistance base set 0.6");
		Util.run(l, at, "attribute " + id + " minecraft:follow_range base set 48");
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
