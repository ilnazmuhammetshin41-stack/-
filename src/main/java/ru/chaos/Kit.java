package ru.chaos;

import java.util.ArrayList;
import java.util.List;

import com.mojang.brigadier.StringReader;

import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Строки предметов для /give (компоненты предметов). Все строки собраны здесь, чтобы автотест сборки
 * (Selftest) мог проверить каждую из них на реальном сервере.
 */
final class Kit {

	private Kit() {}

	/**
	 * Выдать предмет прямо в инвентарь игрока (а если места нет, он падает под ноги).
	 * Строка предмета в формате /give: "minecraft:diamond_sword[custom_name=...]".
	 * Раньше предметы выдавались командой /give, но её ошибки терялись; теперь выдача идёт напрямую,
	 * а команда остаётся запасным путём.
	 */
	static void give(ServerPlayer p, String itemString, int count) {
		ServerLevel level = (ServerLevel) p.level();
		try {
			CommandBuildContext ctx = Commands.createValidationContext(level.registryAccess());
			ItemInput input = ItemArgument.item(ctx).parse(new StringReader(itemString));
			ItemStack stack = input.createItemStack(count);
			if (!p.getInventory().add(stack) && !stack.isEmpty()) {
				p.drop(stack, false);
			}
		} catch (Exception e) {
			ChaosMod.LOGGER.error("[chaosmod] не удалось выдать предмет {}: {}", itemString, e.toString());
			ChaosMod.run(level, p.position(), "give " + p.getStringUUID() + " " + itemString + " " + count);
		}
	}

	private static String name(String text, String color) {
		return "custom_name={text:\"" + Fx.esc(text) + "\",color:\"" + color + "\",bold:true,italic:false}";
	}

	private static String line(String text, String color) {
		return "{text:\"" + Fx.esc(text) + "\",color:\"" + color + "\",italic:false}";
	}

	// ====== Татарская еда ======

	private static final String[][] FOOD = {
			// предмет, название, описание, сытость, насыщение, модель
			{"pumpkin_pie", "Эчпочмак", "Треугольник счастья. Әни пекла.", "10", "14", "echpochmak"},
			{"cookie", "Чак-чак", "Мёд, тесто и любовь", "6", "10", "chak_chak"},
			{"bread", "Губадия", "Праздничный пирог.", "10", "12", "gubadia"},
			{"baked_potato", "Бәлеш", "Большой и горячий", "12", "14", "balesh"}
	};

	/** Еда для /give: kind 0..3 (эчпочмак, чак-чак, губадия, бәлеш). */
	static String foodGive(int kind) {
		String[] f = FOOD[kind % FOOD.length];
		return "minecraft:" + f[0] + "[item_model=\"chaosmod:" + f[5] + "\"," + name(f[1], "gold") + ",lore=[" + line(f[2], "gray")
				+ "],food={nutrition:" + f[3] + ",saturation:" + f[4] + "f}]";
	}

	/** Еда для /summon item {Item:...}. */
	static String foodNbt(int kind) {
		String[] f = FOOD[kind % FOOD.length];
		return "{id:\"minecraft:" + f[0] + "\",count:1,components:{\"minecraft:item_model\":\"chaosmod:" + f[5] + "\","
				+ "\"minecraft:custom_name\":" + Fx.colored(f[1], "gold", true).replace("}", ",italic:false}") + ","
				+ "\"minecraft:lore\":[" + Fx.colored(f[2], "gray", false).replace("}", ",italic:false}") + "],"
				+ "\"minecraft:food\":{nutrition:" + f[3] + ",saturation:" + f[4] + "f}}}";
	}

	static void giveFood(ServerPlayer p, int kind, int count) {
		give(p, foodGive(kind), count);
	}

	/** Меч Хаоса. */
	static String sword() {
		return "minecraft:diamond_sword[item_model=\"chaosmod:chaos_sword\"," + name("Меч Хаоса", "light_purple")
				+ ",enchantments={sharpness:5,looting:3,unbreaking:3}]";
	}

	/** Сертификат «Хәләл». */
	static String certificate(String player, int kills) {
		return "minecraft:paper[item_model=\"chaosmod:certificate\"," + name("Сертификат Хәләл ✓", "green")
				+ ",lore=[" + line("Выдан: " + player, "gray") + "," + line("Забито по канону: " + kills, "gray") + ","
				+ line("Печать: Комиссия Сабантуя", "gold") + "],enchantment_glint_override=true]";
	}

	/** Жареный «Хәләл дракон». */
	static String dragonChicken() {
		return "minecraft:cooked_chicken[item_model=\"chaosmod:halal_dragon\"," + name("Хәләл дракон", "light_purple")
				+ ",lore=[" + line("Дракон — это птица. Птица — это хәләл.", "gray") + "],"
				+ "food={nutrition:20,saturation:20f},enchantment_glint_override=true]";
	}

	/** Чай с молоком от коровы: пьётся как мёд, лечит и даёт поглощение. */
	static String tea() {
		return "minecraft:honey_bottle[item_model=\"chaosmod:tea_milk\"," + name("Чай с молоком", "gold")
				+ ",lore=[" + line("Подарок обиженной коровы.", "gray") + "," + line("Пей и не злись.", "gold") + "],"
				+ "consumable={consume_seconds:1.0f,animation:\"drink\",on_consume_effects:[{type:\"minecraft:apply_effects\","
				+ "effects:[{id:\"minecraft:regeneration\",duration:200,amplifier:1},{id:\"minecraft:absorption\",duration:600,amplifier:1}]}]},"
				+ "enchantment_glint_override=true]";
	}

	/** Палка для конкурса «Разбей горшок». */
	static String stick() {
		return "minecraft:stick[" + name("Палка Сабантуя", "gold") + "]";
	}

	/** Все строки предметов для автотеста. */
	static List<String> testItems() {
		List<String> l = new ArrayList<>();
		l.add(sword());
		l.add(certificate("Тест", 10));
		l.add(dragonChicken());
		l.add(stick());
		l.add(tea());
		for (int i = 0; i < 4; i++) {
			l.add(foodGive(i));
		}
		l.addAll(Gear.testItems());
		return l;
	}
}
