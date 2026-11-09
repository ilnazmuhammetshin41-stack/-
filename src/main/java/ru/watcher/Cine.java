package ru.watcher;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Кино-сцены без телепортов в другие места: игрок на время становится наблюдателем и смотрит «глазами» невидимой
 * камеры, которая плавно летит по ключевым точкам. Сверху кино-полосы, вход и выход через мягкое затемнение.
 * В конце игрок возвращается туда, где стоял (или в заданную точку), в выживание.
 */
final class Cine {

	/** Ключевая точка камеры: момент (тик от начала), позиция, поворот. */
	record Key(int t, Vec3 pos, float yaw, float pitch) {}

	static final class Shot {
		final ServerPlayer p;
		final ServerLevel level;
		final List<Key> keys;
		final int length;
		final Vec3 endAt;
		final float endYaw;
		final Runnable onEnd;
		final UUID cam = UUID.randomUUID();
		final boolean wasCreative;
		final Vec3 ret;
		final float retYaw;
		int t = 0;
		boolean ending = false;
		boolean done = false;

		Shot(ServerPlayer p, List<Key> keys, int length, Vec3 endAt, float endYaw, Runnable onEnd) {
			this.p = p;
			this.level = (ServerLevel) p.level();
			this.keys = keys;
			this.length = length;
			this.endAt = endAt;
			this.endYaw = endYaw;
			this.onEnd = onEnd;
			this.wasCreative = p.isCreative();
			this.ret = p.position();
			this.retYaw = p.getYRot();
		}

		/** Событие в момент t сцены (если сцена ещё идёт). */
		void at(int tick, Runnable r) {
			Util.later(tick, () -> {
				if (!done) {
					r.run();
				}
			});
		}
	}

	private static final Map<UUID, Shot> ACTIVE = new HashMap<>();

	private Cine() {}

	static boolean active(ServerPlayer p) {
		return ACTIVE.containsKey(p.getUUID());
	}

	static void reset() {
		ACTIVE.clear();
	}

	/** Поворот камеры, чтобы смотреть из from на to. */
	static float yaw(Vec3 from, Vec3 to) {
		return (float) Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
	}

	static float pitch(Vec3 from, Vec3 to) {
		double h = Math.hypot(to.x - from.x, to.z - from.z);
		return (float) -Math.toDegrees(Math.atan2(to.y - from.y, h));
	}

	static Key look(int t, Vec3 pos, Vec3 target) {
		return new Key(t, pos, yaw(pos, target), pitch(pos, target));
	}

	/**
	 * Запустить сцену. endAt: куда поставить игрока в конце (null: туда, где стоял). Вернёт сцену, чтобы добавить события.
	 * Если уже идёт другая сцена, вернёт null.
	 */
	static Shot start(ServerPlayer p, List<Key> keys, int length, Vec3 endAt, float endYaw, Runnable onEnd) {
		if (active(p) || keys.isEmpty()) {
			return null;
		}
		Shot s = new Shot(p, new ArrayList<>(keys), length, endAt, endYaw, onEnd);
		ACTIVE.put(p.getUUID(), s);
		Story.cine = true;
		Story.retX = endAt != null ? endAt.x : s.ret.x;
		Story.retY = endAt != null ? endAt.y : s.ret.y;
		Story.retZ = endAt != null ? endAt.z : s.ret.z;
		Story.save(s.level.getServer());
		Key k = keys.get(0);
		Overlay.base(p, "lb_black");
		Util.run(s.level, k.pos(), "summon armor_stand " + Util.n(k.pos().x) + " " + Util.n(k.pos().y) + " " + Util.n(k.pos().z)
				+ " {UUID:" + Util.uuidNbt(s.cam) + ",Invisible:1b,Marker:1b,NoGravity:1b,Invulnerable:1b,Silent:1b,"
				+ "Tags:[\"wt_cam\"],Rotation:[" + Util.n(k.yaw()) + "f," + Util.n(k.pitch()) + "f]}");
		p.setGameMode(GameType.SPECTATOR);
		Util.runAs(p, "tp @s " + Util.n(k.pos().x) + " " + Util.n(k.pos().y) + " " + Util.n(k.pos().z));
		s.at(2, () -> attach(s));
		s.at(4, () -> Overlay.base(p, "lb_f2"));
		s.at(7, () -> Overlay.base(p, "lb_f1"));
		s.at(10, () -> Overlay.base(p, "lb"));
		return s;
	}

	private static void attach(Shot s) {
		Entity cam = s.level.getEntity(s.cam);
		if (cam != null && s.p.getCamera() != cam) {
			camera(s.p, cam);
		}
	}

