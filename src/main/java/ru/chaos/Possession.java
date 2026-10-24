package ru.chaos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.mojang.brigadier.arguments.StringArgumentType;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Вселение в мобов. Игрок учит «души» мобов, которых убивает, а потом за несколько уровней опыта
 * на время становится таким мобом: невидимый игрок получает размер, скорость, прыжок, полёт или плавание, силу удара
 * и запас здоровья моба, а вместо него все видят настоящую копию моба, которая повторяет каждое его движение.
 * Урон идёт в здоровье моба; когда оно кончается, моб гибнет, а игрок остаётся обычным и невредимым.
 * У каждого моба своя способность (правая кнопка мыши или /ab). Выход: /out или трижды быстро нажать Shift.
 */
final class Possession {

	/** Способность моба: название, пауза в тиках и действие. */
	record Ability(String name, int cooldown, java.util.function.BiConsumer<ServerPlayer, ServerLevel> run) {}

	/** Характеристики образа. Всё считается из настоящих характеристик моба (кроме особых случаев). */
	record Form(String id, String name, EntityType<?> type, double scale, double speed, double jump, boolean fly,
			boolean swim, double hp, double attack, Ability ability) {}

	private static final class State {
		final Form form;
		final long startedAt;
		final UUID clone = UUID.randomUUID();
		final boolean oldMayFly;
		final boolean oldFlying;
		double hp;
		long lastAbility = -1000000;
		boolean shiftWas;
		final List<Long> taps = new ArrayList<>();
		long lastHint;

		State(Form form, long startedAt, boolean oldMayFly, boolean oldFlying) {
			this.form = form;
			this.startedAt = startedAt;
			this.oldMayFly = oldMayFly;
			this.oldFlying = oldFlying;
			this.hp = form.hp();
		}
	}

	private static final String SOUL = "chaos_soul_";
	private static final String MORPH_TAG = "chaos_morph";

	private static final Map<UUID, State> ACTIVE = new HashMap<>();
	private static final Map<UUID, Long> COOLDOWN_UNTIL = new HashMap<>();

	private static final Set<String> FLYERS = Set.of("bat", "blaze", "ghast", "phantom", "vex", "allay", "bee", "parrot",
			"ender_dragon", "wither", "happy_ghast");
	private static final Set<String> SWIMMERS = Set.of("squid", "glow_squid", "dolphin", "cod", "salmon", "pufferfish",
			"tropical_fish", "guardian", "elder_guardian", "axolotl");
	private static final Set<String> BURNS_IN_SUN = Set.of("zombie", "skeleton", "drowned", "zombie_villager");
	private static final Set<String> FIRE_PROOF = Set.of("blaze", "ghast", "magma_cube", "strider", "wither_skeleton",
			"zombified_piglin", "piglin", "hoglin", "wither");

	private static final Map<String, Ability> ABILITIES = new HashMap<>();
	private static final Map<String, String> NAMES = new HashMap<>();
	private static final Map<String, Double> SPEED = new HashMap<>();
	private static final Map<String, Double> JUMP = new HashMap<>();

	private Possession() {}

	// ====== Таблицы особенностей ======

