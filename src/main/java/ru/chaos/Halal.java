package ru.chaos;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Халяль-тема: харам-детектор (съел свинину), печка-халяльщица, сертификат «Хәләл», татарская еда.
 */
final class Halal {

	/** Каждая N-я убитая корова/овца/курица/коза даёт сертификат. */
	static final int KILLS_FOR_CERTIFICATE = 10;

	private static final Item[] HARAM = {Items.PORKCHOP, Items.COOKED_PORKCHOP};
	private static final Item[] HALAL = {
			Items.BEEF, Items.COOKED_BEEF, Items.MUTTON, Items.COOKED_MUTTON,
			Items.CHICKEN, Items.COOKED_CHICKEN, Items.RABBIT, Items.COOKED_RABBIT
	};

	private static final Map<UUID, Integer> LAST_HARAM = new HashMap<>();
	private static final Map<UUID, Integer> LAST_HALAL = new HashMap<>();
	private static final Map<UUID, Integer> KILLS = new HashMap<>();

	private Halal() {}

	// ====== Татарская еда ======

	private static final String[][] FOOD = {
			// предмет, название, описание, сытость, насыщение
			{"pumpkin_pie", "Эчпочмак", "Треугольник счастья. Әни пекла.", "10", "14"},
			{"cookie", "Чак-чак", "Мёд, тесто и любовь", "6", "10"},
			{"bread", "Губадия", "Праздничный пирог. Без харама.", "10", "12"},
			{"baked_potato", "Бәлеш", "Большой и горячий", "12", "14"}
	};

	/** Компоненты еды для give: minecraft:pumpkin_pie[...] */
	static String foodGive(int i) {
		String[] f = FOOD[i % FOOD.length];
		return "minecraft:" + f[0] + "[custom_name=" + Fx.colored(f[1], "gold", true).replace("}", ",italic:false}")
				+ ",lore=[" + Fx.colored(f[2], "gray", false).replace("}", ",italic:false}") + "]"
				+ ",food={nutrition:" + f[3] + ",saturation:" + f[4] + "f}]";
	}

	/** Предмет еды для summon item {Item:...} */
	static String food(int i) {
		String[] f = FOOD[i % FOOD.length];
		return "{id:\"minecraft:" + f[0] + "\",count:1,components:{"
				+ "\"minecraft:custom_name\":" + Fx.colored(f[1], "gold", true).replace("}", ",italic:false}") + ","
				+ "\"minecraft:lore\":[" + Fx.colored(f[2], "gray", false).replace("}", ",italic:false}") + "],"
				+ "\"minecraft:food\":{nutrition:" + f[3] + ",saturation:" + f[4] + "f}}}";
	}

	static void giveFood(ServerPlayer p, int kind, int count) {
		ChaosMod.run((ServerLevel) p.level(), p.position(), "give " + p.getStringUUID() + " " + foodGive(kind) + " " + count);
	}

