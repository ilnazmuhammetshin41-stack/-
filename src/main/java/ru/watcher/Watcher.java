package ru.watcher;

import java.util.concurrent.ConcurrentLinkedQueue;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.Vec3;

/**
 * «Соломенное сердце»: продолжение истории Пугала. Глава 1 «Поле, которое помнит».
 * Команды стримера: /wt ... в игре и !... из чата Twitch (только от одного ника). Голосование «да»/«нет» за подсказку
 * Луны и награды за баллы канала работают у всех зрителей.
 */
public class Watcher implements ModInitializer {

	/** Сообщения из Twitch, которые разбирает главный поток сервера. */
	static final ConcurrentLinkedQueue<TwitchChat.ChatMessage> CHAT = new ConcurrentLinkedQueue<>();
	private static TwitchChat twitch;

	@Override
	public void onInitialize() {
		Config.load();
		Rewards.load();
		World.register();
		Selftest.register();

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			Util.now++;
			Util.runTasks();
			Builder.tick();
			Cine.tick();
			Ch1.tick(server);
			TwitchChat.ChatMessage m;
			int handled = 0;
			while (handled++ < 400 && (m = CHAT.poll()) != null) {
				onChat(server, m);
			}
			if (Util.now % 1200 == 0) {
				World.applyRules(server);
				Viewers.save(server);
			}
		});

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			Story.load(server);
			Viewers.load(server);
			World.applyRules(server);
			cleanup(server);
			if (!Selftest.enabled()) {
				startTwitch();
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			for (ServerPlayer p : server.getPlayerList().getPlayers()) {
				Cine.abort(p);
			}
			Overlay.restoreAll(server);
			Story.save(server);
			Viewers.save(server);
			stopTwitch();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			Util.reset();
			Cine.reset();
			Ch1.reset();
			Gaze.reset();
			Builder.reset();
			Rewards.clear();
		});

		// правая кнопка по сущностям (колодец, обереги, столбы, кукла) и по рычагам мельницы
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level instanceof ServerLevel && player instanceof ServerPlayer sp && Ch1.onUse(sp, entity)) {
				return InteractionResult.SUCCESS;
			}
			return InteractionResult.PASS;
		});
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level instanceof ServerLevel && player instanceof ServerPlayer sp && Ch1.onAttack(sp, entity)) {
				return InteractionResult.SUCCESS;
			}
			return InteractionResult.PASS;
		});
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (level instanceof ServerLevel && player instanceof ServerPlayer sp) {
				Ch1.onUseBlock(sp, hit.getBlockPos());
			}
			return InteractionResult.PASS;
		});

		// те же команды из игрового чата: напиши !status (без слэша), а «да»/«нет» в игровом чате тоже голос
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
			String text = message.decoratedContent().getString().trim();
			Boolean v = Hints.parse(text);
			if (v != null) {
				Hints.vote(sender.getName().getString().toLowerCase(), sender.getName().getString(), v);
				return true;
			}
			if (!text.startsWith("!")) {
				return true;
			}
			String body = text.substring(1);
			String res = Control.execute(((ServerLevel) sender.level()).getServer(), sender, body);
			if (Control.show(body, res)) {
				Util.chat(sender, "§7" + res);
			}
			return false;
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) -> Cmds.register(dispatcher));
	}

	/** Сообщение из Twitch: покупка за баллы, голос «да»/«нет» (все зрители) или команда (только владелец). */
	static void onChat(MinecraftServer server, TwitchChat.ChatMessage m) {
		Viewers.message(m.user(), m.display());
		if (!m.rewardId().isEmpty()) {
			Rewards.add(m.user(), m.display(), m.rewardId());
			return;
		}
		Boolean v = Hints.parse(m.text());
		if (v != null) {
			Hints.vote(m.user(), m.display(), v);
			return;
		}
		if (accepts(m)) {
			Control.fromTwitch(server, m.text());
		}
	}

	/** Убрать остатки прошлой сессии: камеры кино, полосы босса и подсказки. */
	static void cleanup(MinecraftServer server) {
		ServerLevel l = server.overworld();
		Vec3 at = Vec3.ZERO;
		Util.tryRun(l, at, "kill @e[tag=wt_cam]");
		Util.tryRun(l, at, "bossbar remove thewatcher:boss");
		Util.tryRun(l, at, "bossbar remove " + Hints.BAR);
	}

	private static void startTwitch() {
		if (!Config.twitch) {
			return;
		}
		stopTwitch();
		twitch = new TwitchChat(Config.channel, CHAT::add);
		twitch.start();
	}

	/** Команды принимаются только от одного ника (отправителя ставит сам Twitch) и только если начинаются с «!». */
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
