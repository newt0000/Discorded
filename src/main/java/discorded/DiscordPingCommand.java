package discorded;

import org.bukkit.ChatColor;
import org.bukkit.command.*;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

public final class DiscordPingCommand implements CommandExecutor, TabCompleter {

    private final Discorded plugin;
    private final DiscordService discord;

    public DiscordPingCommand(Discorded plugin, DiscordService discord) {
        this.plugin = plugin;
        this.discord = discord;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("discorded.dbm")) {
            sender.sendMessage(ChatColor.RED + "You don't have permission to use this command.");
            return true;
        }

        if (args.length < 1) {
            sender.sendMessage(ChatColor.RED + "Usage: /dbm <user> [message...]");
            return true;
        }

        if (!discord.isDiscordReady()) {
            sender.sendMessage(ChatColor.RED + "Discord bot isn't ready yet.");
            return true;
        }

        String userKey = args[0];

        String msg = null;
        if (args.length >= 2) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < args.length; i++) {
                if (i > 1) sb.append(' ');
                sb.append(args[i]);
            }
            msg = sb.toString();
        }

        String requestedBy = (sender instanceof Player p) ? p.getName() : "Console";

        Long id = discord.resolveUserIdForDbm(userKey); // see helper below
        if (id == null) {
            sender.sendMessage(ChatColor.RED + "Could not find that Discord user (or relay channel/guildId not set).");
            return true;
        }

        String mention = "<@" + id + ">";

        if (sender instanceof Player p) {
            discord.sendDbmPingAsPlayer(p, mention, msg);
            sender.sendMessage(ChatColor.GREEN + "Sent ping to Discord.");
            return true;
        } else {
            // console fallback (no mc-heads / no player)
            discord.sendServerThumbMessage(mention + (msg == null ? "" : "\n\n" + msg));
            sender.sendMessage(ChatColor.GREEN + "Sent ping to Discord.");
            return true;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("discorded.dbm")) return List.of();
        if (args.length != 1) return List.of();

        String prefix = args[0] == null ? "" : args[0];
        return discord.getMentionableKeysStartingWith(prefix, 20);
    }
}
