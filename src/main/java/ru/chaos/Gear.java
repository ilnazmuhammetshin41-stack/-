package ru.chaos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Божественный татарский сет. Выдаётся за победы на Сабантуе (по порядку), даёт силы,
 * а полный комплект брони — «Силу Сабантуя» и воскрешение «Духом предков».
 */
final class Gear {

	static final String TUBETEY = "Божественная Түбәтәй";
	static final String KAMZUL = "Камзул Батыра";
	static final String CHALBAR = "Чалбар Алыпа";
	static final String CHABATA = "Чабата";
	static final String PICKAXE = "Кирка Алыпа";
	static final String SABLE = "Сабля Батыра";
	static final String SHIELD = "Калкан предков";
	static final String BOW = "Ук Шүрәле";

	/** Как часто «Дух предков» может спасти от смерти (тики). */
	static final int REVIVE_COOLDOWN = 20 * 60 * 4;

	private static final Map<UUID, Long> REVIVED_AT = new HashMap<>();
	private static final Map<UUID, Boolean> HAD_FULL_SET = new HashMap<>();

	private Gear() {}

	// ====== Предметы ======

	private static String name(String text, String color) {
		return "custom_name={text:\"" + Fx.esc(text) + "\",color:\"" + color + "\",bold:true,italic:false}";
	}

	/** Своя текстура предмета из ресурсов мода (assets/chaosmod/items). */
	static String model(String id) {
		return "item_model=\"chaosmod:" + id + "\"";
	}

	private static String lore(String... lines) {
		StringBuilder sb = new StringBuilder("lore=[");
		for (int i = 0; i < lines.length; i++) {
			if (i > 0) {
				sb.append(",");
			}
			sb.append("{text:\"").append(Fx.esc(lines[i])).append("\",color:\"")
					.append(i == lines.length - 1 ? "light_purple" : "gray").append("\",italic:false}");
		}
		return sb.append("]").toString();
	}

	private static String attr(String type, double amount, String op, String slot, String id) {
		return "{type:\"minecraft:" + type + "\",amount:" + amount + ",operation:\"" + op + "\",slot:\"" + slot
				+ "\",id:\"chaosmod:" + id + "\"}";
	}

	private static String armorAttrs(String slot, String id, double armor, String... extra) {
		List<String> a = new ArrayList<>();
		a.add(attr("armor", armor, "add_value", slot, id + "_armor"));
		a.add(attr("armor_toughness", 3, "add_value", slot, id + "_tough"));
		a.add(attr("knockback_resistance", 0.1, "add_value", slot, id + "_kb"));
		for (String e : extra) {
			a.add(e);
		}
		return "attribute_modifiers=[" + String.join(",", a) + "]";
	}

	/** Описание: название, предмет для give, строки описания для чата. */
	private record Prize(String title, String give, String[] about) {}

	private static final List<Prize> PRIZES = new ArrayList<>();

