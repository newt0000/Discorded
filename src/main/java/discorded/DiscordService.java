package discorded;

import club.minnced.discord.webhook.WebhookClient;
import club.minnced.discord.webhook.send.WebhookEmbed;
import club.minnced.discord.webhook.send.WebhookEmbedBuilder;
import club.minnced.discord.webhook.send.WebhookMessageBuilder;
import net.dv8tion.jda.api.*;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.requests.GatewayIntent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;



import java.util.concurrent.CompletableFuture;


import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;


import javax.annotation.Nonnull;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

public class DiscordService {

    private final Discorded plugin;

    private volatile String token;
    private volatile String relayChannelId;
    private volatile String webhookUrl;
    private final LinkManager linkManager;

    private volatile boolean relayChat;
    private volatile boolean relayDiscordToMinecraft;
    private volatile boolean advancements;
    private volatile boolean startStop;
    private volatile boolean useEmbeds;
    private volatile boolean includeChannelName;

    private volatile String guildId;

    private final Map<String, Long> mentionKeyToUserId = new ConcurrentHashMap<>();
    private final Map<Long, String> userIdToPrimaryLabel = new ConcurrentHashMap<>();

    private int memberCacheTaskId = -1;

    private volatile boolean richPresence;
    private volatile int presenceUpdateSeconds;
    private volatile String presenceTemplate;

    private int presenceTaskId = -1;

    private volatile int avatarSize;
    private volatile boolean avatarOverlay;

    private JDA jda;
    private WebhookClient webhookClient;

    private final AtomicBoolean ready = new AtomicBoolean(false);


    public DiscordService(Discorded plugin, LinkManager linkManager) {
        this.plugin = plugin;
        this.linkManager = linkManager;
        reloadFromConfig();
    }

    public void reloadFromConfig() {
        guildId = plugin.getConfig().getString("discord.guildId", "");

        token = plugin.getConfig().getString("bot.token", "");
        relayChannelId = plugin.getConfig().getString("discord.relayChannelId", "");
        webhookUrl = plugin.getConfig().getString("discord.webhookUrl", "");

        relayChat = plugin.getConfig().getBoolean("features.relayChat", true);
        relayDiscordToMinecraft = plugin.getConfig().getBoolean("features.relayDiscordToMinecraft", true);
        advancements = plugin.getConfig().getBoolean("features.advancements", true);
        startStop = plugin.getConfig().getBoolean("features.startStop", true);

        useEmbeds = plugin.getConfig().getBoolean("format.useEmbeds", true);
        includeChannelName = plugin.getConfig().getBoolean("format.discordToMinecraft.includeChannelName", true);

        avatarSize = plugin.getConfig().getInt("format.minecraftToDiscord.avatar.size", 128);
        avatarOverlay = plugin.getConfig().getBoolean("format.minecraftToDiscord.avatar.overlay", true);
        // rich presence
        richPresence = plugin.getConfig().getBoolean("features.richPresence", true);
        presenceUpdateSeconds = plugin.getConfig().getInt("format.presence.updateSeconds", 15);
        presenceTemplate = plugin.getConfig().getString("format.presence.template", "with {count} players");

        // recreate webhook client if needed
        if (webhookClient != null) {
            try { webhookClient.close(); } catch (Exception ignored) {}
            webhookClient = null;
        }
        if (webhookUrl != null && !webhookUrl.isBlank()) {
            webhookClient = WebhookClient.withUrl(webhookUrl);
        }
    }
    public boolean isDiscordReady() {
        return ready.get() && jda != null;
    }

    public MessageChannel getRelayMessageChannel() {
        TextChannel tc = getRelayChannel();
        return tc;
    }


