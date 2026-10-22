package ru.chaos;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/**
 * Золотые пиглины: пиглины и брутальные пиглины больше не нападают на игроков, а подходят и
 * кидаются золотом.
 */
final class GoldPiglins {

	/** Откуда пиглины замечают игрока и идут к нему. */
	static final double NOTICE_RANGE = 24;
	/** С какого расстояния начинают кидать золото. */
	static final double THROW_RANGE = 12;
	/** Пауза между бросками одного пиглина (тики). */
	static final int THROW_EVERY = 14;
	/** Каждый N-й бросок сопровождается фразой. */
	static final int PHRASE_EVERY = 10;

	private static final Map<UUID, Integer> THROWS = new HashMap<>();

	private GoldPiglins() {}

	private static boolean isPiglin(EntityType<?> t) {
		return t == EntityType.PIGLIN || t == EntityType.PIGLIN_BRUTE;
	}

	static void register() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> THROWS.clear());

		// Пиглины не наносят урон игрокам
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			Entity attacker = source.getEntity();
			return !(entity instanceof ServerPlayer && attacker != null && isPiglin(attacker.getType()));
		});

		ServerTickEvents.END_SERVER_TICK.register(GoldPiglins::tick);
	}

	private static void tick(MinecraftServer server) {
		if (ChaosMod.now % 4 != 0) {
			return;
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (p.isSpectator() || !p.isAlive()) {
				continue;
			}
			ServerLevel level = (ServerLevel) p.level();
			List<Entity> found = level.getEntities((Entity) null, p.getBoundingBox().inflate(NOTICE_RANGE),
					e -> isPiglin(e.getType()) && e instanceof Mob && e.isAlive());
			for (Entity e : found) {
				Mob mob = (Mob) e;
				mob.setTarget(null);
				double dist = mob.distanceTo(p);
				if (dist > 3.5) {
					mob.getNavigation().moveTo(p.getX(), p.getY(), p.getZ(), 1.3);
				} else {
					mob.getNavigation().stop();
				}
				if (dist < THROW_RANGE && ChaosMod.offCooldown(UUID.nameUUIDFromBytes(("gold" + mob.getStringUUID()).getBytes()), THROW_EVERY)) {
					throwGold(level, mob, p);
				}
			}
		}
	}

	private static void throwGold(ServerLevel level, Mob piglin, ServerPlayer target) {
		Vec3 from = piglin.position().add(0, 1.4, 0);
		Vec3 dir = target.getEyePosition().subtract(from);
		double len = Math.max(0.1, dir.length());
		double speed = Math.min(0.55, 0.2 + len * 0.04);
		Vec3 m = dir.scale(speed / len).add(0, 0.18, 0);
		boolean ingot = ThreadLocalRandom.current().nextInt(10) < 6;
		String item = ingot ? "{id:\"minecraft:gold_ingot\",count:1}" : "{id:\"minecraft:gold_nugget\",count:3}";
		ChaosMod.run(level, from, "summon item " + ChaosMod.n(from.x) + " " + ChaosMod.n(from.y) + " " + ChaosMod.n(from.z)
				+ " {Item:" + item + ",Motion:[" + ChaosMod.n(m.x) + "d," + ChaosMod.n(m.y) + "d," + ChaosMod.n(m.z) + "d],PickupDelay:5}");
		Fx.sound(level, from, "minecraft:entity.piglin.admiring_item", 1.5, 1.0 + ThreadLocalRandom.current().nextDouble(0.4));
		Fx.particles(level, from, "minecraft:wax_on", 0.2, 0.3, 3);

		int n = THROWS.merge(piglin.getUUID(), 1, Integer::sum);
		if (n % PHRASE_EVERY == 1) {
			if (n == 1) {
				ChaosMod.announce(target, "ПИГЛИНЫ ПРИШЛИ С ЗОЛОТОМ!", "золото, золото, золото");
			}
			Voice.say(level, from, "halal", piglin.getType() == EntityType.PIGLIN_BRUTE ? "Брутальный пиглин" : "Пиглин", "§e",
					"Хәләл акча! Золото, золото, золото!", piglin.getType() == EntityType.PIGLIN_BRUTE ? 0.8 : 1.1);
		}
	}
}
