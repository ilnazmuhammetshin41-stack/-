package ru.watcher;

import java.util.UUID;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Сцены-воспоминания. Всё в поле: сцены 1–2 днём, дальше ночью.
 * 0 пролог (чёрный экран), 1 «Поле», 2 «Пуговицы», 3 «Отвернулись», 4–6 «Расплата» (по одному глазу).
 */
final class Scenes {

	static final String[] ALL = {"0", "1", "2", "3", "4", "5", "6"};

	private Scenes() {}

	static boolean exists(String id) {
		for (String s : ALL) {
			if (s.equals(id)) {
				return true;
			}
		}
		return false;
	}

	/** Сыграть сцену. Вернёт false, если сейчас уже идёт другая. */
	static boolean play(ServerPlayer p, String id, boolean returnBack, Runnable onEnd) {
		return switch (id) {
			case "0" -> prologue(p, onEnd);
			case "1" -> field(p, onEnd);
			case "2" -> buttons(p, onEnd);
			case "3" -> turnedAway(p, onEnd);
			case "4" -> execution(p, returnBack, onEnd, Voice.PROHOR, "scream_shipovnik", "S4_01", "S4_02", "S4_03", "S4_04");
			case "5" -> execution(p, returnBack, onEnd, Voice.STEPAN, "scream_loxbster", "S5_01", "S5_02");
			case "6" -> execution(p, returnBack, onEnd, Voice.IGNAT, "scream_madjkl", "S6_01", "S6_02", "S6_03");
			default -> false;
		};
	}

	/** Все сцены подряд (для проверки). */
	static void playAll(ServerPlayer p, int index) {
		playAll(p, index, null);
	}

	/** Все сцены подряд; по окончании выполняется done. */
	static void playAll(ServerPlayer p, int index, Runnable done) {
		if (index >= ALL.length) {
			Util.bar(p, "Все сцены показаны");
			if (done != null) {
				done.run();
			}
			return;
		}
		if (!play(p, ALL[index], true, () -> playAll(p, index + 1, done))) {
			Util.bar(p, "Сейчас уже идёт сцена");
		}
	}

	// ====== 0. Пролог ======

	private static boolean prologue(ServerPlayer p, Runnable onEnd) {
		return Cut.start(p, false, false, false, c -> {
			c.black(0, 20 * 50);
			c.at(30, () -> World.setDay(c.level, false));      // игрок «заснул»: под чёрным экраном наступает ночь
			int t = 100;
			c.at(t, () -> Voice.fx(p, "breath", 0.8, 1.0));
			t += 220;
			t = c.voice(t, "S0_01");
			t += 50;
			t = c.voice(t, "S0_02");
			t += 70;
			c.at(t, () -> Util.playHead(p, "thewatcher:voice.s0_laugh", "voice", 1.0, 1.0));
			t += Lines.get("S0_laugh").ticks() + 80;
			c.end(t);
		}, onEnd);
	}

	// ====== 1. Поле (день) ======

	private static boolean field(ServerPlayer p, Runnable onEnd) {
		return Cut.start(p, true, true, true, c -> {
			ServerLevel l = c.level;
			double cx = Field.CX + 0.5;
			double cz = Field.CZ + 0.5;
			// люди проходят мимо и ни разу не смотрят на Пугало
			UUID a = c.actor(Actors.villager(l, new Vec3(cx - 30, Field.WY, cz - 16), null, false));
			UUID b = c.actor(Actors.villager(l, new Vec3(cx + 24, Field.WY, cz - 24), null, false));
			UUID d = c.actor(Actors.villager(l, new Vec3(cx - 20, Field.WY, cz - 30), null, false));
			c.at(10, () -> Actors.walk(l, a, new Vec3(cx - 30, Field.WY, cz - 16), new Vec3(cx + 20, Field.WY, cz - 16), 420, null));
			c.at(40, () -> Actors.walk(l, b, new Vec3(cx + 24, Field.WY, cz - 24), new Vec3(cx - 22, Field.WY, cz - 24), 440, null));
			c.at(30, () -> Actors.walk(l, d, new Vec3(cx - 20, Field.WY, cz - 30), new Vec3(cx - 6, Field.WY, cz - 12), 260, null));
			int t = 70;
			t = c.voice(t, "S1_01");
			t = c.voice(t, "S1_02");
			t = c.voice(t, "S1_03");
			t = c.voice(t, "S1_04");
			c.end(t + 60);
		}, onEnd);
	}

	// ====== 2. Пуговицы (день) ======

	private static boolean buttons(ServerPlayer p, Runnable onEnd) {
		return Cut.start(p, true, true, true, c -> {
			ServerLevel l = c.level;
			double cx = Field.CX + 0.5;
			double cz = Field.CZ + 0.5;
			Vec3 gate = Field.VILLAGE_GATE;
			Vec3 near = new Vec3(cx, Field.WY, cz - 4.5);
			UUID luna = c.actor(Actors.villager(l, gate, Voice.LUNA, true));
			c.at(10, () -> Actors.walk(l, luna, gate, near, Field.WY, null));
			c.at(215, () -> Actors.tp(l, luna, near, 0));    // повернулась лицом к Пугалу
			int t = 230;
			t = c.voice(t, "S2_01");
			t = c.voice(t, "S2_02");
			c.at(t - 20, () -> Util.run(l, near, "particle minecraft:happy_villager " + Util.n(near.x) + " " + Util.n(Field.WY + 1.6) + " " + Util.n(near.z) + " 0.4 0.4 0.4 0.02 18 force"));
			t = c.voice(t, "S2_03");
			t = c.voice(t, "S2_04");
			t = c.voice(t, "S2_05");
			t = c.voice(t, "S2_06");
			t = c.voice(t, "S2_07");
			int back = t + 20;
			c.at(back, () -> Actors.walk(l, luna, near, gate, 220, null));
			c.end(back + 240);
		}, onEnd);
	}

