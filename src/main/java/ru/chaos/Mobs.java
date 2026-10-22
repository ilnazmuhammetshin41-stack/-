package ru.chaos;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/**
 * Реакции мобов: корова с чаем, танцующий зомби, рассыпающийся скелет, крипер с голосом,
 * ифрит, эндермен, пиглин и бонусы за убийство нужных для прохождения мобов.
 */
final class Mobs {

	/** Шанс реакции при ударе по зомби/скелету/ифриту/эндермену/пиглину. */
	static final double HIT_CHANCE = 0.3;
	/** На каком расстоянии от игрока крипер начинает кричать (он поджигается примерно с 3 блоков). */
	static final double CREEPER_VOICE_DISTANCE = 3.6;

	/** Мобы, по которым уже били: первый удар по корове и овце срабатывает всегда. */
	private static final Set<UUID> SEEN = new HashSet<>();
	private static final Set<UUID> CREEPERS_SHOUTED = new HashSet<>();

	private Mobs() {}

	/** true, если это первый удар по этому мобу (и запоминает его). */
	static boolean firstHit(Entity e) {
		return SEEN.add(e.getUUID());
	}

	private static boolean isZombie(EntityType<?> t) {
		return t == EntityType.ZOMBIE || t == EntityType.HUSK || t == EntityType.DROWNED || t == EntityType.ZOMBIE_VILLAGER;
	}

	private static boolean isSkeleton(EntityType<?> t) {
		return t == EntityType.SKELETON || t == EntityType.STRAY || t == EntityType.BOGGED;
	}

