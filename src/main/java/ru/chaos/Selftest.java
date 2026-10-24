package ru.chaos;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.mojang.brigadier.CommandDispatcher;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Автотест для сборки (GitHub Actions): при переменной окружения CHAOSMOD_SELFTEST=1 сервер после старта
 * проверяет разбор чата, подсчёт голосов, выбор событий, проклятия, выдачу предметов и все строки предметов
 * через настоящий разбор команд Minecraft, пишет результат в лог и выключается.
 * При CHAOSMOD_TWITCH_TEST=1 дополнительно подключается к живому чату Twitch.
 * В обычной игре ничего не делает.
 */
final class Selftest {

	private static int total;
	private static int fails;

	private Selftest() {}

	static void register() {
		if (System.getenv("CHAOSMOD_SELFTEST") == null) {
			return;
		}
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			try {
				run(server);
			} catch (Throwable t) {
				ChaosMod.LOGGER.error("SELFTEST CRASH", t);
				fails++;
			}
			ChaosMod.LOGGER.info("SELFTEST DONE total={} failures={}", total, fails);
			server.halt(false);
		});
	}

	private static void check(String name, boolean ok) {
		total++;
		if (!ok) {
			fails++;
			ChaosMod.LOGGER.error("SELFTEST FAIL: {}", name);
		}
	}

	private static void run(MinecraftServer server) throws Exception {
		ServerLevel level = server.overworld();
		level.getChunk(0, 0);
		CommandDispatcher<CommandSourceStack> d = server.getCommands().getDispatcher();
		CommandSourceStack src = server.createCommandSourceStack().withLevel(level).withPosition(new Vec3(0.5, 100, 0.5));

		// ---- разбор строк чата ----
		TwitchChat.ChatMessage m = TwitchChat.parse(":viewer1!viewer1@viewer1.tmi.twitch.tv PRIVMSG #rus_landiya :!2");
		check("parse обычного сообщения", m != null && m.user().equals("viewer1") && m.text().equals("!2"));
		m = TwitchChat.parse("@badge-info=;color=#FF0000;display-name=Zrit :zrit!zrit@zrit.tmi.twitch.tv PRIVMSG #rus_landiya :привет: 1 всем");
		check("parse с тегами и двоеточием", m != null && m.user().equals("zrit") && m.text().equals("привет: 1 всем"));
		check("parse PING не сообщение", TwitchChat.parse("PING :tmi.twitch.tv") == null);
		check("parse JOIN не сообщение", TwitchChat.parse(":a!a@a.tmi.twitch.tv JOIN #rus_landiya") == null);
		check("parse null", TwitchChat.parse(null) == null);
		check("голос !1", TwitchChat.voteOf("!1") == 1);
		check("голос 3", TwitchChat.voteOf(" 3 ") == 3);
		check("голос !2", TwitchChat.voteOf("!2") == 2);
		check("не голос !4", TwitchChat.voteOf("!4") == 0);
		check("не голос текст", TwitchChat.voteOf("я за 1") == 0);
		check("не голос пусто", TwitchChat.voteOf("") == 0);
		check("канал очищается", Config.clean("#Rus_Landiya ").equals("rus_landiya"));
		check("плохой канал заменяется", Config.clean("a b!").equals("rus_landiya"));

		// ---- подсчёт голосов ----
		check("победитель по голосам", Votes.winner(new int[] {1, 5, 2}) == 1);
		int w = Votes.winner(new int[] {0, 0, 0});
		check("пустое голосование выбирает случайно", w >= 0 && w < 3);
		int t = Votes.winner(new int[] {3, 3, 1});
		check("ничья из двух", t == 0 || t == 1);

		// ---- события ----
		Set<String> ids = new HashSet<>();
		boolean unique = true;
		for (Events.Event e : Events.ALL) {
			unique &= ids.add(e.id()) && e.weight() > 0 && !e.name().isEmpty();
		}
		check("события: уникальные id и веса", unique && Events.ALL.size() >= 20);
		boolean distinct = true;
		for (int i = 0; i < 200; i++) {
			List<Events.Event> pick = Events.pick(server, 3);
			distinct &= pick.size() == 3 && new HashSet<>(pick).size() == 3;
		}
		check("выбор трёх разных событий", distinct);
		// ---- проклятия ----
		ItemStack pick = new ItemStack(Items.DIAMOND_PICKAXE);
		check("не проклята вначале", !Curses.isCursed(pick));
		Curses.write(pick, Curses.Trait.HEAVY, 2);
		Curses.Curse c = Curses.read(pick);
		check("проклятие записано и читается", c != null && c.trait() == Curses.Trait.HEAVY && c.charges() == 2);
		Curses.write(pick, Curses.Trait.HEAVY, 1);
		check("проклятие перезаписывается без дублей", Curses.read(pick).charges() == 1);
		Curses.clear(pick);
		check("проклятие снимается", !Curses.isCursed(pick));

		// ---- выдача призов ненастоящему игроку ----
		FakePlayer fake = FakePlayer.get(level);
		Gear.reset(fake);
		Set<String> got = new HashSet<>();
		for (int i = 0; i < Gear.totalPieces(); i++) {
			String title = Gear.grantRandom(fake);
			check("выдача предмета " + (i + 1), title != null && got.add(title));
		}
		check("после 8 предметов больше нечего выдавать", Gear.grantRandom(fake) == null && Gear.allGot(fake));
		int named = 0;
		for (int i = 0; i < fake.getInventory().getContainerSize(); i++) {
			ItemStack st = fake.getInventory().getItem(i);
			if (got.contains(st.getHoverName().getString())) {
				named++;
			}
		}
		check("все 8 предметов лежат в инвентаре", named == Gear.totalPieces());
		Gear.reset(fake);

		// ---- строки предметов и команд через настоящий разбор Minecraft ----
		List<String> commands = new ArrayList<>();
		commands.add("setblock 0 100 0 minecraft:chest");
		for (String item : Kit.testItems()) {
			commands.add("item replace block 0 100 0 container.0 with " + item);
		}
		for (int i = 0; i < 4; i++) {
			commands.add("summon item 0 101 0 {Item:" + Kit.foodNbt(i) + "}");
		}
		commands.add(ChaosMod.fireworkCmd(new Vec3(0.5, 101, 0.5), null, false, 20));
		commands.add("bossbar add chaosmod:selftest \"тест\"");
		commands.add("bossbar set chaosmod:selftest name [\"\"," + Fx.colored("!1 ", "yellow", true) + "," + Fx.colored("Тест", "white", true) + "]");
		commands.add("bossbar set chaosmod:selftest color pink");
		commands.add("bossbar set chaosmod:selftest style notched_10");
		commands.add("bossbar set chaosmod:selftest max 100");
		commands.add("bossbar set chaosmod:selftest value 40");
		commands.add("bossbar remove chaosmod:selftest");
		commands.add("summon chicken 0 101 0 {UUID:" + ChaosMod.uuidNbt(java.util.UUID.randomUUID()) + ",Invulnerable:1b,PersistenceRequired:1b,CustomName:\"Ножки\"}");
		commands.add("summon block_display 0 101 0 {block_state:{Name:\"minecraft:bookshelf\"},transformation:{left_rotation:[0f,0f,0f,1f],"
				+ "right_rotation:[0f,0f,0f,1f],scale:[0.9f,0.9f,0.9f],translation:[-0.45f,-0.45f,-0.45f]}}");
		commands.add("summon creeper 0 101 0 {CustomName:\"Подарок от чата\",CustomNameVisible:1b}");
		commands.add("summon sheep 0 101 0 {CustomName:\"jeb_\"}");
		commands.add("time set day");
		commands.add("weather clear");
		commands.add("kill @e[type=!player,x=0,y=100,z=0,distance=..6]");

		for (String cmd : commands) {
			total++;
			try {
				d.execute(cmd, src);
			} catch (Exception e) {
				fails++;
				ChaosMod.LOGGER.error("SELFTEST FAIL: {} -> {}", cmd, e.getMessage());
			}
		}

		// ---- живое подключение к Twitch (по желанию, в сборке не обязательно) ----
		if (System.getenv("CHAOSMOD_TWITCH_TEST") != null) {
			TwitchChat chat = new TwitchChat(Config.channel, msg -> { });
			chat.start();
			boolean ok = chat.awaitReady(25);
			chat.stop();
			ChaosMod.LOGGER.info("TWITCH LIVE {} канал #{}", ok ? "OK" : "FAILED", Config.channel);
		}
	}
}