	/** Сменить камеру игрока (у ненастоящего игрока автотеста камеры нет: там это пропускается). */
	private static void camera(ServerPlayer p, Entity e) {
		try {
			p.setCamera(e);
		} catch (RuntimeException ex) {
			if (!(p instanceof net.fabricmc.fabric.api.entity.FakePlayer)) {
				Util.LOGGER.warn("[watcher] не удалось сменить камеру: {}", ex.toString());
			}
		}
	}

	/** Позиция и поворот камеры в момент t (плавно между ключами). */
	static Key sample(List<Key> keys, double t) {
		if (t <= keys.get(0).t()) {
			return keys.get(0);
		}
		for (int i = 0; i + 1 < keys.size(); i++) {
			Key a = keys.get(i);
			Key b = keys.get(i + 1);
			if (t <= b.t()) {
				double u = (t - a.t()) / Math.max(1.0, b.t() - a.t());
				u = u * u * (3 - 2 * u);
				Vec3 pos = a.pos().add(b.pos().subtract(a.pos()).scale(u));
				double dy = ((b.yaw() - a.yaw()) % 360 + 540) % 360 - 180;
				return new Key((int) t, pos, (float) (a.yaw() + dy * u), (float) (a.pitch() + (b.pitch() - a.pitch()) * u));
			}
		}
		return keys.get(keys.size() - 1);
	}

	/** Каждый тик: двигать камеры, держать игрока «привязанным» к камере. */
	static void tick() {
		if (ACTIVE.isEmpty()) {
			return;
		}
		for (Shot s : new ArrayList<>(ACTIVE.values())) {
			if (s.done) {
				continue;
			}
			s.t++;
			if (!s.p.isAlive() || s.p.hasDisconnected()) {
				finish(s, true);
				continue;
			}
			Key k = sample(s.keys, s.t);
			Util.run(s.level, k.pos(), "tp " + s.cam + " " + Util.n(k.pos().x) + " " + Util.n(k.pos().y) + " " + Util.n(k.pos().z)
					+ " " + Util.n(k.yaw()) + " " + Util.n(k.pitch()));
			if (s.t > 2 && s.t % 5 == 0) {
				attach(s);
			}
			if (!s.ending && s.t >= s.length) {
				s.ending = true;
				Overlay.base(s.p, "lb_f1");
				s.at(3, () -> Overlay.base(s.p, "lb_f2"));
				s.at(6, () -> Overlay.base(s.p, "lb_black"));
				s.at(9, () -> finish(s, false));
			}
		}
	}

	/** Закончить сцену: вернуть игрока, выйти из темноты. */
	static void finish(Shot s, boolean quiet) {
		if (s.done) {
			return;
		}
		s.done = true;
		ACTIVE.remove(s.p.getUUID());
		ServerPlayer p = s.p;
		camera(p, p);
		p.setGameMode(s.wasCreative ? GameType.CREATIVE : GameType.SURVIVAL);
		Vec3 to = s.endAt != null ? s.endAt : s.ret;
		float yaw = s.endAt != null ? s.endYaw : s.retYaw;
		Util.runAs(p, "tp @s " + Util.n(to.x) + " " + Util.n(to.y) + " " + Util.n(to.z) + " " + Util.n(yaw) + " 0");
		Util.tryRun(s.level, to, "kill " + s.cam);
		Story.cine = false;
		Story.save(s.level.getServer());
		if (quiet) {
			Overlay.reset(p);
		} else {
			Overlay.base(p, "lb_f2");
			Util.later(3, () -> Overlay.base(p, "lb_f1"));
			Util.later(6, () -> Overlay.base(p, null));
		}
		if (s.onEnd != null) {
			s.onEnd.run();
		}
	}

	/** Прервать сцену (команда reset и т.п.). */
	static void abort(ServerPlayer p) {
		Shot s = ACTIVE.get(p.getUUID());
		if (s != null) {
			s.done = false;
			finishSilently(s);
		}
	}

	private static void finishSilently(Shot s) {
		s.done = true;
		ACTIVE.remove(s.p.getUUID());
		camera(s.p, s.p);
		s.p.setGameMode(s.wasCreative ? GameType.CREATIVE : GameType.SURVIVAL);
		Util.tryRun(s.level, s.ret, "kill " + s.cam);
		Overlay.reset(s.p);
		Story.cine = false;
	}

	/** После входа в игру: если сервер выключился посреди сцены, вернуть игрока в обычный режим и на место. */
	static void recover(ServerPlayer p) {
		if (active(p)) {
			return;
		}
		if (Story.cine || p.isSpectator()) {
			camera(p, p);
			p.setGameMode(GameType.SURVIVAL);
			if (Story.cine && Story.retY != 0) {
				Util.runAs(p, "tp @s " + Util.n(Story.retX) + " " + Util.n(Story.retY) + " " + Util.n(Story.retZ));
			}
			Util.tryRun((ServerLevel) p.level(), p.position(), "kill @e[tag=wt_cam]");
			Overlay.reset(p);
			Story.cine = false;
		}
	}
}