	static {
		String[][] names = {
				{"zombie", "Зомби"}, {"husk", "Кролик-зомби (хаск)"}, {"drowned", "Утопленник"}, {"skeleton", "Скелет"},
				{"stray", "Зимогор"}, {"bogged", "Болотник"}, {"creeper", "Крипер"}, {"spider", "Паук"},
				{"cave_spider", "Пещерный паук"}, {"enderman", "Эндермен"}, {"blaze", "Ифрит"}, {"ghast", "Гаст"},
				{"bat", "Летучая мышь"}, {"chicken", "Курица"}, {"cow", "Корова"}, {"mooshroom", "Грибная корова"},
				{"pig", "Свинья"}, {"sheep", "Овца"}, {"wolf", "Волк"}, {"horse", "Лошадь"}, {"rabbit", "Кролик"},
				{"villager", "Житель"}, {"witch", "Ведьма"}, {"iron_golem", "Железный голем"}, {"snow_golem", "Снеговик"},
				{"phantom", "Фантом"}, {"squid", "Кальмар"}, {"glow_squid", "Светящийся кальмар"}, {"guardian", "Страж"},
				{"elder_guardian", "Древний страж"}, {"slime", "Слизень"}, {"magma_cube", "Лавовый куб"},
				{"evoker", "Заклинатель"}, {"pillager", "Разбойник"}, {"ravager", "Разоритель"}, {"ender_dragon", "Эндер-дракон"},
				{"wither", "Иссушитель"}, {"wither_skeleton", "Скелет-иссушитель"}, {"breeze", "Вихрь"},
				{"dolphin", "Дельфин"}, {"goat", "Козёл"}, {"fox", "Лиса"}, {"cat", "Кошка"}, {"piglin", "Пиглин"},
				{"hoglin", "Хоглин"}, {"strider", "Лавоход"}, {"turtle", "Черепаха"}, {"parrot", "Попугай"},
				{"allay", "Тихоня"}, {"bee", "Пчела"}, {"vex", "Досадник"}, {"silverfish", "Чешуйница"}, {"endermite", "Эндермит"}
		};
		for (String[] n : names) {
			NAMES.put(n[0], n[1]);
		}
		SPEED.put("enderman", 1.3);
		SPEED.put("spider", 1.3);
		SPEED.put("cave_spider", 1.2);
		SPEED.put("wolf", 1.4);
		SPEED.put("horse", 2.2);
		SPEED.put("rabbit", 1.3);
		SPEED.put("cat", 1.3);
		SPEED.put("fox", 1.4);
		SPEED.put("chicken", 0.9);
		SPEED.put("cow", 0.8);
		SPEED.put("iron_golem", 0.85);
		SPEED.put("ravager", 1.2);
		SPEED.put("turtle", 0.5);
		SPEED.put("dolphin", 1.5);
		SPEED.put("phantom", 1.8);
		SPEED.put("ender_dragon", 3.0);
		SPEED.put("wither", 1.5);
		SPEED.put("bat", 1.0);
		JUMP.put("rabbit", 1.6);
		JUMP.put("horse", 1.5);
		JUMP.put("slime", 1.5);
		JUMP.put("magma_cube", 1.5);
		JUMP.put("goat", 1.8);
		JUMP.put("spider", 1.3);
		JUMP.put("cat", 1.3);
		JUMP.put("fox", 1.3);

		ABILITIES.put("zombie", new Ability("Гнилой рёв", 400, Possession::roar));
		ABILITIES.put("husk", ABILITIES.get("zombie"));
		ABILITIES.put("drowned", ABILITIES.get("zombie"));
		ABILITIES.put("zombie_villager", ABILITIES.get("zombie"));
		ABILITIES.put("skeleton", new Ability("Выстрел из лука", 20, (p, l) -> shoot(p, l, "arrow", 2.6, "{damage:2.5d,pickup:0b}")));
		ABILITIES.put("stray", ABILITIES.get("skeleton"));
		ABILITIES.put("bogged", ABILITIES.get("skeleton"));
		ABILITIES.put("pillager", ABILITIES.get("skeleton"));
		ABILITIES.put("creeper", new Ability("Взрыв", 20, Possession::explode));
		ABILITIES.put("spider", new Ability("Паутина", 100, Possession::web));
		ABILITIES.put("cave_spider", ABILITIES.get("spider"));
		ABILITIES.put("enderman", new Ability("Телепорт", 60, Possession::blink));
		ABILITIES.put("blaze", new Ability("Огненный шарик", 14, (p, l) -> shoot(p, l, "small_fireball", 1.2, "{}")));
		ABILITIES.put("ghast", new Ability("Огненный шар", 50, (p, l) -> shoot(p, l, "fireball", 1.0, "{ExplosionPower:1b}")));
		ABILITIES.put("snow_golem", new Ability("Снежок", 6, (p, l) -> shoot(p, l, "snowball", 1.8, "{}")));
		ABILITIES.put("witch", new Ability("Зелье урона", 60, Possession::potion));
		ABILITIES.put("iron_golem", new Ability("Бросок", 100, Possession::toss));
		ABILITIES.put("villager", new Ability("Сделка", 1200, (p, l) -> {
			Kit.give(p, "minecraft:emerald", 1);
			Kit.give(p, "minecraft:bread", 2);
			Voice.say(l, p.position(), "halal", "Житель", "§a", "Хммм... Хәләл сделка!", 1.0);
		}));
		ABILITIES.put("chicken", new Ability("Снести яйцо", 100, (p, l) -> {
			Kit.give(p, "minecraft:egg", 2);
			Fx.sound(l, p.position(), "minecraft:entity.chicken.egg", 2, 1.0);
			Voice.say(l, p.position(), "salam", "Курица", "§e", "Куд-кудах! Сәлам туганнарга!", 1.4);
		}));
		ABILITIES.put("cow", new Ability("Молоко", 600, (p, l) -> {
			Kit.give(p, "minecraft:milk_bucket", 1);
			Fx.sound(l, p.position(), "minecraft:entity.cow.milk", 2, 1.0);
		}));
		ABILITIES.put("mooshroom", new Ability("Грибной суп", 600, (p, l) -> Kit.give(p, "minecraft:mushroom_stew", 1)));
		ABILITIES.put("pig", new Ability("Нашёл трюфель", 200, (p, l) -> {
			String[] loot = {"minecraft:carrot", "minecraft:potato", "minecraft:beetroot", "minecraft:apple"};
			Kit.give(p, loot[ThreadLocalRandom.current().nextInt(loot.length)], 2);
			Fx.sound(l, p.position(), "minecraft:entity.pig.ambient", 2, 1.2);
		}));
		ABILITIES.put("sheep", new Ability("Шерсть", 400, (p, l) -> {
			String[] c = {"white", "red", "blue", "green", "yellow", "purple", "orange", "pink"};
			Kit.give(p, "minecraft:" + c[ThreadLocalRandom.current().nextInt(c.length)] + "_wool", 3);
		}));
		ABILITIES.put("wolf", new Ability("Вой", 600, (p, l) -> {
			String who = p.getStringUUID();
			ChaosMod.run(l, p.position(), "effect give " + who + " strength 15 0 true");
			ChaosMod.run(l, p.position(), "effect give " + who + " speed 15 1 true");
			Fx.sound(l, p.position(), "minecraft:entity.wolf.howl", 3, 1.0);
		}));
		ABILITIES.put("bat", new Ability("Эхолокация", 300, (p, l) -> {
			int n = 0;
			for (LivingEntity e : l.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(24), e -> e != p && e.isAlive())) {
				ChaosMod.run(l, e.position(), "effect give " + e.getStringUUID() + " glowing 10 0 true");
				n++;
			}
			ChaosMod.hint(p, "§bЭхолокация: найдено существ " + n);
			Fx.sound(l, p.position(), "minecraft:entity.bat.takeoff", 2, 1.4);
		}));
		ABILITIES.put("phantom", new Ability("Пике", 50, (p, l) -> dash(p, 2.2, -0.2)));
		ABILITIES.put("squid", new Ability("Чернила", 200, (p, l) -> {
			for (LivingEntity e : l.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(6), e -> e != p && e.isAlive())) {
				ChaosMod.run(l, e.position(), "effect give " + e.getStringUUID() + " blindness 6 0 true");
			}
			Fx.particles(l, p.position().add(0, 1, 0), "minecraft:squid_ink", 1.2, 0.1, 40);
			Fx.sound(l, p.position(), "minecraft:entity.squid.squirt", 2, 1.0);
		}));
		ABILITIES.put("glow_squid", ABILITIES.get("squid"));
		ABILITIES.put("guardian", new Ability("Лазер", 60, Possession::laser));
		ABILITIES.put("elder_guardian", ABILITIES.get("guardian"));
		ABILITIES.put("slime", new Ability("Огромный прыжок", 30, (p, l) -> dash(p, 0.9, 1.0)));
		ABILITIES.put("magma_cube", ABILITIES.get("slime"));
		ABILITIES.put("evoker", new Ability("Клыки", 120, Possession::fangs));
		ABILITIES.put("ravager", new Ability("Таран", 100, (p, l) -> ram(p, l, 8)));
		ABILITIES.put("hoglin", new Ability("Таран", 100, (p, l) -> ram(p, l, 6)));
		ABILITIES.put("goat", new Ability("Таран", 80, (p, l) -> ram(p, l, 5)));
		ABILITIES.put("ender_dragon", new Ability("Драконье дыхание", 40, (p, l) -> shoot(p, l, "dragon_fireball", 1.0, "{}")));
		ABILITIES.put("wither", new Ability("Череп иссушителя", 20, (p, l) -> shoot(p, l, "wither_skull", 1.2, "{}")));
		ABILITIES.put("breeze", new Ability("Вихрь", 60, (p, l) -> shoot(p, l, "wind_charge", 1.5, "{}")));
	}

	private static final Ability DEFAULT_ABILITY = new Ability("Рывок", 60, (p, l) -> dash(p, 1.4, 0.2));

	// ====== Способности ======

	private static Vec3 look(ServerPlayer p) {
		return p.getLookAngle().normalize();
	}

	/** Толкнуть игрока вперёд (и вверх). */
	private static void dash(ServerPlayer p, double power, double up) {
		Vec3 d = look(p);
		p.setDeltaMovement(d.x * power, d.y * power * 0.5 + up, d.z * power);
		p.connection.send(new ClientboundSetEntityMotionPacket(p));
		Fx.sound((ServerLevel) p.level(), p.position(), "minecraft:entity.phantom.swoop", 1.5, 1.2);
	}

	/** Выпустить снаряд из глаз по направлению взгляда. */
	private static void shoot(ServerPlayer p, ServerLevel l, String entity, double speed, String extra) {
		Vec3 d = look(p);
		Vec3 at = p.getEyePosition().add(d.scale(1.2));
		String nbt = "{Motion:[" + ChaosMod.n(d.x * speed) + "d," + ChaosMod.n(d.y * speed) + "d," + ChaosMod.n(d.z * speed) + "d],"
				+ "Owner:" + ChaosMod.uuidNbt(p.getUUID()) + (extra.length() > 2 ? "," + extra.substring(1, extra.length() - 1) : "") + "}";
		ChaosMod.run(l, at, "summon " + entity + " " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z) + " " + nbt);
		Fx.sound(l, p.position(), "minecraft:entity.arrow.shoot", 1.2, 1.0);
	}

	private static void roar(ServerPlayer p, ServerLevel l) {
		for (LivingEntity e : l.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(10), e -> e != p && e.isAlive())) {
			String u = e.getStringUUID();
			ChaosMod.run(l, e.position(), "effect give " + u + " weakness 6 1 true");
			ChaosMod.run(l, e.position(), "effect give " + u + " slowness 6 1 true");
		}
		ChaosMod.run(l, p.position(), "effect give " + p.getStringUUID() + " speed 8 1 true");
		Voice.swear(l, p.position(), "Зомби", "§2", 0.7);
		Fx.particles(l, p.position().add(0, 1, 0), "minecraft:large_smoke", 1.5, 0.05, 40);
	}

	private static void explode(ServerPlayer p, ServerLevel l) {
		Voice.say(l, p.position(), "kutak", "Крипер", "§a", "Кутак калганнарга!", 1.2);
		Fx.sound(l, p.position(), "minecraft:entity.creeper.primed", 2, 1.0);
		Vec3 at = p.position();
		ChaosMod.later(24, () -> {
			if (ACTIVE.containsKey(p.getUUID())) {
				ChaosMod.run(l, p.position(), "summon tnt " + ChaosMod.n(p.getX()) + " " + ChaosMod.n(p.getY()) + " " + ChaosMod.n(p.getZ()) + " {fuse:1s}");
				State s = ACTIVE.get(p.getUUID());
				s.hp = 0;
			}
		});
		Fx.particles(l, at.add(0, 1, 0), "minecraft:smoke", 0.5, 0.05, 20);
	}

	private static void web(ServerPlayer p, ServerLevel l) {
		Vec3 end = p.getEyePosition().add(look(p).scale(4));
		net.minecraft.core.BlockPos bp = net.minecraft.core.BlockPos.containing(end);
		ChaosMod.run(l, end, "setblock " + bp.getX() + " " + bp.getY() + " " + bp.getZ() + " minecraft:cobweb keep");
		ChaosMod.later(160, () -> ChaosMod.run(l, end, "fill " + bp.getX() + " " + bp.getY() + " " + bp.getZ() + " " + bp.getX() + " "
				+ bp.getY() + " " + bp.getZ() + " minecraft:air replace minecraft:cobweb"));
		Fx.sound(l, p.position(), "minecraft:entity.spider.ambient", 2, 1.2);
	}

	private static void blink(ServerPlayer p, ServerLevel l) {
		HitResult hit = p.pick(32, 0f, false);
		if (hit.getType() != HitResult.Type.BLOCK) {
			ChaosMod.hint(p, "§5Не на что телепортироваться: смотри на блок");
			return;
		}
		BlockHitResult bh = (BlockHitResult) hit;
		Vec3 dest = Vec3.atBottomCenterOf(bh.getBlockPos().relative(bh.getDirection()));
		Fx.particles(l, p.position().add(0, 1, 0), "minecraft:portal", 0.5, 0.8, 60);
		ChaosMod.run(l, p.position(), "tp " + p.getStringUUID() + " " + ChaosMod.n(dest.x) + " " + ChaosMod.n(dest.y) + " " + ChaosMod.n(dest.z));
		Fx.particles(l, dest.add(0, 1, 0), "minecraft:portal", 0.5, 0.8, 60);
		Fx.sound(l, dest, "minecraft:entity.enderman.teleport", 2, 1.0);
	}

	private static void potion(ServerPlayer p, ServerLevel l) {
		Vec3 d = look(p);
		Vec3 at = p.getEyePosition().add(d.scale(1.0));
		ChaosMod.run(l, at, "summon splash_potion " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z)
				+ " {Motion:[" + ChaosMod.n(d.x * 0.9) + "d," + ChaosMod.n(d.y * 0.9 + 0.2) + "d," + ChaosMod.n(d.z * 0.9) + "d],"
				+ "Owner:" + ChaosMod.uuidNbt(p.getUUID()) + ",Item:{id:\"minecraft:splash_potion\",count:1,components:"
				+ "{\"minecraft:potion_contents\":{potion:\"minecraft:harming\"}}}}");
		Fx.sound(l, p.position(), "minecraft:entity.witch.throw", 2, 1.0);
	}

	private static LivingEntity target(ServerPlayer p, ServerLevel l, double range) {
		Vec3 eye = p.getEyePosition();
		Vec3 end = eye.add(look(p).scale(range));
		AABB box = p.getBoundingBox().expandTowards(look(p).scale(range)).inflate(1.0);
		LivingEntity best = null;
		double bestDist = Double.MAX_VALUE;
		for (LivingEntity e : l.getEntitiesOfClass(LivingEntity.class, box, e -> e != p && e.isAlive() && !e.getStringUUID().equals(cloneOf(p)))) {
			Optional<Vec3> hit = e.getBoundingBox().inflate(0.3).clip(eye, end);
			if (hit.isPresent()) {
				double dist = hit.get().distanceToSqr(eye);
				if (dist < bestDist) {
					bestDist = dist;
					best = e;
				}
			}
		}
		return best;
	}

	private static String cloneOf(ServerPlayer p) {
		State s = ACTIVE.get(p.getUUID());
		return s == null ? "" : s.clone.toString();
	}

	private static void toss(ServerPlayer p, ServerLevel l) {
		LivingEntity t = target(p, l, 5);
		if (t == null) {
			ChaosMod.hint(p, "§7Некого бросать: подойди ближе и смотри на цель");
			return;
		}
		ChaosMod.run(l, t.position(), "effect give " + t.getStringUUID() + " levitation 1 14 true");
		Fx.sound(l, t.position(), "minecraft:entity.iron_golem.attack", 2, 0.8);
	}

	private static void laser(ServerPlayer p, ServerLevel l) {
		LivingEntity t = target(p, l, 16);
		if (t == null) {
			ChaosMod.hint(p, "§7Лазеру нужна цель");
			return;
		}
		ChaosMod.run(l, t.position(), "damage " + t.getStringUUID() + " 6 minecraft:magic");
		Vec3 from = p.getEyePosition();
		Vec3 to = t.position().add(0, t.getBbHeight() / 2, 0);
		for (int i = 1; i <= 12; i++) {
			Vec3 pt = from.add(to.subtract(from).scale(i / 12.0));
			Fx.particles(l, pt, "minecraft:end_rod", 0.02, 0, 1);
		}
		Fx.sound(l, p.position(), "minecraft:entity.guardian.attack", 2, 1.0);
	}

	private static void fangs(ServerPlayer p, ServerLevel l) {
		Vec3 d = look(p);
		Vec3 flat = new Vec3(d.x, 0, d.z).normalize();
		for (int i = 1; i <= 8; i++) {
			Vec3 at = p.position().add(flat.scale(i * 1.4));
			ChaosMod.run(l, at, "summon evoker_fangs " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y) + " " + ChaosMod.n(at.z) + " {Warmup:" + (i * 2) + "}");
		}
	}

	private static void ram(ServerPlayer p, ServerLevel l, double damage) {
		dash(p, 1.8, 0.1);
		ChaosMod.later(6, () -> {
			for (LivingEntity e : l.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(3.0), e -> e != p && e.isAlive())) {
				ChaosMod.run(l, e.position(), "damage " + e.getStringUUID() + " " + damage + " minecraft:mob_attack");
			}
			Fx.sound(l, p.position(), "minecraft:entity.ravager.attack", 2, 1.0);
		});
	}

	// ====== Построение образа ======

	static String idOf(EntityType<?> t) {
		return BuiltInRegistries.ENTITY_TYPE.getKey(t).getPath();
	}

	static EntityType<?> typeOf(String id) {
		for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) {
			if (idOf(t).equals(id)) {
				return t;
			}
		}
		return null;
	}

	/** Образ из типа моба: берёт настоящие характеристики (здоровье, скорость, урон, размер). */
	@SuppressWarnings("unchecked")
	static Form formOf(EntityType<?> type) {
		String id = idOf(type);
		double height = type.getDimensions().height();
		double scale = Math.max(0.3, Math.min(6.0, height / 1.8));
		double hp = 20;
		double attack = 2;
		double speed = 1.0;
		try {
			AttributeSupplier sup = DefaultAttributes.getSupplier((EntityType<? extends LivingEntity>) type);
			if (sup.hasAttribute(Attributes.MAX_HEALTH)) {
				hp = sup.getValue(Attributes.MAX_HEALTH);
			}
			if (sup.hasAttribute(Attributes.ATTACK_DAMAGE)) {
				attack = sup.getValue(Attributes.ATTACK_DAMAGE);
			}
			if (sup.hasAttribute(Attributes.MOVEMENT_SPEED)) {
				speed = Math.max(0.5, Math.min(2.0, sup.getValue(Attributes.MOVEMENT_SPEED) / 0.23));
			}
		} catch (Exception ignored) {
			// у типа нет набора характеристик: берём значения по умолчанию
		}
		if (SPEED.containsKey(id)) {
			speed = SPEED.get(id);
		}
		if (id.equals("ender_dragon")) {
			attack = 12;
			scale = 3.5;
		}
		if (id.equals("wither")) {
			attack = 8;
			scale = 1.8;
		}
		hp = Math.min(hp, 100);
		String name = NAMES.getOrDefault(id, type.getDescription().getString());
		return new Form(id, name, type, scale, speed, JUMP.getOrDefault(id, 1.0), FLYERS.contains(id), SWIMMERS.contains(id),
				hp, attack, ABILITIES.getOrDefault(id, DEFAULT_ABILITY));
	}

	// ====== Вход и выход ======

	private static void setBase(ServerPlayer p, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attr, double v) {
		AttributeInstance inst = p.getAttribute(attr);
		if (inst != null) {
			inst.setBaseValue(v);
		}
	}

	/** Вернуть обычные характеристики игрока (значения ванильные). */
	private static void resetAttributes(ServerPlayer p) {
		setBase(p, Attributes.SCALE, 1.0);
		setBase(p, Attributes.MOVEMENT_SPEED, 0.1);
		setBase(p, Attributes.JUMP_STRENGTH, 0.42);
		setBase(p, Attributes.STEP_HEIGHT, 0.6);
		setBase(p, Attributes.SAFE_FALL_DISTANCE, 3.0);
		setBase(p, Attributes.ATTACK_DAMAGE, 1.0);
	}

	static boolean isPossessed(ServerPlayer p) {
		return ACTIVE.containsKey(p.getUUID());
	}

	static boolean knows(ServerPlayer p, String id) {
		return p.entityTags().contains(SOUL + id);
	}

	static List<String> souls(ServerPlayer p) {
		List<String> out = new ArrayList<>();
		for (String t : p.entityTags()) {
			if (t.startsWith(SOUL)) {
				out.add(t.substring(SOUL.length()));
			}
		}
		return out;
	}

	/** Вселиться в образ. consumed: настоящий моб, душа которого переселяется (он исчезает), или null. */
	static boolean enter(ServerPlayer p, Form f, Entity consumed) {
		ServerLevel level = (ServerLevel) p.level();
		if (isPossessed(p)) {
			ChaosMod.hint(p, "§cТы уже в чужом теле: /out");
			return false;
		}
		if (p.isCreative() || p.isSpectator()) {
			ChaosMod.hint(p, "§cВселяться можно только в выживании");
			return false;
		}
		long wait = COOLDOWN_UNTIL.getOrDefault(p.getUUID(), 0L) - ChaosMod.now;
		if (wait > 0) {
			ChaosMod.hint(p, "§cДуша ещё отдыхает: " + (wait / 20 + 1) + " с");
			return false;
		}
		if (p.experienceLevel < Config.possessMinLevel || p.experienceLevel < Config.possessCostLevels) {
			ChaosMod.hint(p, "§cНужно не меньше " + Math.max(Config.possessMinLevel, Config.possessCostLevels) + " уровней опыта");
			return false;
		}
		p.giveExperienceLevels(-Config.possessCostLevels);

		State st = new State(f, ChaosMod.now, p.getAbilities().mayfly, p.getAbilities().flying);
		ACTIVE.put(p.getUUID(), st);
		p.addTag(MORPH_TAG);

		setBase(p, Attributes.SCALE, f.scale());
		setBase(p, Attributes.MOVEMENT_SPEED, 0.1 * f.speed());
		setBase(p, Attributes.JUMP_STRENGTH, 0.42 * f.jump());
		setBase(p, Attributes.ATTACK_DAMAGE, f.attack());
		setBase(p, Attributes.STEP_HEIGHT, Math.max(0.6, f.scale() * 0.5));
		setBase(p, Attributes.SAFE_FALL_DISTANCE, 3.0 + f.scale() * 3);

		if (f.fly()) {
			p.getAbilities().mayfly = true;
			p.getAbilities().flying = true;
			p.getAbilities().setFlyingSpeed(0.05f * (float) Math.max(0.5, f.speed()));
			p.onUpdateAbilities();
		}
		String who = p.getStringUUID();
		int secs = Config.possessSeconds + 10;
		ChaosMod.run(level, p.position(), "effect give " + who + " invisibility " + secs + " 0 true");
		if (FIRE_PROOF.contains(f.id())) {
			ChaosMod.run(level, p.position(), "effect give " + who + " fire_resistance " + secs + " 0 true");
		}
		if (f.swim()) {
			ChaosMod.run(level, p.position(), "effect give " + who + " water_breathing " + secs + " 0 true");
			ChaosMod.run(level, p.position(), "effect give " + who + " dolphins_grace " + secs + " 0 true");
		}

		// настоящая копия моба, которая повторяет каждое движение игрока
		Vec3 at = p.position();
		ChaosMod.run(level, at, "summon " + BuiltInRegistries.ENTITY_TYPE.getKey(f.type()) + " " + ChaosMod.n(at.x) + " " + ChaosMod.n(at.y)
				+ " " + ChaosMod.n(at.z) + " {UUID:" + ChaosMod.uuidNbt(st.clone) + ",NoAI:1b,Silent:1b,Invulnerable:1b,PersistenceRequired:1b,"
				+ "NoGravity:1b,Tags:[\"chaos_costume\"]}");
		if (consumed != null) {
			Fx.particles(level, consumed.position().add(0, 1, 0), "minecraft:soul", 0.5, 0.1, 25);
			consumed.discard();
		}
		Fx.particles(level, at.add(0, 1, 0), "minecraft:soul_fire_flame", 0.6, 0.05, 40);
		Fx.sound(level, at, "minecraft:particle.soul_escape", 3, 0.8);
		ChaosMod.announce(p, "ТЫ — " + f.name().toUpperCase(), "способность: " + f.ability().name() + " (ПКМ), выход: /out или 3×Shift");
		p.sendSystemMessage(Component.literal("§d[Вселение] §fТы теперь §e" + f.name() + "§f. Здоровье моба: §c" + (int) f.hp()
				+ "§f. §7ПКМ или /ab — " + f.ability().name() + ". Выйти: /out или трижды быстро Shift. Время: " + Config.possessSeconds + " с."));
		return true;
	}

	/** Выйти из тела: вернуть обычные характеристики, убрать копию. */
	static void exit(ServerPlayer p, String reason, boolean hurtFlash) {
		State st = ACTIVE.remove(p.getUUID());
		ServerLevel level = (ServerLevel) p.level();
		resetAttributes(p);
		p.removeTag(MORPH_TAG);
		String who = p.getStringUUID();
		ChaosMod.run(level, p.position(), "effect clear " + who + " invisibility");
		ChaosMod.run(level, p.position(), "effect clear " + who + " water_breathing");
		ChaosMod.run(level, p.position(), "effect clear " + who + " dolphins_grace");
		ChaosMod.run(level, p.position(), "effect clear " + who + " fire_resistance");
		ChaosMod.run(level, p.position(), "effect clear " + who + " slow_falling");
		if (st != null) {
			p.getAbilities().mayfly = st.oldMayFly;
			p.getAbilities().flying = st.oldFlying;
			p.onUpdateAbilities();
			Entity clone = level.getEntity(st.clone);
			if (clone != null) {
				Fx.particles(level, clone.position().add(0, 1, 0), "minecraft:soul", 0.5, 0.1, 25);
				clone.discard();
			}
			COOLDOWN_UNTIL.put(p.getUUID(), ChaosMod.now + 20 * 30L);
		}
		p.clearFire();
		if (hurtFlash) {
			ChaosMod.run(level, p.position(), "effect give " + who + " resistance 4 4 true");
		}
		Fx.sound(level, p.position(), "minecraft:particle.soul_escape", 3, 1.2);
		ChaosMod.announce(p, "ТЫ СНОВА ТЫ", reason);
	}

	private static void leftover(ServerPlayer p) {
		// остались следы от вселения (сервер упал или игрок вышел): возвращаем обычные характеристики
		if (p.entityTags().contains(MORPH_TAG) && !isPossessed(p)) {
			resetAttributes(p);
			p.removeTag(MORPH_TAG);
			if (!p.isCreative() && !p.isSpectator()) {
				p.getAbilities().mayfly = false;
				p.getAbilities().flying = false;
				p.onUpdateAbilities();
			}
			ChaosMod.run((ServerLevel) p.level(), p.position(), "effect clear " + p.getStringUUID() + " invisibility");
		}
	}

	// ====== Подключение к игре ======

	static void register() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			ACTIVE.clear();
			COOLDOWN_UNTIL.clear();
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			for (UUID id : new ArrayList<>(ACTIVE.keySet())) {
				ServerPlayer p = server.getPlayerList().getPlayer(id);
				if (p != null) {
					exit(p, "сервер выключается", false);
				}
			}
		});
		ServerPlayerEvents.JOIN.register(Possession::leftover);
		ServerPlayerEvents.LEAVE.register(p -> {
			if (isPossessed(p)) {
				exit(p, "ты вышел из игры", false);
			}
		});
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
			if (isPossessed(oldPlayer)) {
				ACTIVE.remove(oldPlayer.getUUID());
			}
			resetAttributes(newPlayer);
			newPlayer.removeTag(MORPH_TAG);
		});

		// Урон идёт в здоровье моба; игрок остаётся невредимым
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (!(entity instanceof ServerPlayer p) || !isPossessed(p)) {
				return true;
			}
			if (source.is(DamageTypes.GENERIC_KILL)) {
				return true;
			}
			State s = ACTIVE.get(p.getUUID());
			s.hp -= amount;
			ServerLevel level = (ServerLevel) p.level();
			Fx.sound(level, p.position(), "minecraft:entity.generic.hurt", 1.2, 1.0);
			if (s.hp <= 0) {
				exit(p, "тело " + s.form.name() + " уничтожено", true);
			}
			return false;
		});

		// Души: убитый моб запоминается
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer p && isPossessed(p)) {
				exit(p, "ты погиб", false);
				return;
			}
			if (!(source.getEntity() instanceof ServerPlayer killer) || entity instanceof ServerPlayer) {
				return;
			}
			String id = idOf(entity.getType());
			if (!knows(killer, id)) {
				killer.addTag(SOUL + id);
				String name = NAMES.getOrDefault(id, entity.getType().getDescription().getString());
				killer.sendSystemMessage(Component.literal("§d[Вселение] §fТы запомнил душу: §e" + name
						+ "§f. Войти: смотри на такого моба и /possess, либо /possess " + id));
				Fx.particles((ServerLevel) killer.level(), killer.position().add(0, 1.5, 0), "minecraft:soul", 0.5, 0.1, 15);
			}
		});

		// Способность: правая кнопка мыши
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer sp && isPossessed(sp)) {
				useAbility(sp);
			}
			return InteractionResult.PASS;
		});
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer sp && isPossessed(sp)) {
				useAbility(sp);
			}
			return InteractionResult.PASS;
		});
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer sp && isPossessed(sp)) {
				useAbility(sp);
			}
			return InteractionResult.PASS;
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			try {
				tick(server);
			} catch (Exception e) {
				ChaosMod.LOGGER.warn("[chaosmod] ошибка вселения: {}", e.toString());
			}
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, ctx, env) -> {
			dispatcher.register(Commands.literal("out").executes(c -> {
				ServerPlayer p = c.getSource().getPlayerOrException();
				if (!isPossessed(p)) {
					ChaosMod.hint(p, "§7Ты и так в своём теле");
					return 0;
				}
				exit(p, "ты вышел сам", false);
				return 1;
			}));
			dispatcher.register(Commands.literal("ab").executes(c -> {
				ServerPlayer p = c.getSource().getPlayerOrException();
				if (!isPossessed(p)) {
					ChaosMod.hint(p, "§7Способности есть только у вселённых");
					return 0;
				}
				useAbility(p);
				return 1;
			}));
			dispatcher.register(Commands.literal("possess")
					.executes(c -> {
						ServerPlayer p = c.getSource().getPlayerOrException();
						ServerLevel level = (ServerLevel) p.level();
						LivingEntity t = target(p, level, 12);
						if (t == null) {
							ChaosMod.hint(p, "§7Смотри на моба (до 12 блоков) или /possess <имя>. Известные души: /possess souls");
							return 0;
						}
						String id = idOf(t.getType());
						if (!knows(p, id)) {
							ChaosMod.hint(p, "§cТы ещё не знаешь душу этого моба: убей такого");
							return 0;
						}
						boolean boss = t.getType() == EntityType.ENDER_DRAGON || t.getType() == EntityType.WITHER;
						return enter(p, formOf(t.getType()), boss ? null : t) ? 1 : 0;
					})
					.then(Commands.literal("souls").executes(c -> {
						ServerPlayer p = c.getSource().getPlayerOrException();
						List<String> list = souls(p);
						StringBuilder sb = new StringBuilder("§d[Вселение] §fизвестные души (" + list.size() + "): ");
						for (String id : list) {
							sb.append("§e").append(NAMES.getOrDefault(id, id)).append("§7(").append(id).append(") ");
						}
						sb.append("§f| Уровень: ").append(p.experienceLevel).append(", цена ").append(Config.possessCostLevels);
						p.sendSystemMessage(Component.literal(sb.toString()));
						return 1;
					}))
					.then(Commands.literal("unlock").then(Commands.argument("id", StringArgumentType.word()).executes(c -> {
						ServerPlayer p = c.getSource().getPlayerOrException();
						String id = StringArgumentType.getString(c, "id");
						if (id.equals("all")) {
							for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) {
								if (isCandidate(t)) {
									p.addTag(SOUL + idOf(t));
								}
							}
							p.sendSystemMessage(Component.literal("§d[Вселение] §fоткрыты души всех мобов (проверка)"));
							return 1;
						}
						if (typeOf(id) == null) {
							p.sendSystemMessage(Component.literal("§cНет такого моба: " + id));
							return 0;
						}
						p.addTag(SOUL + id);
						p.sendSystemMessage(Component.literal("§d[Вселение] §fдуша открыта: " + id));
						return 1;
					})))
					.then(Commands.argument("id", StringArgumentType.word())
							.suggests((c, b) -> {
								ServerPlayer p = c.getSource().getPlayer();
								if (p != null) {
									for (String id : souls(p)) {
										b.suggest(id);
									}
								}
								return b.buildFuture();
							})
							.executes(c -> {
								ServerPlayer p = c.getSource().getPlayerOrException();
								String id = StringArgumentType.getString(c, "id");
								EntityType<?> t = typeOf(id);
								if (t == null || !isCandidate(t)) {
									ChaosMod.hint(p, "§cТакого моба нет или в него нельзя вселиться");
									return 0;
								}
								if (!knows(p, id)) {
									ChaosMod.hint(p, "§cТы ещё не знаешь эту душу: убей такого моба");
									return 0;
								}
								return enter(p, formOf(t), null) ? 1 : 0;
							})));
		});
	}

	/** В кого вообще можно вселиться: живые мобы (не игрок, не безымянные служебные). */
	static boolean isCandidate(EntityType<?> t) {
		String id = idOf(t);
		if (t == EntityType.PLAYER || t == EntityType.ARMOR_STAND || id.equals("mannequin")) {
			return false;
		}
		try {
			@SuppressWarnings("unchecked")
			EntityType<? extends LivingEntity> lt = (EntityType<? extends LivingEntity>) t;
			return DefaultAttributes.hasSupplier(lt);
		} catch (Exception e) {
			return false;
		}
	}

	private static void useAbility(ServerPlayer p) {
		State s = ACTIVE.get(p.getUUID());
		if (s == null) {
			return;
		}
		Ability ab = s.form.ability();
		long left = s.lastAbility + ab.cooldown() - ChaosMod.now;
		if (left > 0) {
			ChaosMod.hint(p, "§7" + ab.name() + ": ещё " + (left / 20 + 1) + " с");
			return;
		}
		s.lastAbility = ChaosMod.now;
		try {
			ab.run().accept(p, (ServerLevel) p.level());
		} catch (Exception e) {
			ChaosMod.LOGGER.warn("[chaosmod] способность {} не сработала: {}", ab.name(), e.toString());
		}
	}

	// ====== Каждый тик ======

	private static void tick(MinecraftServer server) {
		for (UUID id : new ArrayList<>(ACTIVE.keySet())) {
			ServerPlayer p = server.getPlayerList().getPlayer(id);
			State s = ACTIVE.get(id);
			if (s == null) {
				continue;
			}
			if (p == null || !p.isAlive()) {
				ACTIVE.remove(id);
				continue;
			}
			ServerLevel level = (ServerLevel) p.level();
			long now = ChaosMod.now;

			// время вышло
			if (now - s.startedAt > Config.possessSeconds * 20L) {
				exit(p, "время вселения вышло", false);
				continue;
			}
			// копия повторяет игрока
			ChaosMod.run(level, p.position(), "tp " + s.clone + " " + ChaosMod.n(p.getX()) + " " + ChaosMod.n(p.getY()) + " "
					+ ChaosMod.n(p.getZ()) + " " + ChaosMod.n(p.getYRot()) + " " + ChaosMod.n(p.getXRot()));

			// тройное нажатие Shift = выход
			boolean shift = p.getLastClientInput().shift();
			if (shift && !s.shiftWas) {
				s.taps.add(now);
				s.taps.removeIf(t -> now - t > 24);
				if (s.taps.size() >= 3) {
					exit(p, "ты вышел сам (Shift ×3)", false);
					continue;
				}
			}
			s.shiftWas = shift;

			String f = s.form.id();
			// особенности мобов
			if (s.hp <= 0) {
				exit(p, "тело " + s.form.name() + " уничтожено", true);
				continue;
			}
			if (now % 20 == 0) {
				if (BURNS_IN_SUN.contains(f) && level.isBrightOutside() && !level.isRaining() && level.canSeeSky(p.blockPosition()) && !p.isInWater()) {
					p.setRemainingFireTicks(60);
				}
				if (f.equals("enderman") && (p.isInWater() || (level.isRaining() && level.canSeeSky(p.blockPosition())))) {
					s.hp -= 1;
					Fx.sound(level, p.position(), "minecraft:entity.enderman.hurt", 1.5, 1.0);
				}
				if (s.form.swim() && !p.isInWater()) {
					s.hp -= 1;
					ChaosMod.run(level, p.position(), "effect give " + p.getStringUUID() + " slowness 2 3 true");
				}
				if (f.equals("chicken")) {
					ChaosMod.run(level, p.position(), "effect give " + p.getStringUUID() + " slow_falling 3 0 true");
				}
				if (s.form.fly() && !p.getAbilities().flying && !p.onGround()) {
					p.getAbilities().flying = true;
					p.onUpdateAbilities();
				}
			}
			// пауки лазают по стенам
			if ((f.equals("spider") || f.equals("cave_spider")) && p.horizontalCollision && p.getLastClientInput().forward()) {
				Vec3 dm = p.getDeltaMovement();
				p.setDeltaMovement(dm.x, 0.25, dm.z);
				p.connection.send(new ClientboundSetEntityMotionPacket(p));
			}
			// подсказка над панелью
			if (now - s.lastHint >= 10) {
				s.lastHint = now;
				long cd = Math.max(0, s.lastAbility + s.form.ability().cooldown() - now);
				long left = Math.max(0, Config.possessSeconds - (now - s.startedAt) / 20);
				ChaosMod.hint(p, "§d" + s.form.name() + " §7| §cHP " + (int) Math.ceil(s.hp) + "/" + (int) s.form.hp()
						+ " §7| §e" + s.form.ability().name() + (cd == 0 ? " §aготова" : " §7" + (cd / 20 + 1) + " с")
						+ " §7| §f" + left + " с");
			}
		}
	}

	/** Для автотеста: образы строятся для всех подходящих мобов без ошибок. */
	static int selfCheck() {
		int n = 0;
		Set<String> seen = new HashSet<>();
		for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) {
			if (isCandidate(t)) {
				Form f = formOf(t);
				if (f.scale() > 0 && f.hp() > 0 && f.ability() != null && seen.add(f.id())) {
					n++;
				}
			}
		}
		return n;
	}
}
