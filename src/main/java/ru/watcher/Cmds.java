package ru.watcher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/**
 * Игровые команды со слэшем: отдельные /scene, /whisper, /scare ... с подсказками по Tab,
 * и общая /watcher (она же /wt) для всех остальных.
 */
final class Cmds {

	/** Подсказки для первого слова после команды. */
	static final Map<String, List<String>> OPTIONS = new LinkedHashMap<>();

	/** Команды, которые доступны отдельно, сразу после слэша. */
	static final String[] TOP = {"scene", "scare", "whisper", "voice", "fx", "event", "cave", "eye", "boss", "ending", "die",
			"all", "stage", "heart", "figure", "coords"};

	/** Всё, что понимает /watcher. */
	static final List<String> EVERYTHING = new ArrayList<>(List.of(TOP));

	static {
		OPTIONS.put("scene", List.of("0", "1", "2", "3", "4", "5", "6", "all", "final"));
		OPTIONS.put("scare", List.of("phone", "face", "figure", "turn", "random", "all"));
		OPTIONS.put("whisper", List.of("1", "2", "3", "4", "5", "6", "ruslan", "all"));
		List<String> voices = new ArrayList<>();
		voices.add("all");
		voices.addAll(Lines.ALL.keySet());
		OPTIONS.put("voice", voices);
		List<String> fx = new ArrayList<>();
		fx.add("all");
		fx.addAll(Lines.FX.keySet());
		OPTIONS.put("fx", fx);
		List<String> events = new ArrayList<>();
		events.add("all");
		events.addAll(List.of(Ambient.NAMES.split(" ")));
		OPTIONS.put("event", events);
		OPTIONS.put("cave", List.of("build", "tp", "start", "pressure", "status"));
		OPTIONS.put("eye", List.of("1", "2", "3"));
		OPTIONS.put("coords", List.of("eyes"));
		OPTIONS.put("stage", List.of("0", "1", "2", "3"));
		OPTIONS.put("heart", List.of("0.3", "0.6", "0.9", "1"));
		OPTIONS.put("phase", List.of("0", "1", "2", "3", "4"));
		EVERYTHING.addAll(List.of("status", "help", "phase", "field", "reset", "off", "on", "turn", "scenes"));
	}

	private Cmds() {}

	static void register(CommandDispatcher<CommandSourceStack> d) {
		for (String name : TOP) {
			final String cmd = name;
			d.register(Commands.literal(cmd)
					.executes(ctx -> run(ctx.getSource(), cmd))
					.then(Commands.argument("args", StringArgumentType.greedyString())
							.suggests((ctx, b) -> suggestArgs(cmd, b))
							.executes(ctx -> run(ctx.getSource(), cmd + " " + StringArgumentType.getString(ctx, "args")))));
		}
		for (String name : new String[] {"watcher", "wt"}) {
			d.register(Commands.literal(name)
					.executes(ctx -> run(ctx.getSource(), "help"))
					.then(Commands.argument("cmd", StringArgumentType.greedyString())
							.suggests((ctx, b) -> suggestAny(b))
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

	private static CompletableFuture<Suggestions> suggestArgs(String cmd, SuggestionsBuilder b) {
		String rem = b.getRemaining().toLowerCase();
		if (rem.indexOf(' ') < 0) {
			for (String o : OPTIONS.getOrDefault(cmd, List.of())) {
				if (o.toLowerCase().startsWith(rem)) {
					b.suggest(o);
				}
			}
		}
		return b.buildFuture();
	}

	private static CompletableFuture<Suggestions> suggestAny(SuggestionsBuilder b) {
		String rem = b.getRemaining();
		int sp = rem.indexOf(' ');
		if (sp < 0) {
			for (String n : EVERYTHING) {
				if (n.startsWith(rem.toLowerCase())) {
					b.suggest(n);
				}
			}
			return b.buildFuture();
		}
		String first = rem.substring(0, sp).toLowerCase();
		SuggestionsBuilder b2 = b.createOffset(b.getStart() + sp + 1);
		String rest = b2.getRemaining().toLowerCase();
		if (rest.indexOf(' ') < 0) {
			for (String o : OPTIONS.getOrDefault(first, List.of())) {
				if (o.toLowerCase().startsWith(rest)) {
					b2.suggest(o);
				}
			}
		}
		return b2.buildFuture();
	}
}
