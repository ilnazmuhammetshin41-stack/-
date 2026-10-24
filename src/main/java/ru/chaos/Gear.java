package ru.chaos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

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
 * Татарский сет предков. Предметы выпадают по одному и в случайном порядке (событие чата «Дар предков»),
 * силы скромные: игра рассчитана на долгое прохождение. Полный комплект брони даёт небольшую «Силу предков»
 * и редкое воскрешение «Духом предков».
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

	/** Как часто «Дух предков» может спасти от смерти (тики): раз в 20 минут. */
	static final int REVIVE_COOLDOWN = 20 * 60 * 20;

	private static final String GOT_PREFIX = "chaos_got_";

	private static final Map<UUID, Long> REVIVED_AT = new HashMap<>();
	private static final Map<UUID, Boolean> HAD_FULL_SET = new HashMap<>();
	/** Когда в последний раз выпадал предмет сета (тики мира). */
	private static long lastGrantAt = -1;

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
		for (String e : extra) {
			a.add(e);
		}
		return "attribute_modifiers=[" + String.join(",", a) + "]";
	}

	/** key: имя для тега игрока; give: строка предмета; about: что умеет (для чата). */
	private record Prize(String key, String title, String give, String[] about) {}

	private static final List<Prize> PRIZES = new ArrayList<>();

	static {
		PRIZES.add(new Prize("pickaxe", PICKAXE, "minecraft:diamond_pickaxe[" + model("pickaxe_alyp") + "," + name(PICKAXE, "aqua") + ","
				+ lore("Кирка великана Алыпа.", "Эффективность III, удача II.", "Ломается, как обычная.")
				+ ",enchantments={efficiency:3,fortune:2}]",
				new String[] {"быстрее копает", "удача II на руды"}));
		PRIZES.add(new Prize("tubetey", TUBETEY, "minecraft:leather_helmet[" + model("tubetey") + "," + name(TUBETEY, "gold") + ","
				+ lore("Тюбетейка деда.", "Ночное зрение, +1 сердце.", "Иногда подсвечивает алмазы рядом. Команда /yul")
				+ ",dyed_color=1993264,enchantments={protection:2},"
				+ armorAttrs("head", "tubetey", 2, attr("max_health", 2, "add_value", "head", "tubetey_hp")) + "]",
				new String[] {"ночное зрение", "+1 сердце", "редко подсвечивает алмазы рядом", "/yul показывает путь к крепости"}));
		PRIZES.add(new Prize("sable", SABLE, "minecraft:diamond_sword[" + model("sable_batyr") + "," + name(SABLE, "red") + ","
				+ lore("Сабля батыра.", "Острота III, огонь I, добыча II.")
				+ ",enchantments={sharpness:3,fire_aspect:1,looting:2}]",
				new String[] {"острота III, огонь, добыча II"}));
		PRIZES.add(new Prize("chabata", CHABATA, "minecraft:leather_boots[" + model("chabata") + "," + name(CHABATA, "yellow") + ","
				+ lore("Плетёные лапти.", "Мягкое падение (+6 блоков), чуть быстрее.")
				+ ",dyed_color=13148256,enchantments={protection:2},"
				+ armorAttrs("feet", "chabata", 2, attr("safe_fall_distance", 6, "add_value", "feet", "chabata_fall"),
						attr("movement_speed", 0.1, "add_multiplied_base", "feet", "chabata_speed"),
						attr("step_height", 0.4, "add_value", "feet", "chabata_step")) + "]",
				new String[] {"падаешь с высоты на 6 блоков больше без урона", "+10% скорости", "шагаешь на блок выше"}));
		PRIZES.add(new Prize("kamzul", KAMZUL, "minecraft:leather_chestplate[" + model("kamzul") + "," + name(KAMZUL, "dark_red") + ","
				+ lore("Расшитый камзул.", "+2 сердца.")
				+ ",dyed_color=9116186,enchantments={protection:2},"
				+ armorAttrs("chest", "kamzul", 5, attr("max_health", 4, "add_value", "chest", "kamzul_hp")) + "]",
				new String[] {"+2 сердца"}));
		PRIZES.add(new Prize("chalbar", CHALBAR, "minecraft:leather_leggings[" + model("chalbar") + "," + name(CHALBAR, "blue") + ","
				+ lore("Штаны богатыря.", "Огонь и лава жгут слабее.")
				+ ",dyed_color=1714795,enchantments={fire_protection:4},"
				+ armorAttrs("legs", "chalbar", 4, attr("burning_time", -0.5, "add_multiplied_total", "legs", "chalbar_burn"))
				+ "]",
				new String[] {"огонь горит вдвое короче", "защита от огня IV"}));
		PRIZES.add(new Prize("shield", SHIELD, "minecraft:shield[" + name(SHIELD, "green") + ","
				+ lore("Щит в цветах Татарстана.", "В левой руке иногда даёт запас здоровья.")
				+ ",base_color=\"green\",banner_patterns=[{pattern:\"minecraft:half_horizontal_bottom\",color:\"red\"},"
				+ "{pattern:\"minecraft:stripe_middle\",color:\"white\"}]]",
				new String[] {"в левой руке раз в минуту даёт запас здоровья"}));
		PRIZES.add(new Prize("bow", BOW, "minecraft:bow[" + model("bow_shurale") + "," + name(BOW, "dark_green") + ","
				+ lore("Лук лесного духа Шүрәле.", "Мощь III, огненные стрелы.")
				+ ",enchantments={power:3,flame:1,punch:1}]",
				new String[] {"мощь III, огненные стрелы"}));
	}

	/** Предмет из сета предков (такие вещи события «дырявые карманы» не трогают). */
	static boolean isGear(net.minecraft.world.item.ItemStack st) {
		String n = st.getHoverName().getString();
		for (Prize prize : PRIZES) {
			if (prize.title().equals(n)) {
				return true;
			}
		}
		return false;
	}

	static int totalPieces() {
		return PRIZES.size();
	}

	/** Сколько предметов сета игрок уже получил (хранится в тегах игрока, переживает перезапуск). */
	static int gotCount(ServerPlayer p) {
		int n = 0;
		for (String t : p.entityTags()) {
			if (t.startsWith(GOT_PREFIX)) {
				n++;
			}
		}
		return n;
	}

	static boolean allGot(ServerPlayer p) {
		return gotCount(p) >= PRIZES.size();
	}

	/** Хоть у кого-то из игроков есть чего получать, и пауза между выпадениями прошла. */
	static boolean canGrant(MinecraftServer server) {
		if (lastGrantAt >= 0 && ChaosMod.now - lastGrantAt < Config.gearCooldownMin * 20L * 60) {
			return false;
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (!allGot(p)) {
				return true;
			}
		}
		return false;
	}

	/** Выдать случайный ещё не полученный предмет. Возвращает название или null, если всё уже есть. */
	static String grantRandom(ServerPlayer p) {
		List<Prize> left = new ArrayList<>();
		for (Prize prize : PRIZES) {
			if (!p.entityTags().contains(GOT_PREFIX + prize.key())) {
				left.add(prize);
			}
		}
		if (left.isEmpty()) {
			return null;
		}
		Prize prize = left.get(ThreadLocalRandom.current().nextInt(left.size()));
		p.addTag(GOT_PREFIX + prize.key());
		lastGrantAt = ChaosMod.now;
		ServerLevel level = (ServerLevel) p.level();
		Kit.give(p, prize.give(), 1);
		if (prize.key().equals("bow")) {
			Kit.give(p, "minecraft:arrow", 6);
		}
		ChaosMod.announce(p, prize.title().toUpperCase(), "дар предков (" + gotCount(p) + " из " + PRIZES.size() + ")");
		p.sendSystemMessage(Component.literal("§6§l✦ " + prize.title() + " ✦"));
		for (String line : prize.about()) {
			p.sendSystemMessage(Component.literal("  §a• §f" + line));
		}
		if (prize.key().equals("tubetey") || prize.key().equals("kamzul") || prize.key().equals("chalbar") || prize.key().equals("chabata")) {
			p.sendSystemMessage(Component.literal("§d  Все четыре части одежды вместе дают Силу предков."));
		}
		Voice.say(level, p.position(), "afarin", "Предки", "§e", "Афәрин, батыр!");
		Fx.good(p);
		ChaosMod.fireworkParty(level, p.position(), 4);
		return prize.title();
	}

	/** Сбросить полученное (для тестов). */
	static void reset(ServerPlayer p) {
		for (String t : new ArrayList<>(p.entityTags())) {
			if (t.startsWith(GOT_PREFIX)) {
				p.removeTag(t);
			}
		}
		lastGrantAt = -1;
	}

	/** Все строки предметов для автотеста сборки. */
	static List<String> testItems() {
		List<String> l = new ArrayList<>();
		for (Prize prize : PRIZES) {
			l.add(prize.give());
		}
		return l;
	}

	/** Выдать весь сет сразу (для теста: /gear all). */
	static void giveAll(ServerPlayer p) {
		for (Prize prize : PRIZES) {
			p.addTag(GOT_PREFIX + prize.key());
			Kit.give(p, prize.give(), 1);
		}
		Kit.give(p, "minecraft:arrow", 6);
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
			lastGrantAt = -1;
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			try {
				tick(server);
			} catch (Exception e) {
				ChaosMod.LOGGER.warn("[chaosmod] ошибка в Gear.tick: {}", e.toString());
			}
		});

		// Дух предков: при полном комплекте брони спасает от смерти раз в 20 минут
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			if (!(entity instanceof ServerPlayer p) || !fullSet(p)) {
				return true;
			}
			Long last = REVIVED_AT.get(p.getUUID());
			if (last != null && ChaosMod.now - last < REVIVE_COOLDOWN) {
				return true;
			}
			REVIVED_AT.put(p.getUUID(), ChaosMod.now);
			p.setHealth(p.getMaxHealth() / 2);
			ServerLevel level = (ServerLevel) p.level();
			String who = p.getStringUUID();
			ChaosMod.run(level, p.position(), "effect give " + who + " regeneration 8 1 true");
			ChaosMod.run(level, p.position(), "effect give " + who + " absorption 15 1 true");
			ChaosMod.announce(p, "ДУХ ПРЕДКОВ СПАС ТЕБЯ!", "следующее спасение через 20 минут");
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

		// /gear — выдать случайный предмет (проверка), /gear all — весь сет, /gear reset — сбросить
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
				dispatcher.register(Commands.literal("gear")
						.executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayerOrException();
							if (grantRandom(p) == null) {
								ChaosMod.hint(p, "§cВесь сет уже выдан (/gear reset сбросит)");
								return 0;
							}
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
		p.sendSystemMessage(Component.literal("§6<Түбәтәй> §fЮл күрсәтәм — показываю путь, туган:"));
		if (level.dimension() == Level.NETHER) {
			ChaosMod.runFor(p, "locate structure minecraft:fortress");
			ChaosMod.runFor(p, "locate structure minecraft:bastion_remnant");
		} else if (level.dimension() == Level.OVERWORLD) {
			ChaosMod.runFor(p, "locate structure minecraft:stronghold");
		} else {
			p.sendSystemMessage(Component.literal("§6<Түбәтәй> §fТы уже у дракона. Иди и сделай его хәләл!"));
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
				if (now % 400 == 0) {
					xray(level, p);
				}
			}
			if (wears(p, EquipmentSlot.OFFHAND, SHIELD) && now % 1200 == 0) {
				ChaosMod.run(level, pos, "effect give " + who + " absorption 30 0 true");
			}
			boolean full = fullSet(p);
			if (full) {
				ChaosMod.run(level, pos, "effect give " + who + " strength 3 0 true");
				ChaosMod.run(level, pos, "effect give " + who + " haste 3 0 true");
				Fx.particles(level, pos.add(0, 0.2, 0), "minecraft:wax_on", 0.4, 0.5, 2);
			}
			Boolean had = HAD_FULL_SET.put(p.getUUID(), full);
			if (full && (had == null || !had)) {
				ChaosMod.announce(p, "СИЛА ПРЕДКОВ!", "вся одежда сета надета");
				p.sendSystemMessage(Component.literal(
						"§d§lСила предков: §fсила I и спешка I, а Дух предков спасёт от смерти раз в 20 минут."));
				Voice.say(level, pos, "afarin", "Предки", "§e", "Афәрин, батыр!");
				Fx.particles(level, pos.add(0, 1, 0), "minecraft:totem_of_undying", 1, 0.8, 150);
			}
		}
	}

	/** Рентген тюбетейки: светящиеся контуры алмазов и древних обломков рядом (видно сквозь стены). */
	private static void xray(ServerLevel level, ServerPlayer p) {
		BlockPos c = p.blockPosition();
		int found = 0;
		for (BlockPos bp : BlockPos.betweenClosed(c.offset(-6, -6, -6), c.offset(6, 6, 6))) {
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
			if (++found >= 6) {
				break;
			}
		}
		if (found > 0) {
			ChaosMod.hint(p, "§b§lТүбәтәй чует сокровища рядом: " + found);
			Fx.soundTo(p, "minecraft:block.amethyst_block.chime", 1, 1.5);
		}
	}
}