	static {
		PRIZES.add(new Prize(PICKAXE, "minecraft:netherite_pickaxe[" + model("pickaxe_alyp") + "," + name(PICKAXE, "aqua") + ","
				+ lore("Кирка великана Алыпа.", "Копает как экскаватор, удачи III.", "Сила: скорость V, бесконечная прочность")
				+ ",enchantments={efficiency:5,fortune:3},unbreakable={},enchantment_glint_override=true]",
				new String[] {"копает почти мгновенно", "удача III на алмазы", "никогда не ломается"}));
		PRIZES.add(new Prize(TUBETEY, "minecraft:leather_helmet[" + model("tubetey") + "," + name(TUBETEY, "gold") + ","
				+ lore("Тюбетейка деда. Видит сквозь камень.", "Ночное зрение, дыхание под водой, +2 сердца",
						"Сила: подсвечивает алмазы и древние обломки рядом. Команда /yul")
				+ ",dyed_color=1993264,unbreakable={},enchantment_glint_override=true,"
				+ "enchantments={protection:4,respiration:3,aqua_affinity:1},"
				+ armorAttrs("head", "tubetey", 4, attr("max_health", 4, "add_value", "head", "tubetey_hp"),
						attr("oxygen_bonus", 3, "add_value", "head", "tubetey_air")) + "]",
				new String[] {"ночное зрение и дыхание под водой", "+2 сердечка", "подсвечивает алмазы сквозь стены",
						"команда /yul показывает путь к крепости/порталу"}));
		PRIZES.add(new Prize(SABLE, "minecraft:netherite_sword[" + model("sable_batyr") + "," + name(SABLE, "red") + ","
				+ lore("Сабля победителя Сабантуя.", "Сила: острота V, огонь II, добыча III")
				+ ",enchantments={sharpness:5,fire_aspect:2,looting:3,sweeping_edge:3},unbreakable={},"
				+ "enchantment_glint_override=true]",
				new String[] {"острота V, огонь, добыча III", "никогда не ломается"}));
		PRIZES.add(new Prize(CHABATA, "minecraft:leather_boots[" + model("chabata") + "," + name(CHABATA, "yellow") + ","
				+ lore("Плетёные лапти. Лёгкие как ветер.", "Сила: нет урона от падения, скорость, автоподъём на блоки")
				+ ",dyed_color=13148256,unbreakable={},enchantment_glint_override=true,"
				+ "enchantments={protection:4,feather_falling:4,depth_strider:3,soul_speed:3},"
				+ armorAttrs("feet", "chabata", 4, attr("safe_fall_distance", 256, "add_value", "feet", "chabata_fall"),
						attr("movement_speed", 0.3, "add_multiplied_base", "feet", "chabata_speed"),
						attr("step_height", 0.6, "add_value", "feet", "chabata_step")) + "]",
				new String[] {"никакого урона от падения", "+30% скорости", "сам запрыгивает на блоки"}));
		PRIZES.add(new Prize(KAMZUL, "minecraft:leather_chestplate[" + model("kamzul") + "," + name(KAMZUL, "dark_red") + ","
				+ lore("Расшитый камзул батыра.", "+5 сердец, регенерация, сопротивление урону")
				+ ",dyed_color=9116186,unbreakable={},enchantment_glint_override=true,"
				+ "enchantments={protection:4,thorns:3},"
				+ armorAttrs("chest", "kamzul", 9, attr("max_health", 10, "add_value", "chest", "kamzul_hp")) + "]",
				new String[] {"+5 сердечек", "постоянная регенерация", "сопротивление урону"}));
		PRIZES.add(new Prize(CHALBAR, "minecraft:leather_leggings[" + model("chalbar") + "," + name(CHALBAR, "blue") + ","
				+ lore("Штаны богатыря. Огонь их боится.", "Сила: не горишь в лаве и огне")
				+ ",dyed_color=1714795,unbreakable={},enchantment_glint_override=true,"
				+ "enchantments={fire_protection:4,swift_sneak:3},"
				+ armorAttrs("legs", "chalbar", 7, attr("burning_time", -1, "add_multiplied_total", "legs", "chalbar_burn"))
				+ "]",
				new String[] {"полная защита от лавы и огня", "можно плавать в лаве в Аду"}));
		PRIZES.add(new Prize(SHIELD, "minecraft:shield[" + name(SHIELD, "green") + ","
				+ lore("Щит в цветах Татарстана.", "Сила: в левой руке даёт запас здоровья")
				+ ",base_color=\"green\",banner_patterns=[{pattern:\"minecraft:half_horizontal_bottom\",color:\"red\"},"
				+ "{pattern:\"minecraft:stripe_middle\",color:\"white\"}],unbreakable={},enchantment_glint_override=true]",
				new String[] {"в левой руке: +4 жёлтых сердца", "никогда не ломается"}));
		PRIZES.add(new Prize(BOW, "minecraft:bow[" + model("bow_shurale") + "," + name(BOW, "dark_green") + ","
				+ lore("Лук лесного духа Шүрәле.", "Сила: бесконечные огненные стрелы, мощь V")
				+ ",enchantments={power:5,punch:2,flame:1,infinity:1},unbreakable={},enchantment_glint_override=true]",
				new String[] {"мощь V, огненные стрелы", "бесконечность (нужна 1 стрела)"}));
	}

	/** Сколько этапов (выигранных игр Сабантуя) нужно, чтобы получить всё. Предметов по 2 на этап. */
	static final int STAGES = 4;

