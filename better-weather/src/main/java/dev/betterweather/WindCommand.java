package dev.betterweather;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.util.List;

/** /wind <km/h | derecho_force | hurricane_force | off> [n, ne, e ... | degrees | here] */
final class WindCommand {
    private static final List<String> NAMES = List.of("n", "ne", "e", "se", "s", "sw", "w", "nw");

    private WindCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var kmh = Commands.argument("kmh", IntegerArgumentType.integer(0, 600))
                .executes(c -> set(c, Wind.STEADY, IntegerArgumentType.getInteger(c, "kmh"), "here"))
                .then(Commands.argument("direction", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(NAMES, b))
                        .executes(c -> set(c, Wind.STEADY, IntegerArgumentType.getInteger(c, "kmh"),
                                StringArgumentType.getString(c, "direction"))));
        dispatcher.register(Commands.literal("wind").requires(s -> s.hasPermission(2))
                .then(Commands.literal("off").executes(c -> set(c, Wind.STEADY, 0, "n")))
                .then(force("derecho_force", Wind.DERECHO))
                .then(force("hurricane_force", Wind.HURRICANE))
                .then(kmh));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> force(String name, int mode) {
        return Commands.literal(name)
                .executes(c -> set(c, mode, 0, "here"))
                .then(Commands.argument("direction", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(NAMES, b))
                        .executes(c -> set(c, mode, 0, StringArgumentType.getString(c, "direction"))));
    }

    private static float heading(CommandContext<CommandSourceStack> c, String word) throws CommandSyntaxException {
        // "here" is the way you are looking; Minecraft yaw 0 is south
        if (word.equals("here")) return (c.getSource().getRotation().y + 180 + 720) % 360;
        int named = NAMES.indexOf(word);
        if (named >= 0) return named * 45;
        try {
            return Float.parseFloat(word);
        } catch (NumberFormatException e) {
            throw new SimpleCommandExceptionType(Component.literal("Use n, ne, e, se, s, sw, w, nw, here or degrees")).create();
        }
    }

    private static int set(CommandContext<CommandSourceStack> c, int mode, int kmh, String direction)
            throws CommandSyntaxException {
        MinecraftServer server = c.getSource().getServer();
        WeatherData data = WeatherData.get(server);
        boolean wasStorm = data.wind.mode() != Wind.STEADY;
        long now = server.overworld().getGameTime();
        Wind old = data.wind;
        float from = (float) old.steadyAt(now);
        float fromHeading = old.headingAt(now) - (float) Math.sin(now * 0.009) * 6;
        // switching off lets the wind die down where it was blowing
        boolean off = mode == Wind.STEADY && kmh == 0;
        float to = off ? fromHeading : heading(c, direction);
        data.wind = new Wind(mode, kmh, to, now, from, fromHeading);
        data.setDirty();
        Wind.server = data.wind;
        BetterWeather.syncWind(server);
        if (mode == Wind.HURRICANE) WindTicker.weather(server, true);
        else if (mode == Wind.DERECHO) WindTicker.weather(server, false); // dry until after the front
        else if (wasStorm && mode == Wind.STEADY) WindTicker.weather(server, false); // the storm's rain goes with it
        String what = mode == Wind.DERECHO ? "derecho" : mode == Wind.HURRICANE ? "hurricane"
                : kmh == 0 ? "off" : kmh + " km/h";
        c.getSource().sendSuccess(() -> Component.literal("Wind: " + what), true);
        return 1;
    }
}
