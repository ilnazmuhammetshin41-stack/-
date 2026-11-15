package ru.watcher;

import java.util.concurrent.ConcurrentLinkedQueue;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

/**
 * Татарочка: спутница стримера. Настроение двигают «+» и «-» зрителей в чате Twitch; имя, задания и обычные команды Майнкрафта
 * принимаются только от владельца канала (один ник) с «!» в начале.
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
						Mood.tick(server, p);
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
			Mood.load(server);
			// убрать шкалы старого алмазного челленджа, если они остались в сохранении
			Util.tryRun(server.overworld(), net.minecraft.world.phys.Vec3.ZERO, "bossbar remove thewatcher:diamonds");
			Util.tryRun(server.overworld(), net.minecraft.world.phys.Vec3.ZERO, "bossbar remove thewatcher:timer");
			if (!Selftest.enabled()) {
				startTwitch();
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			Mood.save(server);
			stopTwitch();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			Util.reset();
			Mood.reset();
		});

		// удар по Татарочке: она сердится
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level instanceof ServerLevel && player instanceof ServerPlayer sp && entity.entityTags().contains(Mood.TAG)) {
				Mood.hit(sp);
				return InteractionResult.SUCCESS;
			}
			return InteractionResult.PASS;
		});

		// ПКМ по Татарочке: отдать предмет из руки (факелы, еда, цветы, алмаз) или открыть окно заданий
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level instanceof ServerLevel && player instanceof ServerPlayer sp && hand == InteractionHand.MAIN_HAND
					&& entity.entityTags().contains(Mood.TAG) && Companion.interact(sp, sp.getItemInHand(hand))) {
				return InteractionResult.SUCCESS;
			}
			return InteractionResult.PASS;
		});

		// обычный чат игры: «+»/«-» двигают настроение, «!команда» работает как из Twitch
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
			String text = message.decoratedContent().getString().trim();
			if (Mood.vote(sender.getName().getString(), text)) {
				return true;
			}
			if (!text.startsWith("!")) {
				return true;
			}
			String body = text.substring(1);
			String res = Control.execute(((ServerLevel) sender.level()).getServer(), sender, body);
			if (res != null && !res.isEmpty()) {
				Util.chat(sender, "§7" + res);
			}
			return false;
		});

		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) -> Cmds.register(dispatcher));
	}

	/** Сообщение из Twitch: «+» и «-» от любого зрителя двигают настроение, команда действует только от владельца канала с «!». */
	static void onChat(MinecraftServer server, TwitchChat.ChatMessage m) {
		if (Mood.vote(m.user(), m.text())) {
			return;
		}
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
