package discorded;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.BanEntry;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.EventPriority;



public class MinecraftListener implements Listener {

    private final Discorded plugin;
    private final DiscordService discord;

    public MinecraftListener(Discorded plugin, DiscordService discord) {
        this.plugin = plugin;
        this.discord = discord;
    }
    @EventHandler
    public void onKick(PlayerKickEvent event) {
        if (!plugin.getConfig().getBoolean("features.kickMessages", true)) return;
        String playerName = event.getPlayer().getName();

        String reason = PlainTextComponentSerializer.plainText()
                .serialize(event.reason());

        String msg = ":foot: " + playerName + " was kicked\nReason: " + reason;

        discord.sendServerMessage( msg);
    }
    @EventHandler
    public void onBanCommand(PlayerCommandPreprocessEvent event) {
        if (!plugin.getConfig().getBoolean("features.banMessages", true)) return;
        String msg = event.getMessage().toLowerCase();

        if (!msg.startsWith("/ban ")) return;

        String admin = event.getPlayer().getName();

        // /ban <player> [reason...]
        String[] parts = event.getMessage().split(" ", 3);
        if (parts.length < 2) return;

        String target = parts[1];
        String reason = (parts.length >= 3) ? parts[2] : "No reason provided";

        String out = "# :hammer: \n*" + target + "* was banned\nReason: *" + reason + "*\nAdmin: *" + admin + "*";

        discord.sendServerMessage(out);
    }
    @EventHandler
    public void onPardon(PlayerCommandPreprocessEvent event) {
        if (!plugin.getConfig().getBoolean("features.banMessages", true)) return;
        String msg = event.getMessage().toLowerCase();

        if (!msg.startsWith("/pardon")) return;

        String admin = event.getPlayer().getName();

        // /pardon <player>
        String[] parts = event.getMessage().split(" ", 2);
        if (parts.length <1 ) return;

        String target = parts[1];

        String out = "# :heart: \n*" + target + "* was pardoned\nAdmin: *" + admin + "*";

        discord.sendServerMessage(out);
    }
    @EventHandler
    public void onChat(AsyncChatEvent event) {
        if (!plugin.getConfig().getBoolean("features.relayChat", true)) return;

        String msg = PlainTextComponentSerializer.plainText().serialize(event.message());
        discord.sendPlayerChat(event.getPlayer(), msg);
    }

    @EventHandler
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        if (!discord.isAdvancementsEnabled()) return;

        var adv = event.getAdvancement();

        // optional: avoid recipe spam
        String key = adv.getKey().getKey();
        if (key.startsWith("recipes/")) return;

        // Paper 1.21+ display type
        var display = adv.getDisplay();
        if (display == null) return;

        Component titleComponent = display.displayName();
        String title = PlainTextComponentSerializer.plainText().serialize(titleComponent);

        discord.sendAdvancement(event.getPlayer().getName(), title);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        if (!plugin.getConfig().getBoolean("features.joinLeave", true)) return;

        String msg = event.getJoinMessage();
        Player p = event.getPlayer();

        if (msg == null || msg.isBlank()) {
            msg = event.getPlayer().getName() + " joined the game";
        }

        discord.sendPlayerChat(p,":arrow_right: " + msg);
    }
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        if (!plugin.getConfig().getBoolean("features.joinLeave", true)) return;

        String msg = event.getQuitMessage();
        Player p = event.getPlayer();

        if (msg == null || msg.isBlank()) {
            msg = event.getPlayer().getName() + " left the game";
        }

        discord.sendPlayerChat(p,":arrow_left: " + msg);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        if (!plugin.getConfig().getBoolean("features.deathMessages", true)) return;

        // Paper (Adventure) message (can be null)
        Component comp = event.deathMessage();
        String msg = null;

        if (comp != null) {
            msg = PlainTextComponentSerializer.plainText().serialize(comp);
        }

        // Bukkit legacy string fallback (also can be null depending on server/plugins)
        if (msg == null || msg.isBlank()) {
            String legacy = event.getDeathMessage();
            if (legacy != null && !legacy.isBlank()) {
                msg = legacy;
            }
        }

        // Last resort fallback so you ALWAYS get something
        if (msg == null || msg.isBlank()) {
            msg = event.getEntity().getName() + " died.";
        }
        plugin.getLogger().info("[Discorded] Death captured: " + msg);

        discord.sendServerMessage(":skull: " + msg);
    }


}
