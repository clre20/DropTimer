package clre20.dropTimer.config;

import clre20.dropTimer.DropTimer;
import clre20.dropTimer.util.Msg;
import clre20.dropTimer.util.TimeUtil;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;

/**
 * 管理 config.yml 與 spigot.yml 的消失門檻。
 */
public final class ConfigManager {

    public static final int CONFIG_VERSION = 2;
    private static final int DEFAULT_DESPAWN_RATE = 6000;

    private final DropTimer plugin;

    private int globalSeconds = TimeUtil.VANILLA;
    private final Map<String, Integer> worldSeconds = new LinkedHashMap<>();
    private final Map<String, Integer> despawnRates = new HashMap<>();
    private int defaultDespawnRate = DEFAULT_DESPAWN_RATE;
    private YamlConfiguration spigotConfig;
    private int chatTimeout = 60;
    private String cancelWord = "取消";
    private boolean updateCheck = true;
    private boolean updateNotifyOnJoin = true;

    public ConfigManager(DropTimer plugin) {
        this.plugin = plugin;
    }

    // ---------------------------------------------------------------- 讀取

    public void load() {
        plugin.saveDefaultConfig();
        File file = new File(plugin.getDataFolder(), "config.yml");
        try {
            new YamlConfiguration().load(file);
        } catch (Exception e) {
            // 格式壞掉時先備份，避免之後用指令改設定時把整個檔案蓋掉
            File backup = clre20.dropTimer.rule.BrokenFiles.backup(file);
            plugin.getLogger().severe(Msg.console("config-broken", "reason", String.valueOf(e.getMessage()).split("\n")[0]));
            plugin.getLogger().severe(Msg.console("config-backup", "file", backup.getName()));
        }
        plugin.reloadConfig();
        upgradeIfNeeded();

        FileConfiguration c = plugin.getConfig();

        Integer g = TimeUtil.parse(c.getString("despawn-time", "5:00"), true);
        if (g == null) {
            plugin.getLogger().warning(Msg.console("despawn-time-invalid", "value", c.getString("despawn-time")));
            g = TimeUtil.VANILLA;
        }
        globalSeconds = g;

        worldSeconds.clear();
        ConfigurationSection ws = c.getConfigurationSection("worlds");
        if (ws != null) {
            for (String world : ws.getKeys(false)) {
                String raw = ws.getString(world);
                Integer v = TimeUtil.parse(raw, true);
                if (v == null) {
                    plugin.getLogger().warning(Msg.console("world-time-invalid", "world", world, "value", raw));
                    continue;
                }
                worldSeconds.put(world, v);
            }
        }

        chatTimeout = Math.max(5, c.getInt("chat-input.timeout", 60));
        cancelWord = c.getString("chat-input.cancel-word", "取消");
        updateCheck = c.getBoolean("update-checker.check-on-startup", true);
        updateNotifyOnJoin = c.getBoolean("update-checker.notify-on-join", true);

        loadDespawnRates();
    }

    /** config-version 不同時：備份舊檔，以新預設檔為底，保留舊值 */
    private void upgradeIfNeeded() {
        FileConfiguration old = plugin.getConfig();
        int version = old.getInt("config-version", 0);
        if (version == CONFIG_VERSION) return;

        File file = new File(plugin.getDataFolder(), "config.yml");
        try {
            Files.copy(file.toPath(), new File(plugin.getDataFolder(), "config.yml.bak").toPath(),
                    StandardCopyOption.REPLACE_EXISTING);

            YamlConfiguration fresh;
            try (Reader r = new InputStreamReader(plugin.getResource("config.yml"), StandardCharsets.UTF_8)) {
                fresh = YamlConfiguration.loadConfiguration(r);
            }
            for (String key : old.getKeys(true)) {
                if (key.equals("config-version")) continue;
                if (old.isConfigurationSection(key)) continue;
                // worlds 底下的世界是使用者自訂的，整段保留
                if (fresh.contains(key) || key.startsWith("worlds.")) {
                    fresh.set(key, old.get(key));
                }
            }
            // 版本 1 的 update-checker.enabled 拆成兩個開關；prefix 搬到 messages.yml
            if (old.contains("update-checker.enabled")) {
                boolean on = old.getBoolean("update-checker.enabled", true);
                fresh.set("update-checker.check-on-startup", on);
                fresh.set("update-checker.notify-on-join", on);
            }
            fresh.set("config-version", CONFIG_VERSION);
            fresh.save(file);
            plugin.reloadConfig();
            plugin.getLogger().info(Msg.console("config-upgraded", "from", version, "to", CONFIG_VERSION));
        } catch (IOException | NullPointerException e) {
            plugin.getLogger().log(Level.WARNING, Msg.console("config-upgrade-failed"), e);
        }
    }

