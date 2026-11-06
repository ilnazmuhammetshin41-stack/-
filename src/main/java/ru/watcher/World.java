package ru.watcher;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/** Правила мира: всегда ночь, злые мобы только пугают, до боя с Пугалом умереть нельзя. */
final class World {

	private World() {}

	/** true, пока идёт дневная сцена (тогда день, иначе всегда ночь). */
	static boolean dayScene = false;

	static void register() {
		ServerLivingEntityEvents.ALLOW_DAMAGE.register(World::allowDamage);
	}

	/** false отменяет урон. */
	static boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
		if (entity.entityTags().contains(Figure.TAG) || entity.entityTags().contains("watcher_actor")) {
			return false;          // Пугало, которое ходит за игроком, и актёры сценок бессмертны (убить можно только командой)
		}
		if (!(entity instanceof ServerPlayer p)) {
			return true;
		}
		if (Cut.active(p)) {
			return false;
		}
		Entity attacker = source.getEntity();
		if (attacker instanceof Mob && Quest.phase != 3 && !attacker.entityTags().contains("watcher_boss")) {
			return false;      // обычные злые мобы только пугают (в бою с Пугалом они бьют по-настоящему)
		}
		if (Quest.deathProtected(p) && p.getHealth() - amount <= 0.0F) {
			p.setHealth(1.0F);   // полсердца, но живой
			Quest.onNearDeath(p);
			return false;
		}
		return true;
	}

	/** Правила игры. Названия правил в версиях разные, поэтому пробуем оба. */
	static void applyRules(MinecraftServer server) {
		ServerLevel level = server.overworld();
		Vec3 at = Vec3.ZERO;
		if (!Util.tryRun(level, at, "gamerule advance_time false")) {
			Util.tryRun(level, at, "gamerule doDaylightCycle false");
		}
		if (!Util.tryRun(level, at, "gamerule mob_griefing false")) {
			Util.tryRun(level, at, "gamerule mobGriefing false");
		}
		if (!Util.tryRun(level, at, "gamerule spawn_phantoms false")) {
			Util.tryRun(level, at, "gamerule doInsomnia false");
		}
		setDay(level, dayScene);
	}

	static void setDay(ServerLevel level, boolean day) {
		dayScene = day;
		Util.tryRun(level, Vec3.ZERO, day ? "time set day" : "time set midnight");
	}
}
