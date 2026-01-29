package discorded;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import javax.annotation.Nonnull;
import java.time.Instant;

public final class DiscordMentionSlashCommand extends ListenerAdapter {

    private final Discorded plugin;
    private final DiscordService discord;

    public DiscordMentionSlashCommand(Discorded plugin, DiscordService discord) {
        this.plugin = plugin;
        this.discord = discord;
    }

    @Override
    public void onSlashCommandInteraction(@Nonnull SlashCommandInteractionEvent event) {
        if (!event.getName().equalsIgnoreCase("mention")) return;
        if (!event.isFromGuild()) {
            event.reply("This command can only be used in a server.").setEphemeral(true).queue();
            return;
        }

        // Optional: restrict to relay channel
        String relayChannelId = plugin.getConfig().getString("discord.relayChannelId", "");
        if (relayChannelId != null && !relayChannelId.isBlank()
                && !event.getChannel().getId().equals(relayChannelId)) {
            event.reply("Use this command in the relay channel.").setEphemeral(true).queue();
            return;
        }

        String mcUser = event.getOption("mcuser") != null ? event.getOption("mcuser").getAsString() : null;
        String message = event.getOption("message") != null ? event.getOption("message").getAsString() : null;

        if (mcUser == null || mcUser.isBlank()) {
            event.reply("Usage: /mention <mcuser> [message]").setEphemeral(true).queue();
            return;
        }

        Member member = event.getMember();
        String discordDisplay = (member != null) ? member.getEffectiveName() : event.getUser().getName();
        String discordMention = event.getUser().getAsMention();

        // Find online MC player by name (case-insensitive)
        Player target = findOnlinePlayerByName(mcUser);

        // Minecraft side effects MUST run on server thread
        Bukkit.getScheduler().runTask(plugin, () -> {
            String line = buildMinecraftBroadcast(discordDisplay, mcUser, message);
            Bukkit.broadcastMessage(line);

            if (target != null) {
                // Ding sound to mentioned user
                target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1.0f, 1.2f);
            }
        });

        // Discord side embed in relay channel (bot message)
        MessageChannel ch = discord.getRelayMessageChannel();
        if (ch != null) {
            EmbedBuilder eb = new EmbedBuilder()
                    .setTimestamp(Instant.now())
                    .setDescription(buildDiscordEmbedText(discordMention, mcUser, message));
            ch.sendMessageEmbeds(eb.build()).queue();
        }

        // Acknowledge command
        if (target == null) {
            event.reply("Sent mention to Minecraft, but `" + mcUser + "` is not online (broadcast still sent).")
                    .setEphemeral(true).queue();
        } else {
            event.reply("Mentioned `" + target.getName() + "` on Minecraft.").setEphemeral(true).queue();
        }
    }

    private static Player findOnlinePlayerByName(String name) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getName().equalsIgnoreCase(name)) return p;
        }
        return null;
    }

    private static String buildMinecraftBroadcast(String discordDisplay, String mcUser, String message) {
        String prefix = ChatColor.DARK_AQUA + "[Discord " + discordDisplay + "] " + ChatColor.RESET;
        String mention = ChatColor.GOLD + "@" + mcUser + ChatColor.RESET;
        if (message == null || message.isBlank()) {
            return prefix + mention;
        }
        return prefix + mention + " " + ChatColor.WHITE + message;
    }

    private static String buildDiscordEmbedText(String discordMention, String mcUser, String message) {
        String base = discordMention + " mentioned **" + mcUser + "**";
        if (message == null || message.isBlank()) return base;
        return base + "\n\n" + message;
    }
}
