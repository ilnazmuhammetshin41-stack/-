package ru.chaos;

import java.util.ArrayList;
import java.util.List;

/**
 * Строки предметов для /give (компоненты предметов). Все строки собраны здесь, чтобы автотест сборки
 * (Selftest) мог проверить каждую из них на реальном сервере.
 */
final class Kit {

	private Kit() {}

	private static String name(String text, String color) {
		return "custom_name={text:\"" + Fx.esc(text) + "\",color:\"" + color + "\",bold:true,italic:false}";
	}

	private static String line(String text, String color) {
		return "{text:\"" + Fx.esc(text) + "\",color:\"" + color + "\",italic:false}";
	}

	/** Меч Хаоса из рулетки. */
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
		for (int i = 0; i < 4; i++) {
			l.add(Halal.foodGive(i));
		}
		l.addAll(Gear.testItems());
		return l;
	}
}
