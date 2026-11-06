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
			Field.chooseIfNeeded(p);
			World.setDay(c.level, day);
			Field.ensure(c.level, () -> {
				if (c.ended) {
					return;
				}
				Field.props(c.level, true, () -> {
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
			});
		} else {
			script.run(c);
		}
		return true;
	}

	/** Во время сценки игрок стоит: нет ни ходьбы, ни прыжка (сила прыжка обнуляется), и нет ночной «тьмы» обзора. */
	private void freezeEffects() {
		Util.tryAs(p, "effect clear @s minecraft:darkness");
		Util.runAs(p, "effect give @s minecraft:slowness 900 255 true");
		Util.runAs(p, "effect give @s minecraft:resistance 900 4 true");
		Util.runAs(p, "effect give @s minecraft:invisibility 900 0 true");
		Util.tryAs(p, "attribute @s minecraft:jump_strength modifier remove thewatcher:nojump");
		Util.runAs(p, "attribute @s minecraft:jump_strength modifier add thewatcher:nojump -1 add_multiplied_total");
	}

	private static final String[] FROZEN = {"slowness", "jump_boost", "resistance", "invisibility", "night_vision", "blindness", "darkness"};

	/** Снять всё, что держит игрока в сценке (в том числе запрет прыжка). */
	private static void unfreeze(ServerPlayer p) {
		for (String e : FROZEN) {
			Util.tryAs(p, "effect clear @s minecraft:" + e);
		}
		Util.tryAs(p, "attribute @s minecraft:jump_strength modifier remove thewatcher:nojump");
	}

	private void placeCamera() {
		Util.runAs(p, "tp @s " + Util.n(Field.CAM.x) + " " + Util.n(Field.CAM.y) + " " + Util.n(Field.CAM.z) + " "
				+ Util.n(Field.CAM_YAW) + " " + Util.n(Field.CAM_PITCH));
	}

	/** Раз в 2 секунды: если игрока сдвинули, вернуть на место (вращение не трогаем, камера свободна). */
	private void lockLoop() {
		if (ended || !toField) {
			return;
		}
		if (p.position().distanceToSqr(Field.CAM) > 4.0) {
			Util.runAs(p, "tp @s " + Util.n(Field.CAM.x) + " " + Util.n(Field.CAM.y) + " " + Util.n(Field.CAM.z));
		}
		Util.later(40, this::lockLoop);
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
		unfreeze(p);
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

	/** Прервать сценку игрока без возврата (команда reset): убрать актёров и снять эффекты. */
	static void abort(ServerPlayer p) {
		Cut c = ACTIVE.remove(p.getUUID());
		if (c != null) {
			c.ended = true;
			for (UUID a : c.actors) {
				Actors.kill(c.level, a);
			}
		}
		clearEffects(p);
		Quest.cutActive = false;
	}

	private static void clearEffects(ServerPlayer p) {
		unfreeze(p);
	}

	/**
	 * После входа в игру: если игрок остался на небесном поле (вылетел во время финала или сценки) или с зависшими
	 * эффектами сценки, вернуть его на землю. Во время боя (фаза 3) поле это нормально, там он остаётся.
	 */
	static void recover(ServerPlayer p) {
		if (active(p)) {
			return;
		}
		if (Quest.cutActive) {
			clearEffects(p);
			Quest.cutActive = false;
		}
		if (p.getY() < 150 || Quest.phase == 3) {
			return;
		}
		boolean inField = Math.abs(p.getX() - Field.CX) < 90 && Math.abs(p.getZ() - Field.CZ) < 90;
		boolean legacy = Math.abs(p.getX() - 1200) < 90 && Math.abs(p.getZ() - 1200) < 90;
		if (!inField && !legacy) {
			return;
		}
		clearEffects(p);
		double x = 0.5;
		double y = 100;
		double z = 0.5;
		if (Quest.caveBuilt && Quest.caveSurface > 0) {
			x = Quest.exX + 3.5;
			y = Quest.caveSurface + 2;
			z = Quest.exZ + 3.5;
		} else if (Quest.retY > 0 && Quest.retY < 150) {
			x = Quest.retX;
			y = Quest.retY;
			z = Quest.retZ;
		}
		Util.runAs(p, "tp @s " + Util.n(x) + " " + Util.n(y) + " " + Util.n(z));
		Util.runAs(p, "effect give @s minecraft:slow_falling 30 0 true");
		World.setDay((ServerLevel) p.level(), false);
	}
}
