package ru.watcher;

import java.util.concurrent.ConcurrentLinkedQueue;

import com.mojang.brigadier.arguments.StringArgumentType;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Watcher: хоррор про Пугало. Работает в одиночной игре на ванильных ассетах плюс звуки и картинки из мода.
 * Команды: /watcher ... в игре и !... из чата Twitch (только от одного ника).
 */
public class Watcher implements ModInitializer {

	/** Сообщения из Twitch, которые разбирает главный поток сервера. */
	static final ConcurrentLinkedQueue<String> CHAT = new ConcurrentLinkedQueue<>();
	private static TwitchChat twitch;

	@Override
	public void onInitialize() {
		Config.load();
		World.register();
		Selftest.register();

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			Util.now++;
			Util.runTasks();
			Dread.tick(server);
			if (Util.now % 1200 == 0) {
				World.applyRules(server);
			}
			String msg;
			int handled = 0;
			while (handled++ < 5 && (msg = CHAT.poll()) != null) {
				Control.fromTwitch(server, msg);
			}
		});

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			Quest.load(server);
			World.dayScene = Quest.phase == 0;           // новая игра начинается днём
			World.applyRules(server);
			cleanup(server);
			if (!Selftest.enabled()) {
				startTwitch();
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			Quest.save(server);
			cleanup(server);
			stopTwitch();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			Util.reset();
			Dread.reset();
			Cut.reset();
			Boss.reset();
		});

		// удары по Глазам в пещере
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level instanceof ServerLevel && player instanceof ServerPlayer sp && entity.entityTags().contains("watcher_eye_hit")) {
				Cave.hit(sp, entity);
			}
			return InteractionResult.PASS;
		});

		// те же команды из игрового чата: напиши !scene 1 (без слэша), если /watcher по какой-то причине не работает
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
			String text = message.decoratedContent().getString().trim();
			if (!text.startsWith("!")) {
				return true;
			}
			String res = Control.execute(((ServerLevel) sender.level()).getServer(), sender, text.substring(1));
			if (res != null && !res.isEmpty()) {
				Util.chat(sender, "§7" + res);
			}
			return false;
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) -> {
			for (String name : new String[] {"watcher", "wt"}) {
				dispatcher.register(Commands.literal(name)
						.executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayerOrException();
							Util.chat(p, Control.HELP);
							return 1;
						})
						.then(Commands.argument("cmd", StringArgumentType.greedyString()).executes(ctx -> {
							ServerPlayer p = ctx.getSource().getPlayerOrException();
							String res = Control.execute(ctx.getSource().getServer(), p, StringArgumentType.getString(ctx, "cmd"));
							if (res != null && !res.isEmpty()) {
								Util.chat(p, "§7" + res);
							}
							return 1;
						})));
			}
		});
	}

	/** Убрать остатки прошлой сессии: актёры, фигуры, замороженные звери, шкала босса. */
	static void cleanup(MinecraftServer server) {
		ServerLevel l = server.overworld();
		Vec3 at = Vec3.ZERO;
		Util.tryRun(l, at, "kill @e[tag=watcher_figure]");
		Util.tryRun(l, at, "kill @e[tag=watcher_actor]");
		Util.tryRun(l, at, "kill @e[tag=watcher_boss]");
		Util.tryRun(l, at, "execute as @e[tag=watcher_froze] run data merge entity @s {NoAI:0b}");
		Util.tryRun(l, at, "tag @e[tag=watcher_froze] remove watcher_froze");
		Util.tryRun(l, at, "bossbar remove thewatcher:boss");
	}

	private static void startTwitch() {
		if (!Config.twitch) {
			return;
		}
		stopTwitch();
		twitch = new TwitchChat(Config.channel, m -> {
			if (accepts(m)) {
				CHAT.add(m.text());
			}
		});
		twitch.start();
	}

	/** Команда принимается только от одного ника (отправителя ставит сам Twitch) и только если начинается с «!». */
	static boolean accepts(TwitchChat.ChatMessage m) {
		return m.user().equalsIgnoreCase(Config.owner) && m.text().startsWith("!");
	}

	private static void stopTwitch() {
		if (twitch != null) {
			twitch.stop();
			twitch = null;
		}
	}
}