	static void register() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			SEEN.clear();
			CREEPERS_SHOUTED.clear();
		});

		// Удары по мобам
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl) || !(entity instanceof Mob mob)) {
				return InteractionResult.PASS;
			}
			EntityType<?> t = mob.getType();
			boolean roll = ThreadLocalRandom.current().nextDouble() < HIT_CHANCE;
			if (!roll || !ChaosMod.offCooldown(mob.getUUID(), 20 * 20)) {
				return InteractionResult.PASS;
			}
			if (isZombie(t)) {
				zombieDance(sl, sp, mob);
			} else if (isSkeleton(t)) {
				skeletonShatter(sl, sp, mob);
			} else if (t == EntityType.BLAZE) {
				blazeTaunt(sl, sp, mob);
			} else if (t == EntityType.PIGLIN) {
				piglinGold(sl, sp, mob);
			} else if (t == EntityType.ENDERMAN) {
				endermanSwap(sl, sp, mob);
			}
			return InteractionResult.PASS;
		});

		// Убийства: бонусы, чтобы быстрее пройти игру
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (!(source.getEntity() instanceof ServerPlayer sp) || !(entity.level() instanceof ServerLevel sl)) {
				return;
			}
			EntityType<?> t = entity.getType();
			Vec3 at = entity.position().add(0, 0.5, 0);
			if (t == EntityType.BLAZE) {
				bonus(sl, sp, at, "minecraft:blaze_rod", 2, "ИФРИТ ПОВЕРЖЕН!", "+2 огненных стержня");
			} else if (t == EntityType.ENDERMAN) {
				bonus(sl, sp, at, "minecraft:ender_pearl", 2, "ЭНДЕРМЕН ПОВЕРЖЕН!", "+2 жемчужины Края");
			} else if (t == EntityType.GHAST) {
				bonus(sl, sp, at, "minecraft:ghast_tear", 1, "ГАСТ ПОВЕРЖЕН!", "+слеза гаста");
			} else if (isZombie(t) && ThreadLocalRandom.current().nextDouble() < 0.25) {
				ChaosMod.run(sl, at, "summon item " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z)
						+ " {Item:" + Halal.food(0) + "}");
				Voice.say(sl, at, "halal", "Зомби", "§2", "Хәләл! Держи эчпочмак.", 0.8);
			}
		});

		// Крипер: кричит, когда подходит к игроку (перед взрывом), и взрывается с салютом
		ServerTickEvents.END_SERVER_TICK.register(Mobs::tick);
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
			if (entity.getType() == EntityType.CREEPER) {
				CREEPERS_SHOUTED.remove(entity.getUUID());
				if (entity.getRemovalReason() == Entity.RemovalReason.DISCARDED && nearPlayer(level, entity.position(), 10)) {
					creeperBoom(level, entity.position());
				}
			}
		});
	}

	private static boolean nearPlayer(ServerLevel level, Vec3 pos, double range) {
		for (ServerPlayer p : level.players()) {
			if (p.position().distanceToSqr(pos) < range * range) {
				return true;
			}
		}
		return false;
	}

	private static void tick(MinecraftServer server) {
		if (ChaosMod.now % 4 != 0) {
			return;
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			ServerLevel level = (ServerLevel) p.level();
			List<Entity> creepers = level.getEntities((Entity) null, p.getBoundingBox().inflate(CREEPER_VOICE_DISTANCE),
					e -> e.getType() == EntityType.CREEPER && e.isAlive());
			for (Entity c : creepers) {
				if (CREEPERS_SHOUTED.add(c.getUUID())) {
					// фраза крипера: заменить файл voice/creeper.ogg и текст ниже
					Voice.say(level, c.position(), "creeper", "Крипер", "§a", "Кутак калганнарга!", 1);
					int id = c.getId();
					ChaosMod.later(60, () -> {
						Entity again = level.getEntity(id);
						if (again == null || !again.isAlive()) {
							return;
						}
						CREEPERS_SHOUTED.remove(c.getUUID());
					});
				}
			}
		}
	}

	private static void creeperBoom(ServerLevel level, Vec3 at) {
		Fx.sound(level, at, "minecraft:entity.generic.explode", 3, 0.7);
		Fx.sound(level, at, "minecraft:entity.firework_rocket.large_blast_far", 3, 0.8);
		Fx.particles(level, at.add(0, 1, 0), "minecraft:flash", 0.1, 0, 1);
		ChaosMod.fireworkParty(level, at, 4);
	}

	private static void bonus(ServerLevel level, ServerPlayer sp, Vec3 at, String item, int count, String title, String subtitle) {
		ChaosMod.run(level, at, "summon item " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z)
				+ " {Item:{id:\"" + item + "\",count:" + count + "}}");
		ChaosMod.announce(sp, title, subtitle);
		Voice.say(level, at, "afarin", "Предки", "§e", "Афәрин, батыр!");
		Fx.good(sp);
	}

	// ====== Корова: чай с молоком ======

	/** Корова пытается задобрить игрока чаем. Первый удар по корове срабатывает всегда. */
	static void cowTea(ServerLevel level, ServerPlayer sp, Entity cow) {
		if (!ChaosMod.offCooldown(UUID.nameUUIDFromBytes(("tea" + cow.getStringUUID()).getBytes()), 20 * 30)) {
			return;
		}
		Vec3 pos = cow.position();
		ChaosMod.announce(sp, "КОРОВА ПОДКУПАЕТ ТЕБЯ!", "чай с молоком");
		Voice.say(level, pos, "cow_tea", "Корова", "§f", "Мә, сиңа чәй! Только не бей меня, сука, заебал!", 1);
		Kit.give(sp, Kit.tea(), 1);
		Fx.particles(level, pos.add(0, 1.2, 0), "minecraft:heart", 0.5, 0.1, 8);
		Fx.particles(level, pos.add(0, 1.8, 0), "minecraft:cloud", 0.3, 0.02, 10);
		Fx.sound(level, pos, "minecraft:entity.cow.ambient", 2, 0.7);
	}

	// ====== Зомби: пляшет ======

	private static void zombieDance(ServerLevel level, ServerPlayer sp, Mob zombie) {
		String zu = zombie.getStringUUID();
		Vec3 pos = zombie.position();
		ChaosMod.announce(sp, "ЗОМБИ-САБАНТУЙ!", "он пустился в пляс");
		Voice.say(level, pos, "sabantuy", "Зомби", "§2", "Сабантуй башлана!", 0.8);
		ChaosMod.run(level, pos, "data merge entity " + zu + " {NoAI:1b}");
		for (int t = 0; t < 120; t += 3) {
			final int tick = t;
			ChaosMod.later(t, () -> {
				if (!zombie.isAlive()) {
					return;
				}
				ChaosMod.run(level, Vec3.ZERO, "execute as " + zu + " at @s run tp @s ~ ~" + (tick % 6 == 0 ? "0.35" : "-0.35") + " ~ ~45 0");
				if (tick % 12 == 0) {
					Fx.particles(level, zombie.position().add(0, 2.2, 0), "minecraft:note", 0.4, 0.5, 3);
					Fx.sound(level, zombie.position(), "minecraft:block.note_block.banjo", 1.5, 0.6 + (tick % 24) / 24.0);
				}
			});
		}
		ChaosMod.later(124, () -> {
			if (!zombie.isAlive()) {
				return;
			}
			ChaosMod.run(level, zombie.position(), "data merge entity " + zu + " {NoAI:0b}");
			Voice.say(level, zombie.position(), "pig_calm", "Зомби", "§2", "Уф, ардым...", 0.75);
		});
	}

	// ====== Скелет: рассыпается и собирается за спиной ======

	private static void skeletonShatter(ServerLevel level, ServerPlayer sp, Mob sk) {
		String su = sk.getStringUUID();
		Vec3 pos = sk.position();
		ChaosMod.announce(sp, "СКЕЛЕТ РАССЫПАЛСЯ!", "но он соберётся заново");
		ChaosMod.run(level, pos, "effect give " + su + " invisibility 5 0 true");
		ChaosMod.run(level, pos, "data merge entity " + su + " {NoAI:1b,Silent:1b}");
		Fx.particles(level, pos.add(0, 1, 0), "minecraft:poof", 0.5, 0.1, 30);
		Fx.sound(level, pos, "minecraft:entity.skeleton.death", 2, 0.8);
		for (int i = 0; i < 5; i++) {
			Vec3 b = pos.add(ThreadLocalRandom.current().nextDouble(-1, 1), 1, ThreadLocalRandom.current().nextDouble(-1, 1));
			ChaosMod.run(level, b, "summon item " + ChaosMod.n(b.x) + " " + ChaosMod.n(b.y) + " " + ChaosMod.n(b.z)
					+ " {Item:{id:\"minecraft:bone\",count:1},PickupDelay:20}");
		}
		ChaosMod.later(80, () -> {
			if (!sk.isAlive() || !sp.isAlive() || sp.level() != level) {
				ChaosMod.run(level, Vec3.ZERO, "effect clear " + su + " invisibility");
				ChaosMod.run(level, Vec3.ZERO, "data merge entity " + su + " {NoAI:0b,Silent:0b}");
				return;
			}
			Vec3 look = sp.getLookAngle();
			double len = Math.max(0.01, Math.sqrt(look.x * look.x + look.z * look.z));
			Vec3 behind = sp.position().add(-look.x / len * 4, 0, -look.z / len * 4);
			ChaosMod.run(level, behind, "tp " + su + " " + ChaosMod.n(behind.x) + " " + ChaosMod.n(behind.y) + " " + ChaosMod.n(behind.z));
			ChaosMod.run(level, behind, "effect clear " + su + " invisibility");
			ChaosMod.run(level, behind, "data merge entity " + su + " {NoAI:0b,Silent:0b}");
			Fx.particles(level, behind.add(0, 1, 0), "minecraft:poof", 0.4, 0.1, 25);
			Fx.sound(level, behind, "minecraft:entity.skeleton.ambient", 2, 0.6);
			Voice.swear(level, behind, "Скелет", "§7", 0.9);
		});
	}

	// ====== Ифрит ======

	private static void blazeTaunt(ServerLevel level, ServerPlayer sp, Mob blaze) {
		Vec3 pos = blaze.position();
		ChaosMod.announce(sp, "ИФРИТ ОБИДЕЛСЯ!", "убей его — получишь стержни");
		Voice.swear(level, pos, "Ифрит", "§6", 0.8);
		Fx.particles(level, pos.add(0, 1, 0), "minecraft:flame", 0.6, 0.1, 40);
		Fx.sound(level, pos, "minecraft:entity.blaze.shoot", 2, 0.6);
		ChaosMod.run(level, pos, "effect give " + sp.getStringUUID() + " fire_resistance 20 0 true");
	}

	// ====== Пиглин ======

	private static void piglinGold(ServerLevel level, ServerPlayer sp, Mob piglin) {
		Vec3 pos = piglin.position();
		ChaosMod.announce(sp, "ХӘЛӘЛ АКЧА!", "пиглин откупился золотом");
		Voice.say(level, pos, "halal", "Пиглин", "§e", "Хәләл акча! Только не бей.", 1.1);
		for (int i = 0; i < 6; i++) {
			Vec3 g = pos.add(ThreadLocalRandom.current().nextDouble(-1, 1), 1.5, ThreadLocalRandom.current().nextDouble(-1, 1));
			ChaosMod.run(level, g, "summon item " + ChaosMod.n(g.x) + " " + ChaosMod.n(g.y) + " " + ChaosMod.n(g.z)
					+ " {Item:{id:\"minecraft:gold_ingot\",count:1},PickupDelay:10}");
		}
		Fx.particles(level, pos.add(0, 1.5, 0), "minecraft:happy_villager", 0.6, 0.1, 20);
	}

	// ====== Эндермен: меняется местами ======

	private static void endermanSwap(ServerLevel level, ServerPlayer sp, Mob enderman) {
		Vec3 pp = sp.position();
		Vec3 ep = enderman.position();
		ChaosMod.announce(sp, "ВЫ ПОМЕНЯЛИСЬ МЕСТАМИ!", "эндермен пошутил");
		Voice.swear(level, ep, "Эндермен", "§5", 0.7);
		ChaosMod.run(level, pp, "tp " + sp.getStringUUID() + " " + ChaosMod.n(ep.x) + " " + ChaosMod.n(ep.y) + " " + ChaosMod.n(ep.z));
		ChaosMod.run(level, ep, "tp " + enderman.getStringUUID() + " " + ChaosMod.n(pp.x) + " " + ChaosMod.n(pp.y) + " " + ChaosMod.n(pp.z));
		Fx.particles(level, pp.add(0, 1, 0), "minecraft:portal", 0.6, 0.8, 60);
		Fx.particles(level, ep.add(0, 1, 0), "minecraft:portal", 0.6, 0.8, 60);
		Fx.sound(level, pp, "minecraft:entity.enderman.teleport", 2, 0.8);
		Fx.sound(level, ep, "minecraft:entity.enderman.teleport", 2, 1.2);
	}
}
