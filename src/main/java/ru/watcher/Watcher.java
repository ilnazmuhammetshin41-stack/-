package ru.watcher;

import java.util.concurrent.ConcurrentLinkedQueue;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Алмазный челлендж. Игрок получает зачарованную алмазную экипировку, отвечает в чате, сколько алмазов добыть и за сколько
 * минут, и копает. Скримеры и команды из Twitch работают только для владельца канала (один ник).
 */
public class Watcher implements ModInitializer {

	/** Сообщения из Twitch, которые разбирает главный поток сервера. */
	static final ConcurrentLinkedQueue<TwitchChat.ChatMessage> CHAT = new ConcurrentLinkedQueue<>();
	private static TwitchChat twitch;

	@Override
	public void onInitialize() {
		Config.load();
		Selftest.register();

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			Util.now++;
			Util.runTasks();
			if (!Selftest.enabled()) {
				for (ServerPlayer p : server.getPlayerList().getPlayers()) {
					if (!(p instanceof FakePlayer)) {
						Challenge.tick(server, p);
						break;
					}
				}
			}
			TwitchChat.ChatMessage m;
			int handled = 0;
			while (handled++ < 200 && (m = CHAT.poll()) != null) {
				onChat(server, m);
			}
		});

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			Challenge.load(server);
			Util.tryRun(server.overworld(), net.minecraft.world.phys.Vec3.ZERO, "bossbar remove " + Challenge.BAR);
			Util.tryRun(server.overworld(), net.minecraft.world.phys.Vec3.ZERO, "bossbar remove " + Challenge.TBAR);
			if (!Selftest.enabled()) {
				startTwitch();
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			Overlay.restoreAll(server);
			Challenge.save(server);
			stopTwitch();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			Util.reset();
			Challenge.reset();
		});

		// ответы на вопросы челленджа в обычном чате игры (число алмазов и минут), «!команда» работает как раньше
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
			String text = message.decoratedContent().getString().trim();
			if (Challenge.waiting() && !text.startsWith("!") && (Challenge.number(text) != null || Challenge.noLimit(text)
					|| !text.isEmpty())) {
				String r = Challenge.answer(sender, text);
				if (r != null && !r.isEmpty()) {
					Util.chat(sender, "§7" + r);
				}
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

	/** Сообщение из Twitch: действует только команда владельца канала с «!». Остальные зрители ничего не меняют. */
	static void onChat(MinecraftServer server, TwitchChat.ChatMessage m) {
		if (accepts(m)) {
			Control.fromTwitch(server, m.text());
		}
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
