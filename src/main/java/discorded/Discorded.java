package discorded;

import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.plugin.java.JavaPlugin;

public class Discorded extends JavaPlugin implements CommandExecutor, TabCompleter {

    private DiscordService discord;
    private BanWatchService banWatch;
    private LinkManager linkManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        linkManager = new LinkManager(this);
        discord = new DiscordService(this, linkManager);
        discord.start();
        Objects.requireNonNull(getCommand("link"))
                .setExecutor(new LinkCommand(this, linkManager));

        LinkEnforcementListener enforcement = new LinkEnforcementListener(this, linkManager);
        getServer().getPluginManager().registerEvents(enforcement, this);

        Objects.requireNonNull(getCommand("linkbypass"))
                .setExecutor(new LinkBypassCommand(enforcement));

        Bukkit.getPluginManager().registerEvents(new MinecraftListener(this, discord), this);
        Objects.requireNonNull(getCommand("discorded")).setExecutor(this);
        Objects.requireNonNull(getCommand("discorded")).setTabCompleter(this);
        //new BanWatchService(this, discord).start(20L * 5);

        banWatch = new BanWatchService(this, discord);
        banWatch.loadState();
        banWatch.start(20L * 5); // every 5s

        if (getConfig().getBoolean("features.startStop", true)) {
            discord.sendServerMessage(getConfig().getString("messages.serverStart", "Server started"));
        }

        DiscordPingCommand cmd = new DiscordPingCommand(this, discord);
        getCommand("dbm").setExecutor(cmd);
        getCommand("dbm").setTabCompleter(cmd);
        linkManager = new LinkManager(this);

        getCommand("link").setExecutor(new LinkCommand(this, linkManager));

        this.getLogger().info("╔═══╗─────────────╔╗────╔╗");
        this.getLogger().info("╚╗╔╗║─────────────║║────║║");
        this.getLogger().info("─║║║╠╦══╦══╦══╦═╦═╝╠══╦═╝║");
        this.getLogger().info("─║║║╠╣══╣╔═╣╔╗║╔╣╔╗║║═╣╔╗║");
        this.getLogger().info("╔╝╚╝║╠══║╚═╣╚╝║║║╚╝║║═╣╚╝║");
        this.getLogger().info("╚═══╩╩══╩══╩══╩╝╚══╩══╩══╝");
        this.getLogger().info("by: Newt_00");
    }

    @Override
    public void onDisable() {
        if (banWatch != null) banWatch.saveState();
        if (discord != null) {
            if (getConfig().getBoolean("features.startStop", true)) {
                discord.sendServerMessage(getConfig().getString("messages.serverStop", "Server stopping"));
            }
            discord.shutdown();
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("discorded.admin")) {
            sender.sendMessage(color(getConfig().getString("command.noPermission", "&cNo permission.")));
            return true;
        }

        if (args.length == 0) {
            sender.sendMessage(color("&e/discorded reload"));
            sender.sendMessage(color("&e/discorded broadcast <message>"));
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "reload" -> {
                reloadConfig();
                discord.reloadFromConfig();
                sender.sendMessage(color(getConfig().getString("command.reloaded", "&aReloaded.")));
                return true;
            }
            case "broadcast" -> {
                if (args.length < 2) {
                    sender.sendMessage(color(getConfig().getString("command.broadcastUsage", "&eUsage: /discorded broadcast <message>")));
                    return true;
                }
                String msg = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
                discord.sendServerMessage(msg);
                sender.sendMessage(color(getConfig().getString("command.broadcastSent", "&aSent.")));
                return true;
            }
            case "primary" -> {
                if (args.length < 2) {
                    sender.sendMessage(color(getConfig().getString("command.broadcastUsage", "&eUsage: /discorded broadcast <message>")));
                    return true;
                }
                String msg = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
                discord.sendServerMessage(msg);
                sender.sendMessage(color(getConfig().getString("command.broadcastSent", "&aSent.")));
                return true;
            }
            default -> {
                sender.sendMessage(color("&e/discorded reload"));
                sender.sendMessage(color("&e/discorded broadcast <message>"));
                return true;
            }
        }
    }

    @Override
    public java.util.List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return java.util.List.of("reload", "broadcast","primary");
        return java.util.List.of();
    }

    public static String color(String s) {
        if (s == null) return "";
        return org.bukkit.ChatColor.translateAlternateColorCodes('&', s);
    }
}
