package clre20.dropTimer;

import clre20.dropTimer.util.Msg;
import clre20.dropTimer.command.DtCommand;
import clre20.dropTimer.config.ConfigManager;
import clre20.dropTimer.despawn.DespawnService;
import clre20.dropTimer.despawn.ItemListener;
import clre20.dropTimer.gui.ChatInput;
import clre20.dropTimer.gui.Gui;
import clre20.dropTimer.gui.GuiListener;
import clre20.dropTimer.rule.RuleManager;
import clre20.dropTimer.update.UpdateChecker;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class DropTimer extends JavaPlugin {

    private ConfigManager config;
    private RuleManager rules;
    private DespawnService despawn;
    private ChatInput chatInput;
    private UpdateChecker updater;

    @Override
    public void onEnable() {
        if (!isPaper()) {
            // 這時訊息系統還不能用（可能不是 Paper），直接讀插件內建的 messages.yml
            String text = "console.requires-paper";
            try (java.io.InputStream in = getResource("messages.yml")) {
                if (in != null) {
                    text = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(in,
                            java.nio.charset.StandardCharsets.UTF_8)).getString("console.requires-paper", text);
                }
            } catch (Exception ignored) {
                // 讀不到時只顯示鍵名
            }
            getLogger().severe(text);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        Msg.load(this);
        config = new ConfigManager(this);
        rules = new RuleManager(this);
        config.load();
        rules.load();

        despawn = new DespawnService(this, config, rules);
        chatInput = new ChatInput(this);
        updater = new UpdateChecker(this);

        getServer().getPluginManager().registerEvents(new ItemListener(despawn), this);
        getServer().getPluginManager().registerEvents(new GuiListener(), this);
        getServer().getPluginManager().registerEvents(chatInput, this);
        getServer().getPluginManager().registerEvents(updater, this);

        PluginCommand cmd = getCommand("dt");
        if (cmd != null) {
            DtCommand dt = new DtCommand(this);
            cmd.setExecutor(dt);
            cmd.setTabCompleter(dt);
        }

        despawn.start();
        // 套用到已經在地上的掉落物（例如 /reload 或插件晚載入）
        Bukkit.getScheduler().runTask(this, () -> despawn.applyAll());

        warnAltDespawnRate();
        // 有 HttpHub 時交給它集中檢查；config 關掉檢查更新時也不交給它
        if (getServer().getPluginManager().isPluginEnabled("HttpHub") && clre20.httpHub.api.HttpHubAPI.isAvailable()) {
            if (config.isUpdateCheckEnabled()) {
                clre20.httpHub.api.HttpHubAPI.registerUpdateCheck(this, UpdateChecker.REPO, getPluginMeta().getVersion(),
                        clre20.dropTimer.command.DtCommand.P_VERSION, null);
            }
        } else if (config.isUpdateCheckEnabled()) {
            updater.logOnStartup();
        }
        getLogger().info(Msg.console("enabled", "time", clre20.dropTimer.util.TimeUtil.format(config.getGlobalSeconds()),
                "rules", rules.all().size()));
    }

    @Override
    public void onDisable() {
        if (despawn != null) despawn.stop();
        if (chatInput != null) chatInput.clearAll();
        // 關掉開著的介面，避免插件卸載後還能點
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Gui) p.closeInventory();
        }
    }

    private static boolean isPaper() {
        try {
            Class.forName("com.destroystokyo.paper.event.entity.EntityAddToWorldEvent");
            Class.forName("net.kyori.adventure.text.Component");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    public void reloadAll() {
        Msg.load(this);
        config.load();
        rules.load();
        warnAltDespawnRate();
    }

    /** Paper 的 alt-item-despawn-rate 有開時提示 */
    private void warnAltDespawnRate() {
        List<String> where = new ArrayList<>();
        File root = Bukkit.getWorldContainer();
        File defaults = new File(root, "config/paper-world-defaults.yml");
        if (altEnabled(defaults)) where.add("config/paper-world-defaults.yml");
        for (World w : Bukkit.getWorlds()) {
            File f = new File(w.getWorldFolder(), "paper-world.yml");
            if (altEnabled(f)) where.add(w.getName() + "/paper-world.yml");
        }
        if (!where.isEmpty()) {
            getLogger().warning(Msg.console("alt-despawn-rate", "files", String.join("、", where)));
        }
    }

    private static boolean altEnabled(File f) {
        if (!f.isFile()) return false;
        try {
            return YamlConfiguration.loadConfiguration(f).getBoolean("entities.spawning.alt-item-despawn-rate.enabled", false);
        } catch (Exception e) {
            return false;
        }
    }

    public ConfigManager config() {
        return config;
    }

    public RuleManager rules() {
        return rules;
    }

    public DespawnService despawn() {
        return despawn;
    }

    public ChatInput chatInput() {
        return chatInput;
    }

    public UpdateChecker updater() {
        return updater;
    }
}
