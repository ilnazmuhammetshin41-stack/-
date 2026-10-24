package ru.chaos;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Проклятые вещи. Случайный инструмент или оружие в хотбаре получает причуду на 25-45 использований:
 * орёт, ленится, выскальзывает из рук, колется, хвастается салютом, тормозит владельца или болтает.
 * Проклятие записано в описании предмета (строка с «☠»), поэтому переживает перезапуск игры.
 */
final class Curses {

	enum Trait {
		SCREAM("Орущая"),
		LAZY("Ленивая"),
		SLIPPERY("Скользкая"),
		PRICKLY("Колючая"),
		BRAGGART("Хвастливая"),
		HEAVY("Тяжёлая"),
		CHATTY("Болтливая");

		final String title;

		Trait(String title) {
			this.title = title;
		}

		static Trait byTitle(String t) {
			for (Trait x : values()) {
				if (x.title.equals(t)) {
					return x;
				}
			}
			return null;
		}
	}

	private static final String MARK = "☠";
	private static final Pattern LINE = Pattern.compile("^☠ Проклятие «(.+)» · осталось (\\d+)$");

	private Curses() {}

	// ====== Запись и чтение проклятия в предмете ======

	record Curse(Trait trait, int charges, int loreIndex) {}

	static Curse read(ItemStack st) {
		if (st == null || st.isEmpty()) {
			return null;
		}
		ItemLore lore = st.get(DataComponents.LORE);
		if (lore == null) {
			return null;
		}
		List<Component> lines = lore.lines();
		for (int i = 0; i < lines.size(); i++) {
			Matcher m = LINE.matcher(lines.get(i).getString());
			if (m.matches()) {
				Trait t = Trait.byTitle(m.group(1));
				if (t != null) {
					return new Curse(t, Integer.parseInt(m.group(2)), i);
				}
			}
		}
		return null;
	}

	static boolean isCursed(ItemStack st) {
		return read(st) != null;
	}

	private static List<Component> loreWithout(ItemStack st) {
		List<Component> out = new ArrayList<>();
		ItemLore lore = st.get(DataComponents.LORE);
		if (lore != null) {
			for (Component c : lore.lines()) {
				if (!LINE.matcher(c.getString()).matches()) {
					out.add(c);
				}
			}
		}
		return out;
	}

	static void write(ItemStack st, Trait trait, int charges) {
		List<Component> lines = loreWithout(st);
		lines.add(Component.literal(MARK + " Проклятие «" + trait.title + "» · осталось " + charges)
				.withStyle(ChatFormatting.DARK_PURPLE));
		st.set(DataComponents.LORE, new ItemLore(lines));
	}

	static void clear(ItemStack st) {
		List<Component> lines = loreWithout(st);
		if (lines.isEmpty()) {
			st.remove(DataComponents.LORE);
		} else {
			st.set(DataComponents.LORE, new ItemLore(lines));
		}
	}

	// ====== Наложить проклятие ======

	/** Проклясть случайный инструмент или оружие в хотбаре. false, если подходящего предмета нет. */
	static boolean curseRandom(ServerPlayer p) {
		List<Integer> slots = new ArrayList<>();
		for (int i = 0; i < 9; i++) {
			ItemStack st = p.getInventory().getItem(i);
			if (!st.isEmpty() && st.isDamageableItem() && !isCursed(st)) {
				slots.add(i);
			}
		}
		if (slots.isEmpty()) {
			return false;
		}
		ThreadLocalRandom r = ThreadLocalRandom.current();
		ItemStack st = p.getInventory().getItem(slots.get(r.nextInt(slots.size())));
		Trait trait = Trait.values()[r.nextInt(Trait.values().length)];
		int charges = 25 + r.nextInt(21);
		write(st, trait, charges);
		ServerLevel level = (ServerLevel) p.level();
		String item = st.getHoverName().getString();
		ChaosMod.announce(p, "ПРОКЛЯТА ВЕЩЬ!", item + ": «" + trait.title + "»");
		p.sendSystemMessage(Component.literal("§5☠ " + item + " проклята: §d«" + trait.title + "» §7(" + charges
				+ " использований, потом проклятие спадёт). Посмотри на описание предмета."));
		Fx.bad(p);
		Voice.swear(level, p.position(), "Проклятая вещь", "§5", 0.9);
		return true;
	}

