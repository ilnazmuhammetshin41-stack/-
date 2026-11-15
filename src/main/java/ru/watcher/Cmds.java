package ru.watcher;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/** Игровая команда со слэшем: /wt команда (то же, что «!команда» в чате). Кнопки окна заданий тоже вызывают её. */
final class Cmds {

	static final List<String> NAMES = List.of("помощь", "тат", "имя", "настроение", "18", "стрим", "стой", "защищай", "готовь", "ешь", "копай", "иди",
			"свети", "не-свети", "состояние");

	private Cmds() {}

	static void register(CommandDispatcher<CommandSourceStack> d) {
		for (String name : new String[] {"wt", "watcher"}) {
			d.register(Commands.literal(name)
					.executes(ctx -> run(ctx.getSource(), "help"))
					.then(Commands.argument("cmd", StringArgumentType.greedyString())
							.suggests((ctx, b) -> suggest(b))
							.executes(ctx -> run(ctx.getSource(), StringArgumentType.getString(ctx, "cmd")))));
		}
	}

	private static int run(CommandSourceStack src, String body) throws CommandSyntaxException {
		ServerPlayer p = src.getPlayerOrException();
		String res = Control.execute(src.getServer(), p, body);
		if (res != null && !res.isEmpty()) {
			Util.chat(p, "§7" + res);
		}
		return 1;
	}

	private static CompletableFuture<Suggestions> suggest(SuggestionsBuilder b) {
		String rem = b.getRemaining().toLowerCase();
		if (rem.indexOf(' ') < 0) {
			for (String n : NAMES) {
				if (n.startsWith(rem)) {
					b.suggest(n);
				}
			}
		}
		return b.buildFuture();
	}
}
