package discorded;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.*;

import java.util.UUID;

public final class LinkBypassCommand implements CommandExecutor {

    private final LinkEnforcementListener enforcement;

    public LinkBypassCommand(LinkEnforcementListener enforcement) {
        this.enforcement = enforcement;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("discorded.forcelink.admin")) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }

        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "Usage: /linkbypass <add|remove|status> <player>");
            return true;
        }

        String mode = args[0].toLowerCase();
        String name = args[1];

        OfflinePlayer op = Bukkit.getOfflinePlayer(name);
        UUID uuid = op.getUniqueId();

        if (uuid == null) {
            sender.sendMessage(ChatColor.RED + "Could not resolve that player.");
            return true;
        }

        switch (mode) {
            case "add" -> {
                enforcement.setBypassed(uuid, true);
                sender.sendMessage(ChatColor.GREEN + "Bypass added for " + name + ".");
            }
            case "remove" -> {
                enforcement.setBypassed(uuid, false);
                sender.sendMessage(ChatColor.YELLOW + "Bypass removed for " + name + ".");
            }
            case "status" -> {
                boolean b = enforcement.isBypassed(uuid);
                sender.sendMessage(ChatColor.AQUA + name + " bypass: " + (b ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF"));
            }
            default -> sender.sendMessage(ChatColor.RED + "Usage: /linkbypass <add|remove|status> <player>");
        }

        return true;
    }
}
