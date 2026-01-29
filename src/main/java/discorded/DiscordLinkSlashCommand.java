package discorded;

import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import javax.annotation.Nonnull;

public final class DiscordLinkSlashCommand extends ListenerAdapter {

    private final Discorded plugin;
    private final LinkManager links;

    public DiscordLinkSlashCommand(Discorded plugin, LinkManager links) {
        this.plugin = plugin;
        this.links = links;
    }

    @Override
    public void onSlashCommandInteraction(@Nonnull SlashCommandInteractionEvent event) {
        if (!event.getName().equalsIgnoreCase("link")) return;

        if (!links.isLinkingEnabled()) {
            event.reply("Linking is disabled.").setEphemeral(true).queue();
            return;
        }

        String code = event.getOption("code") != null ? event.getOption("code").getAsString() : null;
        if (code == null || code.isBlank()) {
            event.reply("Usage: /link code:<code>").setEphemeral(true).queue();
            return;
        }

        long discordId = event.getUser().getIdLong();

        var res = links.claimCode(discordId, code);
        event.reply("✅ Linked to Minecraft user **" + res.mcName + "**.").setEphemeral(true).queue();
        if (!res.success) {
            event.reply("❌ " + res.error).setEphemeral(true).queue();
            return;
        }

// Discord confirmation
        event.reply("✅ Linked to Minecraft user **" + res.mcName + "**.").setEphemeral(true).queue();

// ✅ Minecraft confirmation (if online)
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player p = Bukkit.getPlayerExact(res.mcName);
            if (p == null) {
                // case-insensitive fallback
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (online.getName().equalsIgnoreCase(res.mcName)) {
                        p = online;
                        break;
                    }
                }
            }

            if (p != null) {
                p.sendMessage(ChatColor.AQUA + "Your Discord account has been linked successfully!");
                p.sendMessage(ChatColor.GRAY + "Discord: " + ChatColor.WHITE + event.getUser().getName());
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 1.2f);
            }
        });

    }
}
