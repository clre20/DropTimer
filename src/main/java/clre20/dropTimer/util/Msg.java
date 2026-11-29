package clre20.dropTimer.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * messages.yml 與訊息工具（&amp; 色碼、{變數}）。
 * 啟動與重載時讀取 messages.yml，缺少的項目從內建預設補上並寫回，保留使用者改過的文字。
 */
public final class Msg {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static volatile YamlConfiguration yaml = new YamlConfiguration();
    private static volatile YamlConfiguration defaults = new YamlConfiguration();

    private Msg() {
    }

    /** 讀取（並補齊）messages.yml；回傳補上的項目數。 */
    public static int load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        YamlConfiguration def = new YamlConfiguration();
        try (Reader r = new InputStreamReader(plugin.getResource("messages.yml"), StandardCharsets.UTF_8)) {
            def.load(r);
        } catch (Exception e) {
            plugin.getLogger().warning("messages.yml (built-in): " + e.getMessage());
        }
        YamlConfiguration user = new YamlConfiguration();
        int filled = 0;
        try {
            user.load(file);
            for (String key : def.getKeys(true)) {
                if (!def.isConfigurationSection(key) && !user.contains(key, true)) {
                    user.set(key, def.get(key));
                    filled++;
                }
            }
            if (filled > 0) {
                user.save(file);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("messages.yml: " + String.valueOf(e.getMessage()).split("\n")[0]);
            user = def;
        }
        defaults = def;
        yaml = user;
        return filled;
    }

    /** 取得文字並代入變數（vars 成對：名稱, 值）；找不到時回傳 key。 */
    public static String t(String key, Object... vars) {
        String s = yaml.getString(key);
        if (s == null) {
            s = defaults.getString(key, key);
        }
        return apply(s, vars);
    }

    /** 多行文字（Lore）。 */
    public static List<String> lines(String key, Object... vars) {
        List<String> raw = yaml.isList(key) ? yaml.getStringList(key) : defaults.getStringList(key);
        List<String> out = new ArrayList<>(raw.size());
        for (String l : raw) {
            out.add(apply(l, vars));
        }
        return out;
    }

    private static String apply(String s, Object... vars) {
        if (vars.length == 0 || s.indexOf('{') < 0) {
            return s;
        }
        for (int i = 0; i + 1 < vars.length; i += 2) {
            s = s.replace("{" + vars[i] + "}", String.valueOf(vars[i + 1]));
        }
        return s;
    }

    /** 後台訊息（去掉色碼）。 */
    public static String console(String key, Object... vars) {
        return PlainTextComponentSerializer.plainText().serialize(LEGACY.deserialize(t("console." + key, vars)));
    }

    /** 轉成 Component（不加前綴） */
    public static Component c(String text) {
        return LEGACY.deserialize(text);
    }

    /** 物品名稱、Lore 用：去掉預設斜體 */
    public static Component item(String text) {
        return LEGACY.deserialize(text).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public static List<Component> lore(List<String> lines) {
        List<Component> out = new ArrayList<>(lines.size());
        for (String l : lines) out.add(item(l));
        return out;
    }

    /** messages.yml 的訊息，加前綴送出 */
    public static void say(CommandSender to, String key, Object... vars) {
        to.sendMessage(LEGACY.deserialize(t("prefix") + t(key, vars)));
    }

    /** messages.yml 的訊息，不加前綴送出 */
    public static void tell(CommandSender to, String key, Object... vars) {
        to.sendMessage(LEGACY.deserialize(t(key, vars)));
    }

    /** 已經組好的文字，加前綴送出 */
    public static void send(CommandSender to, String text) {
        to.sendMessage(LEGACY.deserialize(t("prefix") + text));
    }

    /** 已經組好的文字，不加前綴送出 */
    public static void raw(CommandSender to, String text) {
        to.sendMessage(LEGACY.deserialize(text));
    }
}
