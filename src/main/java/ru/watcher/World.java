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

/** Правила мира главы: ночь, свои мобы не появляются, вещи не теряются, бьют только враги истории. */
final class World {

	private World() {}

	/** true, пока идёт дневное воспоминание. */
	static boolean dayScene = false;
	private static long lastWardMsg = 0;

	static void register() {
		ServerLivingEntityEvents.ALLOW_DAMAGE.register(World::allowDamage);
	}

	/** false отменяет урон. */
	static boolean allowDamage(LivingEntity entity, DamageSource source, float amount) {
		java.util.Set<String> tags = entity.entityTags();
		if (tags.contains("wt_actor") || tags.contains("wt_garden") || tags.contains("wt_prop")) {
			return false;              // актёры, призраки и реквизит бессмертны
		}
		Entity attacker = source.getEntity();
		if (tags.contains("wt_shadow") && attacker instanceof ServerPlayer hit && !Gaze.frozen(entity.getUUID())) {
			if (Util.now - lastWardMsg > 40) {
				lastWardMsg = Util.now;
				Util.bar(hit, "§8Тень скользит сквозь удар. Сначала посмотри на неё.");
			}
			return false;
		}
		if (tags.contains("wt_boss") && attacker instanceof ServerPlayer sp && !Ch1.has(sp, "ward")) {
			if (Util.now - lastWardMsg > 60) {
				lastWardMsg = Util.now;
				Util.bar(sp, "§cБез соломенного оберега Жнеца не ранить");
			}
			return false;
		}
		if (!(entity instanceof ServerPlayer p)) {
			return true;
		}
		if (Cine.active(p)) {
			return false;
		}
		if (attacker instanceof Mob && !attacker.entityTags().contains("wt_enemy")) {
			return false;              // случайные мобы не бьют, только враги истории
		}
		return true;
	}

	/** Правила игры. Названия правил в версиях разные, поэтому пробуем оба. */
	static void applyRules(MinecraftServer server) {
		ServerLevel level = server.overworld();
		Vec3 at = Vec3.ZERO;
		String[][] rules = {{"advance_time false", "doDaylightCycle false"}, {"mob_griefing false", "mobGriefing false"},
				{"spawn_phantoms false", "doInsomnia false"}, {"spawn_mobs false", "doMobSpawning false"},
				{"keep_inventory true", "keepInventory true"}, {"advance_weather false", "doWeatherCycle false"}};
		for (String[] r : rules) {
			if (!Util.tryRun(level, at, "gamerule " + r[0])) {
				Util.tryRun(level, at, "gamerule " + r[1]);
			}
		}
		Util.tryRun(level, at, "weather clear");
		setDay(level, dayScene);
	}

	static void setDay(ServerLevel level, boolean day) {
		dayScene = day;
		Util.tryRun(level, Vec3.ZERO, day ? "time set day" : "time set midnight");
	}
}
