package discorded;

import org.bukkit.ChatColor;
import org.bukkit.command.*;
import org.bukkit.entity.Player;

public final class LinkCommand implements CommandExecutor {

    private final Discorded plugin;
    private final LinkManager links;

    public LinkCommand(Discorded plugin, LinkManager links) {
        this.plugin = plugin;
        this.links = links;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(ChatColor.RED + "Players only.");
            return true;
        }
        if (!links.isLinkingEnabled()) {
            p.sendMessage(ChatColor.RED + "Linking is disabled.");
            return true;
        }

        String code = links.createCode(p.getName());

        p.sendMessage(ChatColor.AQUA + "Discord link code: " + ChatColor.GOLD + code);
        p.sendMessage(ChatColor.GRAY + "In Discord, run: " + ChatColor.WHITE + "/link code:" + code);
        p.sendMessage(ChatColor.DARK_GRAY + "(Code expires soon; generate a new one any time with /link)");
        return true;
    }
}
