package discorded;

import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class BanWatchService implements Runnable {
    private final JavaPlugin plugin;
    private final DiscordService discord;

    private final Map<String, Snapshot> last = new ConcurrentHashMap<>();

    private final File storeFile;
    private YamlConfiguration store;

    public BanWatchService(JavaPlugin plugin, DiscordService discord) {
        this.plugin = plugin;
        this.discord = discord;

        this.storeFile = new File(plugin.getDataFolder(), "bans.yml");
        this.store = new YamlConfiguration();
    }

    /** Call from onEnable() */
    public void loadState() {
        if (!plugin.getDataFolder().exists()) {
            //noinspection ResultOfMethodCallIgnored
            plugin.getDataFolder().mkdirs();
        }

        if (storeFile.exists()) {
            store = YamlConfiguration.loadConfiguration(storeFile);
        } else {
            store.set("version", 1);
            store.set("bans", null);
            saveState(); // create file
        }

        last.clear();

        var section = store.getConfigurationSection("bans");
        if (section == null) return;

        for (String key : section.getKeys(false)) {
            var s = section.getConfigurationSection(key);
            if (s == null) continue;

            Snapshot snap = new Snapshot(
                    s.getString("target", key),
                    s.getString("reason", null),
                    s.getString("source", null),
                    getLongOrNull(s, "createdAt"),
                    getLongOrNull(s, "expiresAt")
            );

            last.put(key.toLowerCase(Locale.ROOT), snap);
        }

        plugin.getLogger().info("[BanWatch] Loaded " + last.size() + " ban snapshots from bans.yml");
    }

    /** Call from onDisable() */
    public void saveState() {
        store.set("version", 1);

        // rewrite section cleanly
        store.set("bans", null);

        for (var entry : last.entrySet()) {
            String key = entry.getKey();
            Snapshot s = entry.getValue();

            String path = "bans." + key;
            store.set(path + ".target", s.target);
            store.set(path + ".reason", s.reason);
            store.set(path + ".source", s.source);
            store.set(path + ".createdAt", s.createdAtMillis);
            store.set(path + ".expiresAt", s.expiresAtMillis);
        }

        try {
            store.save(storeFile);
        } catch (IOException e) {
            plugin.getLogger().warning("[BanWatch] Failed to save bans.yml: " + e.getMessage());
        }
    }

    public void start(long periodTicks) {
        Bukkit.getScheduler().runTaskTimer(plugin, this, 20L, periodTicks);
    }

    @Override
    public void run() {
        BanList nameBans = Bukkit.getBanList(BanList.Type.NAME);

        // current state from server
        Map<String, Snapshot> now = new HashMap<>();

        for (Object obj : nameBans.getBanEntries()) {
            if (!(obj instanceof BanEntry e)) continue;

            String target = e.getTarget();
            if (target == null || target.isBlank()) continue;

            Snapshot s = Snapshot.from(e);
            now.put(target.toLowerCase(Locale.ROOT), s);
        }

        // NEW / CHANGED / EXPIRED
        for (var entry : now.entrySet()) {
            String key = entry.getKey();
            Snapshot current = entry.getValue();
            Snapshot previous = last.get(key);

            boolean currentActive = current.isActiveNow();
            boolean previousActive = previous != null && previous.isActiveNow();

            if (previous == null) {
                // This prevents “spam on restart” because 'last' is loaded from bans.yml.
                if (currentActive) discord.sendServerThumbMessage(formatBanned(current));
            } else {
                // became active again (rare but possible if expiration changed)
                if (!previousActive && currentActive) {
                    discord.sendServerThumbMessage(formatBanned(current));
                }

                // expired
                if (previousActive && !currentActive) {
                    discord.sendServerThumbMessage(formatExpired(current));
                }

                // optional: notify on reason/source/expiry edits
                if (!Objects.equals(previous.reason, current.reason)
                        || !Objects.equals(previous.source, current.source)
                        || !Objects.equals(previous.expiresAtMillis, current.expiresAtMillis)) {
                    // uncomment if you want “ban updated” messages
                     //discord.sendServerThumbMessage(formatUpdated(previous, current));
                }
            }
        }

        // PARDONED / REMOVED
        for (var entry : last.entrySet()) {
            String key = entry.getKey();
            Snapshot previous = entry.getValue();

            if (!now.containsKey(key)) {
                discord.sendServerMessage(formatPardoned(previous));
            }
        }

        // update last + persist (only if you want it written continuously)
        last.clear();
        last.putAll(now);

        // Save periodically so a crash doesn’t lose state.
        // If you prefer disk writes only onDisable(), remove this line.
        saveState();
    }

    private String formatBanned(Snapshot s) {
        return "# :hammer: " + s.target + " was banned"
                + "\nReason: " + nullToDefault(s.reason, "No reason provided")
                + "\nAdmin: " + nullToDefault(s.source, "Unknown")
                + (s.expiresAtMillis == null ? "" : "\nExpires: " + new Date(s.expiresAtMillis));
    }

    private String formatPardoned(Snapshot s) {
        return "# :heart: " + s.target + " was unbanned/pardoned"
                + "\nPrevious reason: " + nullToDefault(s.reason, "No reason provided")
                + "\nPrevious admin: " + nullToDefault(s.source, "Unknown");
    }

    private String formatExpired(Snapshot s) {
        return "# :alarm_clock: " + s.target + " ban expired"
                + "\nPrevious reason: " + nullToDefault(s.reason, "No reason provided")
                + "\nPrevious admin: " + nullToDefault(s.source, "Unknown");
    }

    @SuppressWarnings("SameParameterValue")
    private static Long getLongOrNull(org.bukkit.configuration.ConfigurationSection s, String path) {
        if (!s.contains(path)) return null;
        Object v = s.get(path);
        if (v == null) return null;
        if (v instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String nullToDefault(String v, String d) {
        return (v == null || v.isBlank()) ? d : v;
    }

    private static final class Snapshot {
        final String target;
        final String reason;
        final String source;
        final Long createdAtMillis;
        final Long expiresAtMillis;

        private Snapshot(String target, String reason, String source, Long createdAtMillis, Long expiresAtMillis) {
            this.target = target;
            this.reason = reason;
            this.source = source;
            this.createdAtMillis = createdAtMillis;
            this.expiresAtMillis = expiresAtMillis;
        }

        static Snapshot from(BanEntry e) {
            Long created = e.getCreated() == null ? null : e.getCreated().getTime();
            Long expires = e.getExpiration() == null ? null : e.getExpiration().getTime();
            return new Snapshot(
                    e.getTarget(),
                    e.getReason(),
                    e.getSource(),
                    created,
                    expires
            );
        }

        boolean isActiveNow() {
            if (expiresAtMillis == null) return true;
            return System.currentTimeMillis() < expiresAtMillis;
        }
    }
}
