package ru.chaos;

import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Край: дракон ругается по-татарски, а после смерти — катсцена «дракон — это птица, птица — это хәләл».
 */
final class Dragon {

	private static final String[][] LINES = {
			{"dragon_salam", "Сәлам туганнарга!"},
			{"dragon_shaitan", "Шайтан алгыры! Кутак калганнарга!"},
			{"dragon_bird", "Я птица. А птица — это халяль!"}
	};

	private Dragon() {}

	static void register() {
		// Вход в Край: встречает дракон
		ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> {
			if (destination.dimension() != Level.END) {
				return;
			}
			ChaosMod.later(40, () -> {
				Fx.title(destination, player.getStringUUID(), Fx.rainbow("КРАЙ", true),
						Fx.colored("Эндер-дракон уже точит зубы...", "light_purple", false), 60);
				Fx.soundTo(player, "minecraft:entity.ender_dragon.growl", 1, 0.8);
			});
			ChaosMod.later(110, () -> Voice.say(destination, player.position(), "dragon_salam", "Эндер-дракон", "§5",
					"Сәлам туганнарга! Кто пришёл ко мне без халяль-сертификата?", 1));
		});

		// Во время боя дракон ругается и роняет «птенцов»
		ServerTickEvents.END_SERVER_TICK.register(Dragon::tick);

		// Смерть дракона: катсцена
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity.getType() == EntityType.ENDER_DRAGON && entity.level() instanceof ServerLevel level) {
				cutscene(level, entity.position());
			}
		});
	}

	private static void tick(MinecraftServer server) {
		if (ChaosMod.now % (20 * 25) != 0) {
			return;
		}
		ServerLevel end = server.getLevel(Level.END);
		if (end == null || end.players().isEmpty()) {
			return;
		}
		for (EnderDragon d : end.getDragons()) {
			if (!d.isAlive()) {
				continue;
			}
			String[] line = LINES[ThreadLocalRandom.current().nextInt(LINES.length)];
			Voice.say(end, d.position(), line[0], "Эндер-дракон", "§5", line[1], 1);
			Fx.particles(end, d.position(), "minecraft:portal", 3, 0.5, 80);
			for (int i = 0; i < 3; i++) {
				Vec3 s = d.position().add(ThreadLocalRandom.current().nextDouble(-3, 3), -2, ThreadLocalRandom.current().nextDouble(-3, 3));
				ChaosMod.run(end, s, "summon chicken " + ChaosMod.n(s.x) + " " + ChaosMod.n(s.y) + " " + ChaosMod.n(s.z)
						+ " {CustomName:\"Птенец дракона\",CustomNameVisible:1b}");
			}
		}
	}

	private static void cutscene(ServerLevel level, Vec3 at) {
		String all = "@a";
		Fx.title(level, all, Fx.rainbow("ДРАКОН ПОВЕРЖЕН!", true), Fx.colored("Майнкрафт пройден, батыр!", "gold", true), 60);
		ChaosMod.later(70, () -> Fx.title(level, all, Fx.colored("ДРАКОН — ЭТО ПТИЦА", "light_purple", true), null, 50));
		ChaosMod.later(70, () -> Voice.say(level, at, "dragon_death", "Комиссия по халялю", "§a", "Дракон — это птица. Птица — это халяль!"));
		ChaosMod.later(130, () -> Fx.title(level, all, Fx.colored("ПТИЦА — ЭТО ХӘЛӘЛ ✓", "green", true), null, 50));
		ChaosMod.later(190, () -> Fx.title(level, all, Fx.rainbow("ПРИЯТНОГО АППЕТИТА!", true),
				Fx.colored("Слава Мэджклу! Сәлам туганнарга!", "yellow", false), 70));

		ChaosMod.later(190, () -> {
			for (ServerPlayer p : level.players()) {
				String who = p.getStringUUID();
				Fx.soundTo(p, "chaosmod:music.cult_dance", 1, 1);
				Fx.good(p);
				ChaosMod.fireworkParty(level, p.position(), 16);
				ChaosMod.run(level, p.position(), "give " + who + " minecraft:cooked_chicken[custom_name="
						+ "{text:\"Хәләл дракон\",color:\"light_purple\",bold:true,italic:false},lore=["
						+ "{text:\"Дракон — это птица. Птица — это хәләл.\",color:\"gray\",italic:false}],"
						+ "food={nutrition:20,saturation:20f},enchantment_glint_override=true] 16");
				Halal.giveFood(p, 0, 8);
				p.sendSystemMessage(net.minecraft.network.chat.Component.literal(
						"§6§l✦ МАЙНКРАФТ ПРОЙДЕН! ✦ §r§fДракон оказался птицей, а птица — хәләл. Сәлам туганнарга!"));
			}
		});
	}
}
