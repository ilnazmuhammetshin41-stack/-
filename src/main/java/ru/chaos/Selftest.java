package ru.chaos;

import java.util.ArrayList;
import java.util.List;

import com.mojang.brigadier.CommandDispatcher;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Автотест для сборки (GitHub Actions): при переменной окружения CHAOSMOD_SELFTEST=1 сервер после старта
 * прогоняет все строки предметов и несколько команд мода через настоящий разбор команд Minecraft,
 * пишет результат в лог и выключается. В обычной игре ничего не делает.
 */
final class Selftest {

	private Selftest() {}

	static void register() {
		if (System.getenv("CHAOSMOD_SELFTEST") == null) {
			return;
		}
		ServerLifecycleEvents.SERVER_STARTED.register(Selftest::run);
	}

	private static void run(MinecraftServer server) {
		ServerLevel level = server.overworld();
		level.getChunk(0, 0);
		CommandDispatcher<CommandSourceStack> d = server.getCommands().getDispatcher();
		CommandSourceStack src = server.createCommandSourceStack().withLevel(level).withPosition(new Vec3(0.5, 100, 0.5));
		int fails = 0;
		int total = 0;

		List<String> commands = new ArrayList<>();
		commands.add("setblock 0 100 0 minecraft:chest");
		for (String item : Kit.testItems()) {
			commands.add("item replace block 0 100 0 container.0 with " + item);
		}
		for (int i = 0; i < 4; i++) {
			commands.add("summon item 0 101 0 {Item:" + Halal.food(i) + "}");
		}
		commands.add(ChaosMod.fireworkCmd(new Vec3(0.5, 101, 0.5), null, false, 20));
		commands.add("bossbar add chaosmod:selftest \"тест\"");
		commands.add("bossbar remove chaosmod:selftest");

		for (String c : commands) {
			total++;
			try {
				d.execute(c, src);
			} catch (Exception e) {
				fails++;
				ChaosMod.LOGGER.error("SELFTEST FAIL: {} -> {}", c, e.getMessage());
			}
		}
		// выдача призов Сабантуя игроку (ненастоящему): все 4 этапа, проверяем инвентарь
		total++;
		try {
			FakePlayer fake = FakePlayer.get(level);
			for (int stage = 0; stage < Gear.STAGES; stage++) {
				Gear.giveStage(fake, stage);
			}
			List<String> want = new ArrayList<>(List.of(Gear.PICKAXE, Gear.TUBETEY, Gear.SABLE, Gear.CHABATA, Gear.KAMZUL,
					Gear.CHALBAR, Gear.SHIELD, Gear.BOW));
			boolean obsidian = false;
			boolean flint = false;
			for (int i = 0; i < fake.getInventory().getContainerSize(); i++) {
				ItemStack st = fake.getInventory().getItem(i);
				want.remove(st.getHoverName().getString());
				obsidian |= st.is(Items.OBSIDIAN) && st.getCount() >= 10;
				flint |= st.is(Items.FLINT_AND_STEEL);
			}
			if (!want.isEmpty() || !obsidian || !flint) {
				fails++;
				ChaosMod.LOGGER.error("SELFTEST FAIL: призы не попали в инвентарь, нет: {} obsidian={} flint={}", want, obsidian, flint);
			} else {
				ChaosMod.LOGGER.info("SELFTEST: все призы Сабантуя в инвентаре");
			}
		} catch (Exception e) {
			fails++;
			ChaosMod.LOGGER.error("SELFTEST FAIL: выдача призов", e);
		}
		ChaosMod.LOGGER.info("SELFTEST DONE total={} failures={}", total, fails);
		server.halt(false);
	}
}
