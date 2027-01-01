package se.fakemoney;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Purely visual. While enabled, /pay is never sent to the server. */
public class FakeMoney implements ClientModInitializer {
    private static boolean enabled = false;
    private static BigDecimal balance = BigDecimal.ZERO;

    @Override
    public void onInitializeClient() {
        // /fakemoney <amount>  or  /fakemoney off
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
            ClientCommands.literal("fakemoney")
                .then(ClientCommands.literal("off").executes(c -> {
                    enabled = false;
                    c.getSource().sendFeedback(Component.literal(
                        "[FakeMoney] AV. /pay är RIKTIGT igen. Gå ur och in för att se riktiga saldot."));
                    return 1;
                }))
                .then(ClientCommands.argument("amount", StringArgumentType.word()).executes(c -> {
                    BigDecimal value = parse(StringArgumentType.getString(c, "amount"));
                    if (value == null) {
                        c.getSource().sendError(Component.literal("Skriv t.ex. 500, 10k, 2.5m eller 1b"));
                        return 0;
                    }
                    balance = value;
                    enabled = true;
                    c.getSource().sendFeedback(Component.literal("[FakeMoney] PÅ: $" + format(balance)));
                    return 1;
                }))));

        // Returning false stops the command from reaching the server.
        ClientSendMessageEvents.ALLOW_COMMAND.register(command -> {
            if (!enabled) return true;
            String[] p = command.trim().split("\\s+");
            String name = p[0].toLowerCase(Locale.ROOT);
            name = name.substring(name.indexOf(':') + 1); // also catches /plugin:pay
            if (!name.equals("pay")) return true;

            BigDecimal amount = p.length == 3 ? parse(p[2]) : null;
            if (amount == null) {
                say("[FakeMoney] Skriv /pay <namn> <belopp>. Inget skickades.", ChatFormatting.RED);
            } else if (amount.compareTo(balance) > 0) {
                say("[FakeMoney] Inte tillräckligt med låtsaspengar.", ChatFormatting.RED);
            } else {
                balance = balance.subtract(amount);
                paidMessage(p[1], amount);
            }
            return false;
        });

        // /bal replies
        ClientReceiveMessageEvents.MODIFY_GAME.register((message, overlay) -> {
            if (enabled && message.getString().matches("(?i)^(you have|your balance)\\b.*\\$.*")) {
                return Component.literal("You have $" + format(balance)).withStyle(ChatFormatting.GREEN);
            }
            return message;
        });

        ClientTickEvents.END_CLIENT_TICK.register(FakeMoney::updateSidebar);
    }

    /** Rewrites the "Money" line of the sidebar, only in the client's copy. */
    private static void updateSidebar(Minecraft mc) {
        if (!enabled || mc.level == null) return;
        Scoreboard board = mc.level.getScoreboard();
        Objective sidebar = board.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (sidebar == null) return;

        Component line = Component.literal("$ ").withStyle(ChatFormatting.GREEN)
            .append(Component.literal(format(balance)).withStyle(ChatFormatting.WHITE));

        for (PlayerScoreEntry entry : board.listPlayerScores(sidebar)) {
            PlayerTeam team = board.getPlayersTeam(entry.owner());
            if (entry.display() != null) {
                if (isMoney(entry.display().getString())) {
                    board.getOrCreatePlayerScore(ScoreHolder.forNameOnly(entry.owner()), sidebar).display(line);
                    if (team != null) {
                        team.setPlayerPrefix(Component.empty());
                        team.setPlayerSuffix(Component.empty());
                    }
                }
            } else if (team != null && isMoney(team.getPlayerPrefix().getString()
                    + entry.owner() + team.getPlayerSuffix().getString())) {
                team.setPlayerPrefix(Component.empty());
                team.setPlayerSuffix(Component.empty());
                board.getOrCreatePlayerScore(ScoreHolder.forNameOnly(entry.owner()), sidebar).display(line);
            }
        }
    }

    /** Same look as the server's own payment line. */
    private static void paidMessage(String typed, BigDecimal amount) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        var info = mc.getConnection().getPlayerInfoIgnoreCase(typed);
        String name = info == null ? typed : info.getProfile().name();
        mc.player.sendSystemMessage(Component.literal("You paid ").withStyle(ChatFormatting.WHITE)
            .append(Component.literal(name).withStyle(style -> style.withColor(0x3498FF)))
            .append(Component.literal(" $ " + format(amount)).withStyle(ChatFormatting.GREEN)));
    }

    private static boolean isMoney(String s) {
        return s.replaceAll("§.", "").trim().matches("(?i)\\$\\s*[\\d.,]+\\s*[kmbt]?");
    }

    static BigDecimal parse(String s) {
        s = s.toLowerCase(Locale.ROOT).replace(",", "");
        if (!s.matches("\\d{1,15}(\\.\\d{1,4})?[kmbt]?")) return null;
        int zeros = 3 * ("kmbt".indexOf(s.charAt(s.length() - 1)) + 1);
        if (zeros > 0) s = s.substring(0, s.length() - 1);
        return new BigDecimal(s).movePointRight(zeros);
    }

    static String format(BigDecimal v) {
        String[] units = {"", "K", "M", "B", "T"};
        int i = 0;
        BigDecimal thousand = BigDecimal.valueOf(1000);
        while (v.compareTo(thousand) >= 0 && i < units.length - 1) {
            v = v.movePointLeft(3);
            i++;
        }
        return v.setScale(2, RoundingMode.DOWN).stripTrailingZeros().toPlainString() + units[i];
    }

    private static void say(String text, ChatFormatting color) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal(text).withStyle(color));
    }
}
