package com.example.opp;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class OpponentHighlight implements ClientModInitializer {
    private final Set<String> opponents = new LinkedHashSet<>();
    // Guesses at the match messages; editable in config/opponent-highlight.properties
    private Pattern start = Pattern.compile("(?i)^\\W*opponents?\\s*:\\s*(.+)$");
    private Pattern end = Pattern.compile("(?i)^\\W*(match results|winner\\s*:).*");

    @Override
    public void onInitializeClient() {
        loadConfig();

        ClientReceiveMessageEvents.MODIFY_GAME.register((message, overlay) -> {
            if (overlay || !onMinemen()) return message;
            String text = ChatFormatting.stripFormatting(message.getString());

            boolean highlight = isFromOpponent(text);
            if (!highlight) {
                for (String line : text.split("\n")) {
                    Matcher m = start.matcher(line.trim());
                    if (m.matches()) {
                        opponents.clear();
                        // Drop bracketed extras such as ping or elo
                        String names = m.group(1).replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]", "");
                        for (String n : names.split("[,\\s]+")) {
                            if (n.matches("\\w{3,16}")) opponents.add(n);
                        }
                    } else if (end.matcher(line.trim()).matches()) {
                        opponents.clear();
                    }
                }
                return message;
            }
            return Component.literal("\u25B6 ").withStyle(ChatFormatting.RED, ChatFormatting.BOLD)
                    .append(Component.literal(text).withStyle(s -> s.withColor(ChatFormatting.YELLOW).withBold(false)));
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> opponents.clear());

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
            ClientCommands.literal("opp")
                .then(ClientCommands.literal("clear").executes(c -> {
                    opponents.clear();
                    c.getSource().sendFeedback(Component.literal("Opponent cleared"));
                    return 1;
                }))
                .then(ClientCommands.argument("name", StringArgumentType.word()).executes(c -> {
                    opponents.clear();
                    opponents.add(StringArgumentType.getString(c, "name"));
                    c.getSource().sendFeedback(Component.literal("Highlighting " + opponents));
                    return 1;
                }))));
    }

    /** True if an opponent's name appears before the chat separator. */
    private boolean isFromOpponent(String text) {
        int colon = text.indexOf(':');
        int arrow = text.indexOf('\u00BB');
        int cut = colon < 0 ? arrow : arrow < 0 ? colon : Math.min(colon, arrow);
        if (cut < 0) return false;
        String sender = text.substring(0, cut);
        for (String name : opponents) {
            if (Pattern.compile("(?i)(?<!\\w)" + Pattern.quote(name) + "(?!\\w)").matcher(sender).find()) return true;
        }
        return false;
    }

    private static boolean onMinemen() {
        ServerData server = Minecraft.getInstance().getCurrentServer();
        if (server == null) return false;
        String host = server.ip.toLowerCase(Locale.ROOT).split(":")[0].replaceAll("\\.$", "");
        return host.equals("minemen.club") || host.endsWith(".minemen.club");
    }

    private void loadConfig() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("opponent-highlight.properties");
        Properties p = new Properties();
        try {
            if (Files.exists(file)) {
                try (Reader r = Files.newBufferedReader(file)) { p.load(r); }
                start = Pattern.compile(p.getProperty("start", start.pattern()));
                end = Pattern.compile(p.getProperty("end", end.pattern()));
            } else {
                p.setProperty("start", start.pattern());
                p.setProperty("end", end.pattern());
                try (Writer w = Files.newBufferedWriter(file)) { p.store(w, "Match message patterns"); }
            }
        } catch (Exception e) {
            System.err.println("[opponent-highlight] bad config: " + e.getMessage());
        }
    }
}