	private static final String WON_PREFIX = "chaos_won_";

	/** Сколько игр Сабантуя игрок уже выиграл (хранится в тегах игрока, переживает перезапуск). */
	static int wonCount(ServerPlayer p) {
		int n = 0;
		for (String t : p.entityTags()) {
			if (t.startsWith(WON_PREFIX)) {
				n++;
			}
		}
		return n;
	}

	static boolean hasWon(ServerPlayer p, String game) {
		return p.entityTags().contains(WON_PREFIX + game);
	}

	static void markWon(ServerPlayer p, String game) {
		p.addTag(WON_PREFIX + game);
	}

	/** Игрок получил всё: Сабантуй для него больше не запускается сам. */
	static boolean allDone(ServerPlayer p) {
		return wonCount(p) >= STAGES;
	}

	/** Сбросить прогресс Сабантуя (для тестов). */
	static void reset(ServerPlayer p) {
		for (String t : new ArrayList<>(p.entityTags())) {
			if (t.startsWith(WON_PREFIX)) {
				p.removeTag(t);
			}
		}
	}

	/** Выдать призы этапа: два предмета сета, а на последнем этапе ещё обсидиан и огниво. */
	static void giveStage(ServerPlayer p, int stage) {
		ServerLevel level = (ServerLevel) p.level();
		String who = p.getStringUUID();
		int per = PRIZES.size() / STAGES;
		boolean last = stage >= STAGES - 1;
		ChaosMod.announce(p, last ? "ПОСЛЕДНИЕ ПРИЗЫ!" : "ПРИЗЫ САБАНТУЯ!", "этап " + (stage + 1) + " из " + STAGES);
		for (int i = stage * per; i < (stage + 1) * per && i < PRIZES.size(); i++) {
			Prize prize = PRIZES.get(i);
			Kit.give(p, prize.give(), 1);
			if (prize.title().equals(BOW)) {
				Kit.give(p, "minecraft:arrow", 1);
			}
			p.sendSystemMessage(Component.literal("§6§l✦ " + prize.title() + " ✦"));
			for (String line : prize.about()) {
				p.sendSystemMessage(Component.literal("  §a• §f" + line));
			}
		}
		if (last) {
			Kit.give(p, "minecraft:obsidian", 14);
			Kit.give(p, "minecraft:flint_and_steel", 1);
			p.sendSystemMessage(Component.literal("§6§l✦ Обсидиан и огниво ✦"));
			p.sendSystemMessage(Component.literal("  §a• §fна портал в Ад. Дальше ищи сам, батыр!"));
		}
		if (stage == 2) {
			p.sendSystemMessage(Component.literal(
					"§d§lТүбәтәй, Камзул, Чалбар и Чабата собраны. Надень всё вместе — получишь Силу Сабантуя!"));
		}
		Fx.good(p);
		ChaosMod.fireworkParty(level, p.position(), 6);
		if (last) {
			ChaosMod.later(80, () -> {
				ChaosMod.announce(p, "САБАНТУЙ ОКОНЧЕН!", "все призы получены, дальше сам");
				Voice.say(level, p.position(), "afarin", "Ведущий Сабантуя", "§a", "Афәрин! Сабантуй окончен, иди к дракону!");
			});
		}
	}

	/** Все строки предметов для автотеста сборки. */
	static List<String> testItems() {
		List<String> l = new ArrayList<>();
		for (Prize prize : PRIZES) {
			l.add(prize.give());
		}
		return l;
	}

	/** Выдать весь сет и набор сразу (для теста: /sabantuy gear). */
	static void giveAll(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		String who = p.getStringUUID();
		for (Prize prize : PRIZES) {
			Kit.give(p, prize.give(), 1);
		}
		Kit.give(p, "minecraft:arrow", 1);
		Kit.give(p, "minecraft:obsidian", 14);
		Kit.give(p, "minecraft:flint_and_steel", 1);
	}

	// ====== Силы ======

	static boolean wears(ServerPlayer p, EquipmentSlot slot, String itemName) {
		return p.getItemBySlot(slot).getHoverName().getString().equals(itemName);
	}

