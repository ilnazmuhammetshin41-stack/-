package ru.watcher;

import com.mojang.brigadier.arguments.IntegerArgumentType;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * The Watcher: медленный хоррор для одиночной игры.
 * Только ванильные ассеты: звуки, частицы и энтити, ничего ставить в ресурс-пак не нужно.
 */
public class Watcher implements ModInitializer {

	@Override
	public void onInitialize() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			Util.now++;
			Util.runTasks();
			Dread.tick(server);
		});

		// Остатки Наблюдателя из прошлой сессии убираем
		ServerLifecycleEvents.SERVER_STARTED.register(Watcher::killFigures);
		ServerLifecycleEvents.SERVER_STOPPING.register(Watcher::killFigures);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			Util.reset();
			Dread.reset();
		});

		// Команды для проверки (в одиночке без читов они тоже работают)
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
				dispatcher.register(Commands.literal("watcher")
						.then(Commands.literal("stage")
								.then(Commands.argument("n", IntegerArgumentType.integer(0, 3))
										.executes(ctx -> {
											ServerPlayer p = ctx.getSource().getPlayerOrException();
											int n = IntegerArgumentType.getInteger(ctx, "n");
											Dread.forceStage(p, n);
											info(p, "Стадия: " + n);
											return 1;
										})))
						.then(Commands.literal("event").executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayerOrException();
							Dread.forceEvent(p);
							return 1;
						}))
						.then(Commands.literal("figure").executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayerOrException();
							boolean ok = Dread.forceFigure(p);
							info(p, ok ? "Он где-то там." : "Не нашлось тёмного места. Встань в темноте или пещере.");
							return 1;
						}))
						.then(Commands.literal("off").executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayerOrException();
							Dread.disable(p);
							info(p, "Он ушёл. Пока.");
							return 1;
						}))));
	}

	private static void killFigures(MinecraftServer server) {
		ServerLevel overworld = server.overworld();
		Util.run(overworld, Vec3.ZERO, "kill @e[tag=" + Figure.TAG + "]");
	}

	private static void info(ServerPlayer p, String text) {
		p.displayClientMessage(Component.literal(text), true);
	}
}