	// ====== Срабатывание ======

	/**
	 * Предмет использован (удар или добыча блока). Возвращает true, если действие нужно отменить.
	 */
	static boolean onUse(ServerPlayer p, ItemStack st) {
		Curse c = read(st);
		if (c == null) {
			return false;
		}
		ServerLevel level = (ServerLevel) p.level();
		ThreadLocalRandom r = ThreadLocalRandom.current();
		String item = st.getHoverName().getString();
		boolean cancel = false;
		boolean talk = ChaosMod.offCooldown(UUID.nameUUIDFromBytes(("curse" + p.getStringUUID()).getBytes()), 80);
		String who = p.getStringUUID();

		switch (c.trait()) {
			case SCREAM -> {
				if (talk) {
					Voice.swear(level, p.position(), item, "§5", 1.0 + r.nextDouble(0.4));
				}
			}
			case LAZY -> {
				if (r.nextDouble() < 0.2) {
					cancel = true;
					if (talk) {
						Voice.say(level, p.position(), "pig_calm", item, "§5", "Не хочу... ардым.", 0.8);
					}
				}
			}
			case SLIPPERY -> {
				if (r.nextDouble() < 0.08) {
					ChaosMod.hint(p, "§5" + item + " выскользнула из рук!");
					p.drop(st.split(1), false);
				}
			}
			case PRICKLY -> {
				if (r.nextDouble() < 0.1) {
					ChaosMod.run(level, p.position(), "damage " + who + " 1 minecraft:cactus");
					if (talk) {
						Voice.say(level, p.position(), "sw_shaitan", item, "§5", "Ай, колюсь! Шайтан алгыры!", 1.1);
					}
				}
			}
			case BRAGGART -> {
				if (talk) {
					ChaosMod.fireworkParty(level, p.position().add(0, 1, 0), 2);
					Voice.say(level, p.position(), "afarin", item, "§5", "Афәрин! Смотрите все, как я копаю!", 1.2);
				}
			}
			case HEAVY -> ChaosMod.run(level, p.position(), "effect give " + who + " slowness 2 1 true");
			case CHATTY -> {
				if (talk) {
					String[] keys = {"salam", "halal", "kutak", "sabantuy"};
					String[] text = {"Сәлам туганнарга!", "Хәләл!", "Кутак калганнарга!", "Сабантуй башлана!"};
					int i = r.nextInt(keys.length);
					Voice.say(level, p.position(), keys[i], item, "§5", text[i], 1.0);
				}
			}
		}

		if (!cancel) {
			int left = c.charges() - 1;
			if (left <= 0) {
				clear(st);
				ChaosMod.announce(p, "ПРОКЛЯТИЕ СПАЛО!", item);
				Fx.good(p);
			} else {
				write(st, c.trait(), left);
			}
		}
		return cancel;
	}

	static void register() {
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> {
			try {
				if (player instanceof ServerPlayer sp && onUse(sp, sp.getMainHandItem())) {
					return false;
				}
			} catch (Exception e) {
				ChaosMod.LOGGER.warn("[chaosmod] ошибка проклятия: {}", e.toString());
			}
			return true;
		});
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			try {
				if (player instanceof ServerPlayer sp && onUse(sp, sp.getMainHandItem())) {
					return InteractionResult.FAIL;
				}
			} catch (Exception e) {
				ChaosMod.LOGGER.warn("[chaosmod] ошибка проклятия: {}", e.toString());
			}
			return InteractionResult.PASS;
		});
	}
}
