package clre20.dropTimer.rule;

import clre20.dropTimer.DropTimer;
import clre20.dropTimer.util.Msg;
import clre20.dropTimer.util.TimeUtil;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * 管理 items.yml 的物品規則。列表順序即優先順序。
 */
public final class RuleManager {

    private final DropTimer plugin;
    private final File file;
    private final List<Rule> rules = new ArrayList<>();
    /** 依物品種類分組，加快比對 */
    private final Map<Material, List<Rule>> byType = new EnumMap<>(Material.class);
    private int nextId = 1;

    public RuleManager(DropTimer plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "items.yml");
    }

    // ---------------------------------------------------------------- 讀寫

    /** 每條規則來自哪個檔案（items.yml 或 items/ 底下的分類檔）；新規則放 items.yml。 */
    private final Map<Integer, File> origin = new HashMap<>();
    /** 背景寫檔的順序鎖。 */
    private final Object writeLock = new Object();

    private File folder() {
        return new File(plugin.getDataFolder(), "items");
    }

    /**
     * 讀取 items.yml 與 items/ 資料夾（可多層子資料夾分類）的所有規則。
     * 列表順序 = 優先順序：items.yml 在前，其他檔案依路徑排序。
     */
    public void load() {
        rules.clear();
        origin.clear();
        nextId = 1;
        if (!file.exists()) {
            rebuildIndex();
            save();
        } else {
            loadFile(file);
        }
        File dir = folder();
        if (dir.isDirectory()) {
            List<java.nio.file.Path> files = new ArrayList<>();
            try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(dir.toPath(), 8)) {
                walk.filter(f -> java.nio.file.Files.isRegularFile(f, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        && f.getFileName().toString().endsWith(".yml")).sorted().forEach(files::add);
            } catch (IOException e) {
                plugin.getLogger().warning(Msg.console("items-folder-failed", "reason", e.getMessage()));
            }
            for (java.nio.file.Path f : files) {
                loadFile(f.toFile());
            }
        }
        rebuildIndex();
    }

    private void loadFile(File f) {
        String name = plugin.getDataFolder().toPath().relativize(f.toPath()).toString().replace('\\', '/');
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.load(f);
        } catch (Exception e) {
            // 格式壞掉時先備份，避免之後存檔把使用者的規則蓋掉
            File backup = BrokenFiles.backup(f);
            plugin.getLogger().severe(Msg.console("items-broken", "file", name, "reason", String.valueOf(e.getMessage()).split("\n")[0]));
            plugin.getLogger().severe(Msg.console("items-backup", "file", name, "backup", backup.getName()));
            return;
        }
        for (Map<?, ?> m : y.getMapList("rules")) {
            try {
                int id = Integer.parseInt(String.valueOf(m.get("id")));
                if (origin.containsKey(id)) {
                    plugin.getLogger().warning(Msg.console("items-duplicate-id", "file", name, "id", id));
                    continue;
                }
                ItemStack item = ItemStack.deserializeBytes(Base64.getDecoder().decode(String.valueOf(m.get("item"))));
                Integer seconds = TimeUtil.parse(String.valueOf(m.get("time")), true);
                if (seconds == null) throw new IllegalArgumentException("time: " + m.get("time"));
                boolean exact = !"type".equalsIgnoreCase(String.valueOf(m.get("match")));
                Set<String> worlds = new LinkedHashSet<>();
                Object w = m.get("worlds");
                if (w instanceof List<?> list) for (Object o : list) worlds.add(String.valueOf(o));
                rules.add(new Rule(id, item, seconds, exact, worlds));
                origin.put(id, f);
                nextId = Math.max(nextId, id + 1);
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, Msg.console("items-rule-failed", "file", name, "preview", m.get("preview")), e);
            }
        }
    }

    /**
     * 存檔：每個檔案寫回它自己的規則（主執行緒序列化物品，背景寫檔，依序寫入）。
     */
    public void save() {
        Map<File, List<Map<String, Object>>> byFile = new LinkedHashMap<>();
        byFile.put(file, new ArrayList<>());
        for (File f : new java.util.HashSet<>(origin.values())) byFile.putIfAbsent(f, new ArrayList<>());
        for (Rule r : rules) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.id());
            m.put("item", Base64.getEncoder().encodeToString(r.item().serializeAsBytes()));
            m.put("preview", preview(r.item()));
            m.put("time", TimeUtil.toConfig(r.seconds()));
            m.put("match", r.exact() ? "exact" : "type");
            m.put("worlds", new ArrayList<>(r.worlds()));
            File target = origin.computeIfAbsent(r.id(), k -> file);
            byFile.computeIfAbsent(target, k -> new ArrayList<>()).add(m);
        }
        origin.keySet().removeIf(id -> get(id) == null);
        Map<File, String> contents = new LinkedHashMap<>();
        for (Map.Entry<File, List<Map<String, Object>>> e : byFile.entrySet()) {
            YamlConfiguration y = new YamlConfiguration();
            y.options().setHeader(List.of(
                    "DropTimer item rules / 物品規則",
                    "Edit with /dt item. List order = priority. 請用 /dt item 介面編輯，列表順序 = 優先順序",
                    "match: exact = full NBT 完整 NBT；type = item type only 只比種類",
                    "worlds: empty = all worlds 空 = 所有世界",
                    "More files can be placed in items/ (subfolders allowed). 可在 items/ 資料夾（含子資料夾）分類放更多規則檔"));
            y.set("rules", e.getValue());
            contents.put(e.getKey(), y.saveToString());
        }
        Runnable write = () -> {
            synchronized (writeLock) {
                for (Map.Entry<File, String> e : contents.entrySet()) {
                    try {
                        File f = e.getKey();
                        if (f.getParentFile() != null) f.getParentFile().mkdirs();
                        java.nio.file.Path tmp = f.toPath().resolveSibling(f.getName() + ".tmp");
                        java.nio.file.Files.writeString(tmp, e.getValue(), java.nio.charset.StandardCharsets.UTF_8);
                        java.nio.file.Files.move(tmp, f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException ex) {
                        plugin.getLogger().log(Level.SEVERE, Msg.console("items-save-failed", "file", e.getKey().getName()), ex);
                    }
                }
            }
        };
        if (plugin.isEnabled()) {
            org.bukkit.Bukkit.getScheduler().runTaskAsynchronously(plugin, write);
        } else {
            write.run();
        }
    }

    private void rebuildIndex() {
        byType.clear();
        for (Rule r : rules) byType.computeIfAbsent(r.item().getType(), k -> new ArrayList<>()).add(r);
    }

    // ---------------------------------------------------------------- 比對

    /** 找出命中的規則：完整 NBT 優先，再看只比種類；同類型依列表順序 */
    public Rule match(ItemStack stack, String world) {
        if (stack == null) return null;
        List<Rule> candidates = byType.get(stack.getType());
        if (candidates == null) return null;
        for (Rule r : candidates) if (r.exact() && r.appliesTo(world) && r.matches(stack)) return r;
        for (Rule r : candidates) if (!r.exact() && r.appliesTo(world)) return r;
        return null;
    }

    /** 找出物品完全相同（完整 NBT）的規則 */
    public Rule findSameItem(ItemStack stack) {
        for (Rule r : rules) if (r.exact() && r.item().isSimilar(stack)) return r;
        return null;
    }

    // ---------------------------------------------------------------- 編輯

    public List<Rule> all() {
        return Collections.unmodifiableList(rules);
    }

    public int indexOf(int id) {
        for (int i = 0; i < rules.size(); i++) if (rules.get(i).id() == id) return i;
        return -1;
    }

    public Rule get(int id) {
        int i = indexOf(id);
        return i < 0 ? null : rules.get(i);
    }

    public int nextId() {
        return nextId;
    }

    /** 新增或取代規則，放在 index 位置，並存檔 */
    public Rule put(Rule rule, int index) {
        int old = indexOf(rule.id());
        if (old >= 0) rules.remove(old);
        index = Math.max(0, Math.min(index, rules.size()));
        rules.add(index, rule);
        nextId = Math.max(nextId, rule.id() + 1);
        rebuildIndex();
        save();
        return rule;
    }

    public boolean remove(int id) {
        int i = indexOf(id);
        if (i < 0) return false;
        rules.remove(i);
        rebuildIndex();
        save();
        return true;
    }

    // ---------------------------------------------------------------- 顯示

    public static String preview(ItemStack item) {
        String s = item.getType().name();
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName() && meta.displayName() != null) {
            s += " \"" + PlainTextComponentSerializer.plainText().serialize(meta.displayName()) + "\"";
        }
        return s;
    }
}
