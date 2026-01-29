package discorded;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.*;

public final class LinkManager {

    private final JavaPlugin plugin;
    private final SecureRandom rng = new SecureRandom();

    private final File file;
    private YamlConfiguration yml;

    // in-memory caches
    private final Map<String, PendingLink> codeToPending = new HashMap<>();   // CODE -> pending
    private final Map<Long, String> discordToMcName = new HashMap<>();       // discordId -> mcName (for suffix)

    public LinkManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "links.yml");
        reload();
    }

    public synchronized void reload() {
        if (!plugin.getDataFolder().exists()) {
            //noinspection ResultOfMethodCallIgnored
            plugin.getDataFolder().mkdirs();
        }

        yml = file.exists() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
        yml.addDefault("version", 1);
        yml.options().copyDefaults(true);

        codeToPending.clear();
        discordToMcName.clear();

        // Load links
        ConfigurationSection links = yml.getConfigurationSection("links");
        if (links != null) {
            for (String discordIdStr : links.getKeys(false)) {
                long discordId;
                try { discordId = Long.parseLong(discordIdStr); }
                catch (Exception ignored) { continue; }

                String mcName = links.getString(discordIdStr + ".mcName", null);
                if (mcName != null && !mcName.isBlank()) {
                    discordToMcName.put(discordId, mcName);
                }
            }
        }

        // Load pending
        ConfigurationSection pending = yml.getConfigurationSection("pending");
        if (pending != null) {
            long now = System.currentTimeMillis();
            for (String code : pending.getKeys(false)) {
                String mcName = pending.getString(code + ".mcName", null);
                long expiresAt = pending.getLong(code + ".expiresAt", 0L);
                if (mcName == null || mcName.isBlank()) continue;

                if (expiresAt > now) {
                    codeToPending.put(code.toUpperCase(Locale.ROOT), new PendingLink(mcName, expiresAt));
                }
            }
        }

        // prune expired pending in file
        pruneExpiredPending();
        save();
    }

    public synchronized void save() {
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("[Discorded] Failed to save links.yml: " + e.getMessage());
        }
    }

    public synchronized String getLinkedMcName(long discordId) {
        return discordToMcName.get(discordId);
    }

    public synchronized boolean isLinkingEnabled() {
        return plugin.getConfig().getBoolean("features.discordLinking", true);
    }

    public synchronized String createCode(String mcName) {
        pruneExpiredPending();

        int len = Math.max(4, plugin.getConfig().getInt("linking.codeLength", 6));
        long ttlMs = Math.max(60, plugin.getConfig().getInt("linking.codeTtlSeconds", 600)) * 1000L;

        // generate unique code
        String code;
        int tries = 0;
        do {
            code = randomCode(len);
            tries++;
        } while (codeToPending.containsKey(code) && tries < 25);

        long expiresAt = System.currentTimeMillis() + ttlMs;

        codeToPending.put(code, new PendingLink(mcName, expiresAt));
        yml.set("pending." + code + ".mcName", mcName);
        yml.set("pending." + code + ".expiresAt", expiresAt);
        save();

        return code;
    }

    public synchronized LinkResult claimCode(long discordId, String codeRaw) {
        if (codeRaw == null) return LinkResult.invalid("Missing code.");
        String code = codeRaw.trim().toUpperCase(Locale.ROOT);
        if (code.isBlank()) return LinkResult.invalid("Missing code.");

        pruneExpiredPending();

        PendingLink pending = codeToPending.get(code);

// 🔥 reload once if not found
        if (pending == null) {
            reload();
            pending = codeToPending.get(code);
        }

        if (pending == null) return LinkResult.invalid("Invalid or expired code.");


        // Bind discord -> mcName
        discordToMcName.put(discordId, pending.mcName);

        // Save link
        yml.set("links." + discordId + ".mcName", pending.mcName);

        // Remove pending
        codeToPending.remove(code);
        yml.set("pending." + code, null);

        save();
        return LinkResult.ok(pending.mcName);
    }
    public synchronized boolean isMcLinked(String mcName) {
        if (mcName == null || mcName.isBlank()) return false;
        for (String v : discordToMcName.values()) {
            if (v != null && v.equalsIgnoreCase(mcName)) return true;
        }
        return false;
    }

    public synchronized void unlink(long discordId) {
        discordToMcName.remove(discordId);
        yml.set("links." + discordId, null);
        save();
    }

    private void pruneExpiredPending() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, PendingLink>> it = codeToPending.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (e.getValue().expiresAtMillis <= now) {
                it.remove();
                yml.set("pending." + e.getKey(), null);
            }
        }
    }

    private String randomCode(int len) {
        // friendly alphabet (no O/0, I/1)
        final String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(alphabet.charAt(rng.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    private static final class PendingLink {
        final String mcName;
        final long expiresAtMillis;
        PendingLink(String mcName, long expiresAtMillis) {
            this.mcName = mcName;
            this.expiresAtMillis = expiresAtMillis;
        }
    }

    public static final class LinkResult {
        public final boolean success;
        public final String mcName;
        public final String error;

        private LinkResult(boolean success, String mcName, String error) {
            this.success = success;
            this.mcName = mcName;
            this.error = error;
        }

        public static LinkResult ok(String mcName) { return new LinkResult(true, mcName, null); }
        public static LinkResult invalid(String err) { return new LinkResult(false, null, err); }
    }
}