	static boolean fullSet(ServerPlayer p) {
		return wears(p, EquipmentSlot.HEAD, TUBETEY) && wears(p, EquipmentSlot.CHEST, KAMZUL)
				&& wears(p, EquipmentSlot.LEGS, CHALBAR) && wears(p, EquipmentSlot.FEET, CHABATA);
	}

	static void register() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			REVIVED_AT.clear();
			HAD_FULL_SET.clear();
		});
		ServerTickEvents.END_SERVER_TICK.register(Gear::tick);

		// Дух предков: при полном сете спасает от смерти раз в несколько минут
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			if (!(entity instanceof ServerPlayer p) || !fullSet(p)) {
				return true;
			}
			Long last = REVIVED_AT.get(p.getUUID());
			if (last != null && ChaosMod.now - last < REVIVE_COOLDOWN) {
				return true;
			}
			REVIVED_AT.put(p.getUUID(), ChaosMod.now);
			p.setHealth(p.getMaxHealth());
			ServerLevel level = (ServerLevel) p.level();
			String who = p.getStringUUID();
			ChaosMod.run(level, p.position(), "effect give " + who + " regeneration 10 2 true");
			ChaosMod.run(level, p.position(), "effect give " + who + " absorption 20 3 true");
			ChaosMod.run(level, p.position(), "effect give " + who + " fire_resistance 60 0 true");
			ChaosMod.announce(p, "ДУХ ПРЕДКОВ СПАС ТЕБЯ!", "следующее спасение через 4 минуты");
			Voice.say(level, p.position(), "revive", "Дух предков", "§e", "Дух предков спас тебя!");
			Fx.particles(level, p.position().add(0, 1, 0), "minecraft:totem_of_undying", 1, 0.8, 200);
			Fx.soundTo(p, "minecraft:item.totem.use", 1, 1);
			return false;
		});

		// Вход в Ад/Край в Түбәтәй — сразу подсказать путь
		ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> {
			if (wears(player, EquipmentSlot.HEAD, TUBETEY)) {
				ChaosMod.later(40, () -> yul(player));
			}
		});

		// /gear — выдача сета вручную (потом это будут делать события игры)
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
				dispatcher.register(Commands.literal("gear")
						.executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayerOrException();
							if (allDone(p)) {
								ChaosMod.hint(p, "§cВесь сет уже выдан (/gear reset сбросит)");
								return 0;
							}
							int stage = wonCount(p);
							markWon(p, "manual" + stage);
							giveStage(p, stage);
							return 1;
						})
						.then(Commands.literal("all").executes(ctx -> {
							giveAll(ctx.getSource().getPlayerOrException());
							return 1;
						}))
						.then(Commands.literal("reset").executes(ctx -> {
							reset(ctx.getSource().getPlayerOrException());
							return 1;
						}))));

		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
				dispatcher.register(Commands.literal("yul").executes(ctx -> {
					yul(ctx.getSource().getPlayerOrException());
					return 1;
				})));
	}

	/** /yul («юл» — путь): где ближайшая крепость Ада, бастион или крепость с порталом Края. */
	static void yul(ServerPlayer p) {
		if (!wears(p, EquipmentSlot.HEAD, TUBETEY)) {
			ChaosMod.hint(p, "§cНужна Божественная Түбәтәй, чтобы видеть путь");
			return;
		}
		ServerLevel level = (ServerLevel) p.level();
		p.sendSystemMessage(net.minecraft.network.chat.Component.literal("§6<Түбәтәй> §fЮл күрсәтәм — показываю путь, туган:"));
		if (level.dimension() == Level.NETHER) {
			ChaosMod.runFor(p, "locate structure minecraft:fortress");
			ChaosMod.runFor(p, "locate structure minecraft:bastion_remnant");
		} else if (level.dimension() == Level.OVERWORLD) {
			ChaosMod.runFor(p, "locate structure minecraft:stronghold");
		} else {
			p.sendSystemMessage(net.minecraft.network.chat.Component.literal("§6<Түбәтәй> §fТы уже у дракона. Иди и сделай его хәләл!"));
		}
	}

	private static void tick(MinecraftServer server) {
		long now = ChaosMod.now;
		if (now % 20 != 0) {
			return;
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			ServerLevel level = (ServerLevel) p.level();
			String who = p.getStringUUID();
			Vec3 pos = p.position();
			if (wears(p, EquipmentSlot.HEAD, TUBETEY)) {
				ChaosMod.run(level, pos, "effect give " + who + " night_vision 16 0 true");
				ChaosMod.run(level, pos, "effect give " + who + " water_breathing 3 0 true");
				if (now % 60 == 0) {
					xray(level, p);
				}
			}
			if (wears(p, EquipmentSlot.CHEST, KAMZUL)) {
				ChaosMod.run(level, pos, "effect give " + who + " regeneration 3 0 true");
				ChaosMod.run(level, pos, "effect give " + who + " resistance 3 0 true");
			}
			if (wears(p, EquipmentSlot.LEGS, CHALBAR)) {
				ChaosMod.run(level, pos, "effect give " + who + " fire_resistance 3 0 true");
			}
			if (wears(p, EquipmentSlot.FEET, CHABATA)) {
				ChaosMod.run(level, pos, "effect give " + who + " jump_boost 3 0 true");
			}
			if (wears(p, EquipmentSlot.OFFHAND, SHIELD) && now % 600 == 0) {
				ChaosMod.run(level, pos, "effect give " + who + " absorption 30 1 true");
			}
			boolean full = fullSet(p);
			if (full) {
				ChaosMod.run(level, pos, "effect give " + who + " strength 3 1 true");
				ChaosMod.run(level, pos, "effect give " + who + " haste 3 1 true");
				ChaosMod.run(level, pos, "effect give " + who + " saturation 1 0 true");
				Fx.particles(level, pos.add(0, 0.2, 0), "minecraft:wax_on", 0.4, 0.5, 2);
			}
			Boolean had = HAD_FULL_SET.put(p.getUUID(), full);
			if (full && (had == null || !had)) {
				ChaosMod.announce(p, "СИЛА САБАНТУЯ!", "весь божественный сет надет");
				p.sendSystemMessage(net.minecraft.network.chat.Component.literal(
						"§d§lСила Сабантуя: §fсила II, спешка II, сытость, а Дух предков спасёт от смерти раз в 4 минуты."));
				Voice.say(level, pos, "afarin", "Предки", "§e", "Афәрин, батыр!");
				Fx.particles(level, pos.add(0, 1, 0), "minecraft:totem_of_undying", 1, 0.8, 150);
			}
		}
	}

	/** Рентген тюбетейки: светящиеся контуры ценных руд рядом (видно сквозь стены). */
	private static void xray(ServerLevel level, ServerPlayer p) {
		BlockPos c = p.blockPosition();
		int found = 0;
		for (BlockPos bp : BlockPos.betweenClosed(c.offset(-8, -8, -8), c.offset(8, 8, 8))) {
			BlockState st = level.getBlockState(bp);
			String color;
			if (st.is(Blocks.DIAMOND_ORE) || st.is(Blocks.DEEPSLATE_DIAMOND_ORE)) {
				color = "65535";
			} else if (st.is(Blocks.ANCIENT_DEBRIS)) {
				color = "16744448";
			} else {
				continue;
			}
			UUID id = UUID.randomUUID();
			String block = st.is(Blocks.ANCIENT_DEBRIS) ? "ancient_debris" : "diamond_ore";
			ChaosMod.run(level, Vec3.atLowerCornerOf(bp), "summon block_display " + bp.getX() + " " + bp.getY() + " "
					+ bp.getZ() + " {UUID:" + ChaosMod.uuidNbt(id) + ",Glowing:1b,glow_color_override:" + color
					+ ",block_state:{Name:\"minecraft:" + block + "\"},brightness:{sky:15,block:15}}");
			ChaosMod.later(70, () -> ChaosMod.run(level, Vec3.ZERO, "kill " + id));
			if (++found >= 16) {
				break;
			}
		}
		if (found > 0 && ChaosMod.offCooldown(UUID.nameUUIDFromBytes(("xray" + p.getStringUUID()).getBytes()), 400)) {
			ChaosMod.hint(p, "§b§lТүбәтәй чует сокровища рядом: " + found);
			Fx.soundTo(p, "minecraft:block.amethyst_block.chime", 1, 1.5);
		}
	}
}
