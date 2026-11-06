package ru.watcher;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Движок сценок (воспоминаний). Игрока переносят в поле (или просто затемняют экран), он невидим, неуязвим
 * и стоит на месте глазами Пугала, потом всё убирается и игрок возвращается туда же с теми же вещами.
 */
final class Cut {

	interface Script {
		void run(Cut c);
	}

	private static final Map<UUID, Cut> ACTIVE = new HashMap<>();

	final ServerPlayer p;
	final ServerLevel level;
	final boolean toField;
	final boolean day;
	final boolean returnBack;
	private final Runnable onEnd;
	private final List<UUID> actors = new ArrayList<>();
	private Vec3 ret;
	private float retYaw;
	private float retPitch;
	private boolean ended;

	private Cut(ServerPlayer p, boolean toField, boolean day, boolean returnBack, Runnable onEnd) {
		this.p = p;
		this.level = (ServerLevel) p.level();
		this.toField = toField;
		this.day = day;
		this.returnBack = returnBack;
		this.onEnd = onEnd;
	}

	static boolean active(ServerPlayer p) {
		return ACTIVE.containsKey(p.getUUID());
	}

	static void reset() {
		ACTIVE.clear();
	}

	/** Запустить сценку. toField=false: просто чёрный экран на месте. Вернёт false, если уже идёт другая. */
	static boolean start(ServerPlayer p, boolean toField, boolean day, boolean returnBack, Script script, Runnable onEnd) {
		if (active(p)) {
			return false;
		}
		Cut c = new Cut(p, toField, day, returnBack, onEnd);
		ACTIVE.put(p.getUUID(), c);
		c.ret = p.position();
		c.retYaw = p.getYRot();
		c.retPitch = p.getXRot();
		Quest.cutActive = true;
		Quest.retX = c.ret.x;
		Quest.retY = c.ret.y;
		Quest.retZ = c.ret.z;
		Quest.retYaw = c.retYaw;
		Quest.retPitch = c.retPitch;
		Quest.save(c.level.getServer());

		Util.runAs(p, "effect give @s minecraft:blindness 12 0 true");
		c.freezeEffects();
		if (toField) {
			World.setDay(c.level, day);
			Field.ensure(c.level, () -> {
				if (c.ended) {
					return;
				}
				c.placeCamera();
				Util.runAs(p, "effect clear @s minecraft:blindness");
				if (!day) {
					Util.runAs(p, "effect give @s minecraft:night_vision 900 0 true");
				}
				c.lockLoop();
				script.run(c);
			});
		} else {
			script.run(c);
		}
		return true;
	}

	private void freezeEffects() {
		Util.runAs(p, "effect give @s minecraft:slowness 900 255 true");
		Util.runAs(p, "effect give @s minecraft:jump_boost 900 128 true");
		Util.runAs(p, "effect give @s minecraft:resistance 900 4 true");
		Util.runAs(p, "effect give @s minecraft:invisibility 900 0 true");
	}

	private void placeCamera() {
		Util.runAs(p, "tp @s " + Util.n(Field.CAM.x) + " " + Util.n(Field.CAM.y) + " " + Util.n(Field.CAM.z) + " "
				+ Util.n(Field.CAM_YAW) + " " + Util.n(Field.CAM_PITCH));
	}

	private void lockLoop() {
		if (ended || !toField) {
			return;
		}
		Util.runAs(p, "tp @s " + Util.n(Field.CAM.x) + " " + Util.n(Field.CAM.y) + " " + Util.n(Field.CAM.z) + " "
				+ Util.n(Field.CAM_YAW) + " " + Util.n(Field.CAM_PITCH));
		Util.later(3, this::lockLoop);
	}

	// ====== Помощники сценариев ======

	/** Выполнить через ticks тиков, если сценка ещё идёт. */
	void at(int ticks, Runnable r) {
		Util.later(ticks, () -> {
			if (!ended) {
				r.run();
			}
		});
	}

	/** Реплика в момент t; возвращает момент, когда можно говорить следующую (после паузы). */
	int voice(int t, String id) {
		Lines.Line l = Lines.get(id);
		int len = l == null ? 40 : l.ticks();
		at(t, () -> Voice.say(p, id));
		return t + len + 14;
	}

	/** Чёрный экран на dur тиков, начиная с t. */
	void black(int t, int dur) {
		at(t, () -> Util.runAs(p, "effect give @s minecraft:blindness " + Math.max(1, (dur + 19) / 20) + " 0 true"));
	}

	/** Полная тишина (глушит все звуки) на dur тиков. */
	void silence(int t, int dur) {
		for (int k = 0; k < dur; k += 4) {
			at(t + k, () -> Util.runAs(p, "stopsound @s"));
		}
	}

	UUID actor(UUID id) {
		actors.add(id);
		return id;
	}

	void end(int t) {
		at(t, this::finish);
	}

	/** Завершить: убрать актёров, снять эффекты, вернуть игрока. */
	void finish() {
		if (ended) {
			return;
		}
		ended = true;
		ACTIVE.remove(p.getUUID());
		for (UUID a : actors) {
			Actors.kill(level, a);
		}
		for (String e : new String[] {"slowness", "jump_boost", "resistance", "invisibility", "night_vision", "blindness"}) {
			Util.runAs(p, "effect clear @s minecraft:" + e);
		}
		if (toField) {
			World.setDay(level, false);
			if (returnBack) {
				Util.runAs(p, "tp @s " + Util.n(ret.x) + " " + Util.n(ret.y) + " " + Util.n(ret.z) + " "
						+ Util.n(retYaw) + " " + Util.n(retPitch));
			}
		}
		Quest.cutActive = false;
		Quest.save(level.getServer());
		if (onEnd != null) {
			onEnd.run();
		}
	}

	/** После аварийного выхода из игры посреди сценки: вернуть игрока на место и снять эффекты. */
	static void recover(ServerPlayer p) {
		if (!Quest.cutActive || active(p)) {
			return;
		}
		for (String e : new String[] {"slowness", "jump_boost", "resistance", "invisibility", "night_vision", "blindness"}) {
			Util.runAs(p, "effect clear @s minecraft:" + e);
		}
		if (p.getY() > 150 && Math.abs(p.getX() - Field.CX) < 80 && Math.abs(p.getZ() - Field.CZ) < 80 && Quest.phase < 3) {
			Util.runAs(p, "tp @s " + Util.n(Quest.retX) + " " + Util.n(Quest.retY) + " " + Util.n(Quest.retZ) + " "
					+ Util.n(Quest.retYaw) + " " + Util.n(Quest.retPitch));
		}
		World.setDay((ServerLevel) p.level(), false);
		Quest.cutActive = false;
	}
}