	static void register() {
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			LAST_HARAM.clear();
			LAST_HALAL.clear();
			KILLS.clear();
		});
		ServerTickEvents.END_SERVER_TICK.register(Halal::tick);

		// Печка-халяльщица: несёшь свинину к печке
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
				return InteractionResult.PASS;
			}
			ItemStack stack = sp.getItemInHand(hand);
			if (!stack.is(Items.PORKCHOP) && !stack.is(Items.COOKED_PORKCHOP)) {
				return InteractionResult.PASS;
			}
			BlockState st = sl.getBlockState(hit.getBlockPos());
			if (!st.is(Blocks.FURNACE) && !st.is(Blocks.SMOKER) && !st.is(Blocks.BLAST_FURNACE)
					&& !st.is(Blocks.CAMPFIRE) && !st.is(Blocks.SOUL_CAMPFIRE)) {
				return InteractionResult.PASS;
			}
			Vec3 top = Vec3.atCenterOf(hit.getBlockPos()).add(0, 1, 0);
			if (ThreadLocalRandom.current().nextBoolean()) {
				// свинья выпрыгивает обратно
				stack.shrink(1);
				ChaosMod.announce(sp, "СВИНЬЯ СБЕЖАЛА!", "печка не жарит харам");
				ChaosMod.run(sl, top, "summon pig " + ChaosMod.n(top.x) + " " + ChaosMod.n(top.y) + " " + ChaosMod.n(top.z)
						+ " {Motion:[0.0d,0.6d,0.0d],CustomName:\"Воскресшая свинья\"}");
				Fx.particles(sl, top, "minecraft:explosion", 0.3, 0, 2);
				Fx.particles(sl, top, "minecraft:flame", 0.4, 0.05, 30);
				Voice.say(sl, top, "ne_damsya", "Воскресшая свинья", "§d", "Не дамся! Харам!", 1.1);
			} else {
				// свинина становится эчпочмаками
				int count = stack.getCount();
				sp.setItemInHand(hand, ItemStack.EMPTY);
				giveFood(sp, 0, count);
				ChaosMod.announce(sp, "ПЕЧКА-ХАЛЯЛЬЩИЦА!", "свинина → эчпочмаки (" + count + " шт.)");
				Fx.particles(sl, top, "minecraft:happy_villager", 0.5, 0.1, 30);
				Fx.particles(sl, top, "minecraft:totem_of_undying", 0.5, 0.4, 40);
				Voice.say(sl, top, "halal", "Печка", "§6", "Хәләл! Кушай эчпочмак, улым.");
			}
			return InteractionResult.SUCCESS;
		});

		// Сертификат «Хәләл» за забой халяльной живности; за свинью — мат
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (!(source.getEntity() instanceof ServerPlayer sp) || !(entity.level() instanceof ServerLevel sl)) {
				return;
			}
			EntityType<?> t = entity.getType();
			if (t == EntityType.COW || t == EntityType.SHEEP || t == EntityType.CHICKEN || t == EntityType.GOAT
					|| t == EntityType.MOOSHROOM) {
				int k = KILLS.merge(sp.getUUID(), 1, Integer::sum);
				if (k % KILLS_FOR_CERTIFICATE == 0) {
					certificate(sl, sp, k);
				} else {
					ChaosMod.hint(sp, "§aХәләл забой: " + (k % KILLS_FOR_CERTIFICATE) + "/" + KILLS_FOR_CERTIFICATE
							+ " до сертификата");
				}
			} else if (t == EntityType.PIG) {
				Voice.swear(sl, entity.position(), "Дух свиньи", "§d", 1.2);
			}
		});
	}

	private static void certificate(ServerLevel level, ServerPlayer sp, int kills) {
		ChaosMod.announce(sp, "СЕРТИФИКАТ ХӘЛӘЛ ✓", kills + " животных по всем правилам");
		Fx.good(sp);
		ChaosMod.fireworkParty(level, sp.position(), 6);
		Voice.say(level, sp.position(), "halal", "Комиссия по халялю", "§a", "Хәләл! Сертификат выдан.");
		ChaosMod.run(level, sp.position(), "give " + sp.getStringUUID() + " minecraft:paper[custom_name="
				+ "{text:\"Сертификат Хәләл ✓\",color:\"green\",bold:true,italic:false},lore=["
				+ "{text:\"Выдан: " + Fx.esc(sp.getName().getString()) + "\",color:\"gray\",italic:false},"
				+ "{text:\"Забито по канону: " + kills + "\",color:\"gray\",italic:false},"
				+ "{text:\"Печать: Комиссия Сабантуя\",color:\"gold\",italic:false}],"
				+ "enchantment_glint_override=true] 1");
		giveFood(sp, ThreadLocalRandom.current().nextInt(4), 3);
		ChaosMod.run(level, sp.position(), "effect give " + sp.getStringUUID() + " luck 600 1 true");
	}

	// ====== Харам-детектор: следим за статистикой «использовано предметов» ======

	private static void tick(MinecraftServer server) {
		if (ChaosMod.now % 5 != 0) {
			return;
		}
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			int haram = sum(p, HARAM);
			int halal = sum(p, HALAL);
			Integer lastHaram = LAST_HARAM.put(p.getUUID(), haram);
			Integer lastHalal = LAST_HALAL.put(p.getUUID(), halal);
			if (lastHaram != null && haram > lastHaram) {
				haram(p);
			} else if (lastHalal != null && halal > lastHalal) {
				halal(p);
			}
		}
	}

	private static int sum(ServerPlayer p, Item[] items) {
		int total = 0;
		for (Item item : items) {
			total += p.getStats().getValue(Stats.ITEM_USED.get(item));
		}
		return total;
	}

	private static void haram(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		Vec3 pos = p.position();
		ChaosMod.announce(p, "ХАРАМ!!!", "харам-детектор сработал");
		Voice.say(level, pos, "haram", "Харам-детектор", "§c", "Харам! Харам!");
		later(25, () -> Voice.swear(level, p.position(), "Харам-детектор", "§c", 1));
		Fx.bad(p);
		ChaosMod.run(level, pos, "effect give " + p.getStringUUID() + " nausea 8 0 true");
		ChaosMod.run(level, pos, "effect give " + p.getStringUUID() + " hunger 10 1 true");
		ThreadLocalRandom r = ThreadLocalRandom.current();
		Vec3 l = pos.add(r.nextBoolean() ? 6 : -6, 0, r.nextBoolean() ? 6 : -6);
		ChaosMod.run(level, l, "summon lightning_bolt " + ChaosMod.n(l.x) + " " + ChaosMod.n(l.y) + " " + ChaosMod.n(l.z));
	}

	private static void halal(ServerPlayer p) {
		ServerLevel level = (ServerLevel) p.level();
		Fx.particles(level, p.position().add(0, 1.2, 0), "minecraft:happy_villager", 0.6, 0.1, 25);
		Fx.soundTo(p, "minecraft:entity.player.levelup", 0.6, 1.6);
		ChaosMod.run(level, p.position(), "effect give " + p.getStringUUID() + " regeneration 6 1 true");
		if (ThreadLocalRandom.current().nextInt(3) == 0) {
			ChaosMod.announce(p, "ХӘЛӘЛ ✓", "приятного аппетита");
			Voice.say(level, p.position(), "halal", "Харам-детектор", "§a", "Хәләл!");
		} else {
			ChaosMod.hint(p, "§a§lХӘЛӘЛ ✓");
		}
	}

	private static void later(int ticks, Runnable r) {
		ChaosMod.later(ticks, r);
	}
}