    /** 讀取 spigot.yml 的 item-despawn-rate（各世界在第一次用到時才讀） */
    private void loadDespawnRates() {
        despawnRates.clear();
        defaultDespawnRate = DEFAULT_DESPAWN_RATE;
        spigotConfig = null;
        try {
            spigotConfig = Bukkit.spigot().getSpigotConfig();
            defaultDespawnRate = positive(spigotConfig.getInt("world-settings.default.item-despawn-rate", DEFAULT_DESPAWN_RATE));
        } catch (Throwable t) {
            plugin.getLogger().warning(Msg.console("spigot-rate-failed"));
        }
    }

    private static int positive(int v) {
        return v > 0 ? v : DEFAULT_DESPAWN_RATE;
    }

    // ---------------------------------------------------------------- 寫入

    public void setGlobal(int seconds) {
        globalSeconds = seconds;
        plugin.getConfig().set("despawn-time", TimeUtil.toConfig(seconds));
        saveAsync();
    }

    /** seconds 為 null 表示刪除（跟隨全域） */
    public void setWorld(String world, Integer seconds) {
        if (seconds == null) {
            worldSeconds.remove(world);
            plugin.getConfig().set("worlds." + world, null);
        } else {
            worldSeconds.put(world, seconds);
            plugin.getConfig().set("worlds." + world, TimeUtil.toConfig(seconds));
        }
        saveAsync();
    }

    /** 主執行緒序列化，背景寫檔（Bukkit 非同步排程，不另開執行緒）；依序寫入不會互相覆蓋。 */
    private void saveAsync() {
        String content = plugin.getConfig().saveToString();
        File file = new File(plugin.getDataFolder(), "config.yml");
        synchronized (this) {
            pendingConfig = content;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            synchronized (ConfigManager.this) {
                if (pendingConfig == null) {
                    return;
                }
                try {
                    java.nio.file.Path tmp = file.toPath().resolveSibling("config.yml.tmp");
                    Files.writeString(tmp, pendingConfig, StandardCharsets.UTF_8);
                    Files.move(tmp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    plugin.getLogger().warning(Msg.console("config-save-failed", "reason", e.getMessage()));
                }
                pendingConfig = null;
            }
        });
    }

    private String pendingConfig;

    // ---------------------------------------------------------------- 取值

    public int getGlobalSeconds() {
        return globalSeconds;
    }

    /** 世界自己的設定，沒有則 null */
    public Integer getWorldSeconds(String world) {
        return worldSeconds.get(world);
    }

    public Map<String, Integer> getWorldSettings() {
        return Collections.unmodifiableMap(worldSeconds);
    }

    /** 原版消失門檻（tick） */
    public int getDespawnRate(World world) {
        return despawnRates.computeIfAbsent(world.getName(), name -> {
            String path = "world-settings." + name + ".item-despawn-rate";
            if (spigotConfig != null && spigotConfig.contains(path)) return positive(spigotConfig.getInt(path));
            return defaultDespawnRate;
        });
    }

    public int getChatTimeout() {
        return chatTimeout;
    }

    public String getCancelWord() {
        return cancelWord;
    }

    public boolean isUpdateCheckEnabled() {
        return updateCheck;
    }

    public boolean isUpdateNotifyOnJoin() {
        return updateNotifyOnJoin;
    }
}
