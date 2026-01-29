package discorded;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.event.player.AsyncPlayerChatEvent;


import java.io.File;
import java.io.IOException;
import java.util.*;

public final class LinkEnforcementListener implements Listener {

    private final JavaPlugin plugin;
    private final LinkManager linkManager;

    private final File bypassFile;
    private YamlConfiguration bypassYml;

    // store UUIDs of bypassed players (permanent)
    private final Set<UUID> bypass = new HashSet<>();

    // allowed commands while locked (lowercase, without leading /)
    private final Set<String> allowedCommands = Set.of("link", "discord", "help", "dblink");

    public LinkEnforcementListener(JavaPlugin plugin, LinkManager linkManager) {
        this.plugin = plugin;
        this.linkManager = linkManager;

        this.bypassFile = new File(plugin.getDataFolder(), "link_bypass.yml");
        loadBypass();
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        if (!isLocked(p)) return;

        e.setCancelled(true);

        // Chat event is async; schedule message/sound on main thread
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || !isLocked(p)) return;

            p.sendMessage(ChatColor.RED + "You must link your Discord to chat.");
            p.sendMessage(ChatColor.YELLOW + "Run " + ChatColor.GOLD + "/dblink" + ChatColor.YELLOW
                    + " in Minecraft, then in Discord use the " + ChatColor.GOLD + "/link" + ChatColor.YELLOW
                    + " command with your code.");
            p.sendMessage(ChatColor.DARK_AQUA + "use command " + ChatColor.GOLD + "/discord " + ChatColor.DARK_AQUA + " to join the discord if you havent already.");
            p.sendMessage(ChatColor.GRAY + "Allowed commands until linked: /dblink /discord /help");
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 0.9f);
        });
    }

    public void loadBypass() {
        if (!plugin.getDataFolder().exists()) {
            //noinspection ResultOfMethodCallIgnored
            plugin.getDataFolder().mkdirs();
        }

        bypassYml = bypassFile.exists()
                ? YamlConfiguration.loadConfiguration(bypassFile)
                : new YamlConfiguration();

        bypass.clear();

        List<String> list = bypassYml.getStringList("bypass");
        for (String s : list) {
            try {
                bypass.add(UUID.fromString(s));
            } catch (Exception ignored) {}
        }
    }

    public void saveBypass() {
        bypassYml.set("bypass", bypass.stream().map(UUID::toString).toList());
        try {
            bypassYml.save(bypassFile);
        } catch (IOException e) {
            plugin.getLogger().warning("[Discorded] Failed to save link_bypass.yml: " + e.getMessage());
        }
    }

    public boolean isBypassed(UUID uuid) {
        return bypass.contains(uuid);
    }

    public boolean setBypassed(UUID uuid, boolean value) {
        boolean changed;
        if (value) changed = bypass.add(uuid);
        else changed = bypass.remove(uuid);

        if (changed) saveBypass();
        return changed;
    }

    private boolean isEnforcementEnabled() {
        return plugin.getConfig().getBoolean("features.forceLinking", true);
    }

    private boolean isLocked(Player p) {
        if (!isEnforcementEnabled()) return false;
        if (p.hasPermission("discorded.forcelink.bypass")) return false; // staff bypass permission
        if (isBypassed(p.getUniqueId())) return false;

        // if not linked, locked
        return !linkManager.isMcLinked(p.getName());
    }

    private void sendLockMessage(Player p) {
        p.sendMessage(ChatColor.RED + "You must link your Discord to play.");
        p.sendMessage(ChatColor.YELLOW + "Run " + ChatColor.GOLD + "/dblink" + ChatColor.YELLOW + " in Minecraft, then in Discord run the " +
                ChatColor.GOLD + "/link" + ChatColor.YELLOW + " command with your code.");
        p.sendMessage(ChatColor.DARK_AQUA + "use command " + ChatColor.GOLD + "/discord " + ChatColor.DARK_AQUA + " to join the discord if you havent already.");
        p.sendMessage(ChatColor.GRAY + "Allowed commands until linked: /link /discord /help");
    }

    // --------------------
    // Join / Quit
    // --------------------
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (isLocked(p)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && isLocked(p)) {
                    sendLockMessage(p);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 0.8f);
                }
            }, 10L);
        }
    }

    // --------------------
    // Movement block
    // --------------------
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!isLocked(p)) return;

        // allow looking around, block position changes
        if (e.getFrom().getX() != e.getTo().getX()
                || e.getFrom().getY() != e.getTo().getY()
                || e.getFrom().getZ() != e.getTo().getZ()) {
            e.setTo(e.getFrom());
        }
    }

    // --------------------
    // Interaction blocks
    // --------------------
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (isLocked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (isLocked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (isLocked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (isLocked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(PlayerAttemptPickupItemEvent e) {
        if (isLocked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventory(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p && isLocked(p)) e.setCancelled(true);
    }

    // --------------------
    // Command whitelist
    // --------------------
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (!isLocked(p)) return;

        String msg = e.getMessage();
        if (msg == null) return;

        String raw = msg.trim();
        if (raw.startsWith("/")) raw = raw.substring(1);

        String base = raw.split("\\s+")[0].toLowerCase(Locale.ROOT);

        // allow plugin namespaces like "discorded:link"
        if (base.contains(":")) base = base.substring(base.indexOf(':') + 1);

        if (!allowedCommands.contains(base)) {
            e.setCancelled(true);
            sendLockMessage(p);
        }
    }
}