    public List<String> getMentionableKeysStartingWith(String prefix, int limit) {
        String p = (prefix == null) ? "" : prefix.toLowerCase(Locale.ROOT);
        ArrayList<String> out = new ArrayList<>(limit);

        for (String key : mentionKeyToUserId.keySet()) {
            if (p.isEmpty() || key.toLowerCase(Locale.ROOT).startsWith(p)) {
                out.add(key);
                if (out.size() >= limit) break;
            }
        }

        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    public boolean sendDiscordMentionEmbed(String userKey, String optionalMessage, String requestedByMcName) {
        if (jda == null) return false;

        TextChannel ch = getRelayChannel();
        if (ch == null) return false;

        Long userId = resolveUserIdFromKey(userKey);
        if (userId == null) return false;

        String mention = "<@" + userId + ">";

        StringBuilder desc = new StringBuilder();
        desc.append(mention);

        if (optionalMessage != null && !optionalMessage.isBlank()) {
            desc.append("\n\n").append(optionalMessage);
        }

        EmbedBuilder eb = new EmbedBuilder()
                .setTimestamp(Instant.now())
                .setDescription(desc.toString())
                .setFooter("Requested by " + requestedByMcName, null);

        ch.sendMessageEmbeds(eb.build()).queue();
        return true;
    }
    private void startMemberCacheTask() {
        stopMemberCacheTask();

        // refresh every 60s (tweak if you want)
        memberCacheTaskId = Bukkit.getScheduler().runTaskTimerAsynchronously(
                plugin,
                this::refreshMemberCache,
                40L,          // 2 seconds after start
                20L * 60L     // every 60 seconds
        ).getTaskId();
    }

    private void stopMemberCacheTask() {
        if (memberCacheTaskId != -1) {
            Bukkit.getScheduler().cancelTask(memberCacheTaskId);
            memberCacheTaskId = -1;
        }
    }

    private void refreshMemberCache() {
        try {
            if (!isDiscordReady()) return;
            if (guildId == null || guildId.isBlank()) return;

            // This can be heavy on big guilds; caching + periodic refresh avoids doing it during tab-complete.
            Guild guild = jda.getGuildById(guildId);
            if (guild == null) return;

            guild.loadMembers()
                    .onSuccess(members -> {
                        Map<String, Long> newMap = new HashMap<>();
                        Map<Long, String> newPrimary = new HashMap<>();

                        for (Member m : members) {
                            if (m.getUser().isBot()) continue;

                            long id = m.getUser().getIdLong();

                            String effective = m.getEffectiveName();
                            String global = m.getUser().getGlobalName();
                            String name = m.getUser().getName();
                            String discrim = m.getUser().getDiscriminator();

                            // keys for tab-complete matching
                            addKey(newMap, effective, id);
                            addKey(newMap, name, id);
                            if (global != null && !global.isBlank()) addKey(newMap, global, id);
                            if (discrim != null && !discrim.equals("0000")) addKey(newMap, name + "#" + discrim, id);

                            newPrimary.put(id, (global != null && !global.isBlank()) ? global : effective);
                        }

                        mentionKeyToUserId.clear();
                        mentionKeyToUserId.putAll(newMap);

                        userIdToPrimaryLabel.clear();
                        userIdToPrimaryLabel.putAll(newPrimary);
                    })
                    .onError(error -> {
                        plugin.getLogger().warning("[Discorded] Failed to refresh Discord member cache: " + error.getMessage());
                    });





        } catch (Exception ignored) {
        }
    }

    private static void addKey(Map<String, Long> map, String key, long id) {
        if (key == null) return;
        String k = key.trim();
        if (k.isEmpty()) return;
        map.putIfAbsent(k, id);
    }

    private Long resolveUserIdFromKey(String key) {
        if (key == null) return null;

        // direct lookup
        Long id = mentionKeyToUserId.get(key);
        if (id != null) return id;

        // case-insensitive fallback
        String lower = key.toLowerCase(Locale.ROOT);
        for (var e : mentionKeyToUserId.entrySet()) {
            if (e.getKey().toLowerCase(Locale.ROOT).equals(lower)) return e.getValue();
        }
        return null;
    }

    public void start() {
        if (token == null || token.isBlank() || token.equalsIgnoreCase("PUT_TOKEN_HERE")) {
            plugin.getLogger().warning("Discord bot token is not set. Plugin will run but Discord features are disabled.");
            return;
        }

        try {
            JDABuilder builder = JDABuilder.createDefault(token)
                    .setStatus(OnlineStatus.ONLINE)
                    .setActivity(Activity.playing("Minecraft"))
                    .addEventListeners(
                            new DiscordInboundListener(),
                            new DiscordLinkSlashCommand(plugin, linkManager),
                            new DiscordMentionSlashCommand(plugin, this)
                    )
                    .enableIntents(
                    GatewayIntent.GUILD_MESSAGES,
                    GatewayIntent.MESSAGE_CONTENT,
                    GatewayIntent.GUILD_MEMBERS
                    );


            jda = builder.build();

// wait for JDA to be ready in a background thread, then enable presence updates
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    jda.awaitReady();
                    ready.set(true);
                    // after ready.set(true);
                    var guildId = plugin.getConfig().getString("discord.guildId", "");
                    var g = (guildId == null || guildId.isBlank()) ? null : jda.getGuildById(guildId);
                    if (g != null) {
                        g.upsertCommand("link", "Link your Discord to your Minecraft account")
                                .addOption(net.dv8tion.jda.api.interactions.commands.OptionType.STRING, "code", "Code from /link in Minecraft", true)
                                .queue();
                    }
                    if (g != null) {
                        g.upsertCommand("mention", "Mention a Minecraft player from Discord")
                                .addOption(net.dv8tion.jda.api.interactions.commands.OptionType.STRING, "mcuser", "Minecraft username to mention", true)
                                .addOption(net.dv8tion.jda.api.interactions.commands.OptionType.STRING, "message", "Optional message", false)
                                .queue();
                    }


                    refreshMemberCache();
                    startMemberCacheTask();
                    // set initial presence + start periodic updates
                    updateRichPresence();
                    startPresenceTask();
                } catch (InterruptedException ignored) {
                } catch (Exception e) {
                    plugin.getLogger().severe("JDA failed to become ready: " + e.getMessage());
                }
            });


        } catch (Exception e) {
            plugin.getLogger().severe("Failed to start JDA: " + e.getMessage());
            e.printStackTrace();
        }
    }
    private void startPresenceTask() {
        stopPresenceTask();
        if (!richPresence) return;

        // clamp to something reasonable
        int seconds = Math.max(5, presenceUpdateSeconds);

        presenceTaskId = Bukkit.getScheduler().runTaskTimerAsynchronously(
                plugin,
                this::updateRichPresence,
                20L,                 // 1s after startup
                20L * seconds
        ).getTaskId();
    }

    private void stopPresenceTask() {
        if (presenceTaskId != -1) {
            Bukkit.getScheduler().cancelTask(presenceTaskId);
            presenceTaskId = -1;
        }
    }

    private void updateRichPresence() {
        try {
            if (!ready.get() || jda == null) return;

            int count = Bukkit.getOnlinePlayers().size();
            int max = Bukkit.getMaxPlayers();

            String text = presenceTemplate
                    .replace("{count}", String.valueOf(count))
                    .replace("{max}", String.valueOf(max));

            jda.getPresence().setActivity(Activity.playing(text));
        } catch (Exception ignored) {
            // don't spam console if Discord hiccups
        }
    }

    public void shutdown() {
        ready.set(false);
        stopMemberCacheTask();
        if (webhookClient != null) {
            try { webhookClient.close(); } catch (Exception ignored) {}
            webhookClient = null;
        }
        if (jda != null) {
            try { jda.shutdownNow(); } catch (Exception ignored) {}
            jda = null;
        }
    }

    public boolean isAdvancementsEnabled() { return advancements; }
    public boolean isRelayChatEnabled() { return relayChat; }
    public boolean isStartStopEnabled() { return startStop; }

    // -----------------------
    // Minecraft -> Discord
    // -----------------------
    private String getServerAvatarUrl() {
        // Recommended: host server icon publicly
        // Example: https://yourdomain.com/assets/server-icon.png
        return plugin.getConfig().getString(
                "format.server.avatarUrl",
                "https://mc-heads.net/server/vanilla" // safe fallback
        );
    }
    public void sendServerThumbMessage(String message) {
        if (!ready.get() || !relayChat) return;
        if (webhookClient == null) return;

        String username = plugin.getConfig().getString(
                "format.server.username",
                plugin.getServer().getName()
        );

        String avatarUrl = getServerAvatarUrl();

        if (useEmbeds) {
            WebhookEmbed embed = new WebhookEmbedBuilder()
                    .setTimestamp(Instant.now())
                    .setDescription(message)
                    .setAuthor(new WebhookEmbed.EmbedAuthor(username, avatarUrl, null))
                    .build();

            WebhookMessageBuilder mb = new WebhookMessageBuilder()
                    .setUsername(username)
                    .setAvatarUrl(avatarUrl)
                    .addEmbeds(embed);

            webhookClient.send(mb.build());
        } else {
            WebhookMessageBuilder mb = new WebhookMessageBuilder()
                    .setUsername(username)
                    .setAvatarUrl(avatarUrl)
                    .setContent(message);

            webhookClient.send(mb.build());
        }
    }
    public void sendDbmPingAsPlayer(Player mcSender, String discordMention, String optionalMessage) {
        if (webhookClient == null) return; // must use webhook to spoof username/avatar
        if (!relayChat) return;

        String username = mcSender.getName();

        String avatarUrl;
        boolean method = plugin.getConfig().getBoolean("format.minecraftToDiscord.avatar.uuid", true);
        if (method) {
            avatarUrl = mcHeadsHead(mcSender.getUniqueId().toString().replace("-", ""));
        } else {
            avatarUrl = mcHeadsHead(mcSender.getName());
        }

        StringBuilder desc = new StringBuilder();
        desc.append(discordMention);
        if (optionalMessage != null && !optionalMessage.isBlank()) {
            desc.append("\n\n").append(optionalMessage);
        }

        if (useEmbeds) {
            WebhookEmbed embed = new WebhookEmbedBuilder()
                    .setTimestamp(Instant.now())
                    .setDescription(desc.toString())
                    // Make it match your relay embeds:
                    .setAuthor(new WebhookEmbed.EmbedAuthor(username, avatarUrl, null))
                    .build();

            WebhookMessageBuilder mb = new WebhookMessageBuilder()
                    .setUsername(username)
                    .setAvatarUrl(avatarUrl)
                    .addEmbeds(embed);

            webhookClient.send(mb.build());
        } else {
            // plain message fallback
            WebhookMessageBuilder mb = new WebhookMessageBuilder()
                    .setUsername(username)
                    .setAvatarUrl(avatarUrl)
                    .setContent(desc.toString());

            webhookClient.send(mb.build());
        }
    }
    public Long resolveUserIdForDbm(String userKey) {
        return resolveUserIdFromKey(userKey);
    }

    public void sendPlayerChat(Player player, String message) {
        if (!ready.get() || !relayChat) return;
        if (webhookClient == null) return;

        String username = player.getName();
        String avatarUrl;
        Boolean method = plugin.getConfig().getBoolean("format.minecraftToDiscord.avatar.uuid",true);
        if (method) {
             avatarUrl = mcHeadsHead(player.getUniqueId().toString().replace("-", ""));
        } else {
             avatarUrl = mcHeadsHead(player.getName());
        }


        if (useEmbeds) {
            WebhookEmbed embed = new WebhookEmbedBuilder()
                    .setTimestamp(Instant.now())
                    .setDescription(message)
                    .setAuthor(new WebhookEmbed.EmbedAuthor(username, avatarUrl, null))
                    .build();

            WebhookMessageBuilder mb = new WebhookMessageBuilder()
                    .setUsername(username)
                    .setAvatarUrl(avatarUrl)
                    .addEmbeds(embed);

            webhookClient.send(mb.build());
        } else {
            WebhookMessageBuilder mb = new WebhookMessageBuilder()
                    .setUsername(username)
                    .setAvatarUrl(avatarUrl)
                    .setContent(message);

            webhookClient.send(mb.build());
        }
    }

    public void sendServerMessage(String message) {
        if (webhookClient == null && !ready.get()) return;

        // Prefer webhook (nice formatting), fall back to bot channel send
        if (webhookClient != null) {
            if (useEmbeds) {
                WebhookEmbed embed = new WebhookEmbedBuilder()
                        .setTimestamp(Instant.now())
                        .setDescription(message)
                        .setAuthor(new WebhookEmbed.EmbedAuthor("Server", null, null))
                        .build();

                WebhookMessageBuilder mb = new WebhookMessageBuilder()
                        .setUsername("Server")
                        .addEmbeds(embed);

                webhookClient.send(mb.build());
            } else {
                webhookClient.send(new WebhookMessageBuilder()
                        .setUsername("Server")
                        .setContent(message)
                        .build());
            }
            return;
        }

        // fallback: bot sends into relayChannelId
        TextChannel ch = getRelayChannel();
        if (ch != null) ch.sendMessage(message).queue();
    }

    public void sendAdvancement(String playerName, String advancementTitle) {
        if (!ready.get() || !advancements) return;

        String prefix = plugin.getConfig().getString("messages.advancementPrefix", ":trophy:");
        sendServerMessage(prefix + " **" + playerName + "** has made the advancement **" + advancementTitle + "**");
    }

    private TextChannel getRelayChannel() {
        if (jda == null) return null;
        if (relayChannelId == null || relayChannelId.isBlank()) return null;
        return jda.getTextChannelById(relayChannelId);
    }

    private String mcHeadsHead(String identifier) {
        // identifier can be UUID or player name; UUID is best
        return "https://mc-heads.net/head/" + identifier + "/" + avatarSize;
    }


    // -----------------------
    // Discord -> Minecraft
    // -----------------------
    private class DiscordInboundListener extends ListenerAdapter {
        @Override
        public void onMessageReceived(@Nonnull MessageReceivedEvent event) {
            if (!ready.get() || !relayDiscordToMinecraft) return;
            if (event.getAuthor().isBot()) return;
            if (!event.isFromGuild()) return;

            if (relayChannelId == null || relayChannelId.isBlank()) return;
            if (!event.getChannel().getId().equals(relayChannelId)) return;

            String channelName = event.getChannel().getName();

            String content = event.getMessage().getContentDisplay();
            if (content == null || content.isBlank()) return;
            String authorName = event.getAuthor().getName();
            String prefix = includeChannelName ? "[#" + channelName + "] " : "";
            String suffix = "";
            if (linkManager != null && linkManager.isLinkingEnabled()) {
                String mcName = linkManager.getLinkedMcName(event.getAuthor().getIdLong());
                if (mcName != null && !mcName.isBlank()) {
                    suffix = org.bukkit.ChatColor.GOLD + " [" + mcName + "]";
                }
            }

            String mcLine = org.bukkit.ChatColor.BLUE + prefix
                    + org.bukkit.ChatColor.AQUA + "<" + authorName + suffix + org.bukkit.ChatColor.AQUA + "> "
                    + ChatColor.WHITE + content;

            Bukkit.getScheduler().runTask(plugin, () -> Bukkit.broadcastMessage(mcLine));
        }
    }
}