	// ====== 3. Отвернулись (ночь) ======

	private static boolean turnedAway(ServerPlayer p, Runnable onEnd) {
		return Cut.start(p, true, false, true, c -> {
			ServerLevel l = c.level;
			Vec3 st = Field.STAGE;
			Vec3 mouth = Field.FOREST_MOUTH;
			UUID m1 = c.actor(Actors.villager(l, st.add(-3.5, 0, 0), Voice.PROHOR, false));
			UUID m2 = c.actor(Actors.villager(l, st.add(3.5, 0, 0), Voice.STEPAN, false));
			UUID m3 = c.actor(Actors.villager(l, st.add(0, 0, -2.5), Voice.IGNAT, false));
			UUID luna = c.actor(Actors.villager(l, st.add(0, 0, 1.5), Voice.LUNA, true));
			int walk = 300;
			c.at(20, () -> {
				Actors.walk(l, m1, st.add(-3.5, 0, 0), mouth.add(-2, 0, 2), walk, null);
				Actors.walk(l, m2, st.add(3.5, 0, 0), mouth.add(2, 0, 2), walk, null);
				Actors.walk(l, m3, st.add(0, 0, -2.5), mouth.add(0, 0, -2), walk, null);
				Actors.walk(l, luna, st.add(0, 0, 1.5), mouth, walk, null);
			});
			int t = 40;
			t = c.voice(t, "S3_01");
			t = c.voice(t, "S3_02");
			t = c.voice(t, "S3_03");
			t = Math.max(t, 20 + walk + 10);
			t = c.voice(t, "S3_04");
			t = c.voice(t, "S3_05");
			// Луна уходит в лес: чёрный экран, шорох и тишина
			c.at(t, () -> Actors.walk(l, luna, mouth, mouth.add(8, 0, 0), 80, null));
			c.black(t + 40, 200);
			c.silence(t + 40, 150);
			c.at(t + 50, () -> Actors.kill(l, luna));
			c.at(t + 70, () -> Voice.fx(p, "breath", 0.4, 0.8));
			int after = t + 260;
			// люди возвращаются без неё
			c.at(after, () -> {
				Actors.tp(l, m1, mouth.add(-2, 0, 2), 90);
				Actors.tp(l, m2, mouth.add(2, 0, 2), 90);
				Actors.tp(l, m3, mouth.add(0, 0, -2), 90);
				Actors.walk(l, m1, mouth.add(-2, 0, 2), Field.VILLAGE_GATE.add(0, 0, 2), 300, null);
				Actors.walk(l, m2, mouth.add(2, 0, 2), Field.VILLAGE_GATE.add(0, 0, 4), 300, null);
				Actors.walk(l, m3, mouth.add(0, 0, -2), Field.VILLAGE_GATE, 300, null);
			});
			int v = after + 20;
			v = c.voice(v, "S3_06");
			v = c.voice(v + 40, "S3_07");
			v = c.voice(v + 40, "S3_08");
			c.end(Math.max(v + 40, after + 320));
		}, onEnd);
	}

	// ====== 4–6. Расплата (ночь) ======

	private static boolean execution(ServerPlayer p, boolean returnBack, Runnable onEnd, String nick, String scream, String... ids) {
		return Cut.start(p, true, false, returnBack, c -> {
			ServerLevel l = c.level;
			Vec3 st = Field.STAGE;
			UUID man = c.actor(Actors.villager(l, st, nick, false));
			Actors.tp(l, man, st, 180);                  // стоит спиной к Пугалу, лицом к лесу
			Vec3 from = Field.FOREST_MOUTH;
			Vec3 to = st.add(1.8, 0, 0);
			UUID scare = c.actor(Actors.scarecrow(l, from, "watcher_actor", 1.45));
			int total = 30;
			for (String id : ids) {
				Lines.Line line = Lines.get(id);
				total += (line == null ? 40 : line.ticks()) + 14;
			}
			int walkTicks = total + 20;
			c.at(10, () -> Actors.walk(l, scare, from, to, walkTicks, null));
			int t = 30;
			for (String id : ids) {
				t = c.voice(t, id);
			}
			int hit = 10 + walkTicks + 5;
			// Пугало дошло: чёрный экран, крик, тишина, потом глаз в соломенной ладони
			c.black(hit, 160);
			c.at(hit + 4, () -> {
				Voice.fx(p, scream, 1.0, 1.0);
				Util.playHead(p, "minecraft:entity.slime.squish", "master", 1.0, 0.6);
			});
			c.at(hit + 10, () -> Actors.kill(l, man));
			UUID eye = UUID.randomUUID();
			c.actor(eye);
			c.at(hit + 170, () -> Util.run(l, st, "summon item_display " + Util.n(st.x) + " " + Util.n(Field.WY + 1.4) + " " + Util.n(st.z)
					+ " {UUID:" + Util.uuidNbt(eye) + ",item:{id:\"minecraft:ender_eye\",count:1},billboard:\"center\","
					+ "Glowing:1b,glow_color_override:16711680,brightness:{block:15,sky:15},"
					+ "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[1.6f,1.6f,1.6f],translation:[0f,0f,0f]}}"));
			c.end(hit + 170 + 120);
		}, onEnd);
	}
}
