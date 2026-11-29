package clre20.dropTimer.command;

import clre20.dropTimer.DropTimer;
import clre20.dropTimer.gui.RuleListGui;
import clre20.dropTimer.rule.Rule;
import clre20.dropTimer.util.Msg;
import clre20.dropTimer.util.TimeUtil;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * /dt 指令。所有文字在 messages.yml。
 */
public final class DtCommand implements TabExecutor {

    private static final String P_USE = "droptimer.use";
    private static final String P_SET = "droptimer.set";
    private static final String P_WORLD = "droptimer.world";
    private static final String P_ITEM = "droptimer.item";
    private static final String P_RELOAD = "droptimer.reload";
    public static final String P_VERSION = "droptimer.version";

    private static final List<String> TIMES = List.of("0:30", "1:00", "5:00", "10:00", "never");

    private final DropTimer plugin;

    public DtCommand(DropTimer plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender s, @NotNull Command cmd, @NotNull String label, String[] a) {
        if (a.length == 0) {
            if (!check(s, P_USE)) return true;
            status(s);
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "help" -> {
                if (check(s, P_USE)) help(s);
            }
            case "info" -> {
                if (check(s, P_USE)) info(s);
            }
            case "set" -> {
                if (check(s, P_SET)) set(s, a);
            }
            case "world" -> {
                if (check(s, P_WORLD)) world(s, a);
            }
            case "item" -> {
                if (check(s, P_ITEM)) item(s, a);
            }
            case "reload" -> {
                if (check(s, P_RELOAD)) reload(s);
            }
            case "version" -> {
                if (check(s, P_VERSION)) plugin.updater().reply(s);
            }
            default -> Msg.say(s, "command.unknown");
        }
        return true;
    }

    private boolean check(CommandSender s, String perm) {
        if (s.hasPermission(perm)) return true;
        Msg.say(s, "command.no-permission");
        return false;
    }

    private static String scope(Integer worldSeconds) {
        return Msg.t(worldSeconds == null ? "command.scope-global" : "command.scope-world");
    }

    // ---------------------------------------------------------------- 子指令

    private void status(CommandSender s) {
        Msg.tell(s, "status.header", "version", plugin.getPluginMeta().getVersion());
        Msg.tell(s, "status.author");
        if (s instanceof Player p) {
            String w = p.getWorld().getName();
            Integer ws = plugin.config().getWorldSeconds(w);
            Msg.tell(s, "status.world", "world", w, "time", TimeUtil.format(plugin.despawn().worldEffective(w)),
                    "scope", scope(ws));
        } else {
            Msg.tell(s, "status.global", "time", TimeUtil.format(plugin.config().getGlobalSeconds()));
        }
        Msg.tell(s, "status.help-hint");
    }

    private void help(CommandSender s) {
        Msg.tell(s, "help.header");
        line(s, P_USE, "help.status");
        line(s, P_USE, "help.info");
        line(s, P_SET, "help.set");
        line(s, P_WORLD, "help.world");
        line(s, P_WORLD, "help.world-set");
        line(s, P_ITEM, "help.item");
        line(s, P_ITEM, "help.item-add");
        line(s, P_RELOAD, "help.reload");
        line(s, P_VERSION, "help.version");
        Msg.tell(s, "help.time-format");
    }

    private void line(CommandSender s, String perm, String key) {
        if (s.hasPermission(perm)) Msg.tell(s, key);
    }

    private void info(CommandSender s) {
        Msg.tell(s, "info.header");
        Msg.tell(s, "info.global", "time", TimeUtil.format(plugin.config().getGlobalSeconds()));
        Msg.tell(s, "info.worlds");
        Set<String> names = new LinkedHashSet<>();
        for (World w : Bukkit.getWorlds()) names.add(w.getName());
        names.addAll(plugin.config().getWorldSettings().keySet());
        for (String w : names) {
            Integer ws = plugin.config().getWorldSeconds(w);
            String loaded = Bukkit.getWorld(w) == null ? Msg.t("info.not-loaded") : "";
            if (ws == null) {
                Msg.tell(s, "info.world-follow", "world", w,
                        "time", TimeUtil.format(plugin.config().getGlobalSeconds()), "loaded", loaded);
            } else {
                Msg.tell(s, "info.world-set", "world", w, "time", TimeUtil.format(ws), "loaded", loaded);
            }
        }
        List<Rule> rules = plugin.rules().all();
        Msg.tell(s, rules.isEmpty() ? "info.rules-none" : "info.rules", "count", rules.size());
        int ext = plugin.despawn().extendedCount();
        if (ext > 0) Msg.tell(s, "info.extended", "count", ext);
    }

    private void set(CommandSender s, String[] a) {
        if (a.length < 2) {
            Msg.say(s, "usage.set");
            return;
        }
        int seconds;
        if (a[1].equalsIgnoreCase("default")) {
            seconds = TimeUtil.VANILLA;
        } else {
            Integer v = TimeUtil.parse(a[1], true);
            if (v == null) {
                Msg.say(s, "command.format-error");
                return;
            }
            seconds = v;
        }
        plugin.config().setGlobal(seconds);
        int n = plugin.despawn().applyAll();
        Msg.say(s, "set.done", "time", TimeUtil.format(seconds), "count", n);
        neverWarn(s, seconds);
    }

    private void world(CommandSender s, String[] a) {
        if (a.length < 2) {
            Msg.say(s, "usage.world");
            return;
        }
        String name = a[1];
        // Bukkit 找世界不分大小寫，統一成真正的世界名稱，否則設定會對不上
        World found = Bukkit.getWorld(name);
        if (found != null) name = found.getName();
        boolean known = Bukkit.getWorld(name) != null || plugin.config().getWorldSeconds(name) != null;

        if (a.length == 2) {
            if (!known) {
                Msg.say(s, "world.not-found", "world", name);
                return;
            }
            Integer ws = plugin.config().getWorldSeconds(name);
            Msg.say(s, "world.show", "world", name, "time", TimeUtil.format(plugin.despawn().worldEffective(name)),
                    "scope", scope(ws));
            return;
        }
        if (!a[2].equalsIgnoreCase("set") || a.length < 4) {
            Msg.say(s, "usage.world-set");
            return;
        }
        if (!known) {
            Msg.say(s, "world.not-found", "world", name);
            return;
        }
        Integer seconds;
        if (a[3].equalsIgnoreCase("default")) {
            seconds = null;
        } else {
            seconds = TimeUtil.parse(a[3], true);
            if (seconds == null) {
                Msg.say(s, "command.format-error");
                return;
            }
        }
        plugin.config().setWorld(name, seconds);
        int n = plugin.despawn().applyAll();
        if (seconds == null) {
            Msg.say(s, "world.follow", "world", name, "time", TimeUtil.format(plugin.config().getGlobalSeconds()), "count", n);
        } else {
            Msg.say(s, "world.set", "world", name, "time", TimeUtil.format(seconds), "count", n);
            neverWarn(s, seconds);
        }
    }

    private void item(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) {
            Msg.say(s, "command.player-only");
            return;
        }
        if (a.length == 1) {
            new RuleListGui(plugin, 0).open(p);
            return;
        }
        if (!a[1].equalsIgnoreCase("add") || a.length < 3) {
            Msg.say(s, "usage.item");
            return;
        }
        Integer seconds = TimeUtil.parse(a[2], true);
        if (seconds == null) {
            Msg.say(s, "command.format-error");
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            Msg.say(s, "item.hand-empty");
            return;
        }
        Rule same = plugin.rules().findSameItem(hand);
        Rule saved;
        if (same != null) {
            saved = plugin.rules().put(new Rule(same.id(), same.item(), seconds, true, same.worlds()),
                    plugin.rules().indexOf(same.id()));
        } else {
            saved = plugin.rules().put(new Rule(plugin.rules().nextId(), hand, seconds, true, Set.of()),
                    plugin.rules().all().size());
        }
        int n = plugin.despawn().applyAll();
        Msg.say(s, same != null ? "item.updated" : "item.added", "id", saved.id(), "time", TimeUtil.format(seconds), "count", n);
        neverWarn(s, seconds);
    }

    private void reload(CommandSender s) {
        plugin.reloadAll();
        int n = plugin.despawn().applyAll();
        Msg.say(s, "command.reloaded", "count", n);
    }

    private void neverWarn(CommandSender s, int seconds) {
        if (seconds == TimeUtil.NEVER) {
            Msg.say(s, "command.never-warning");
        }
    }

    // ---------------------------------------------------------------- Tab

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command cmd, @NotNull String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            if (s.hasPermission(P_USE)) out.addAll(List.of("help", "info"));
            if (s.hasPermission(P_SET)) out.add("set");
            if (s.hasPermission(P_WORLD)) out.add("world");
            if (s.hasPermission(P_ITEM)) out.add("item");
            if (s.hasPermission(P_RELOAD)) out.add("reload");
            if (s.hasPermission(P_VERSION)) out.add("version");
        } else {
            String sub = a[0].toLowerCase(Locale.ROOT);
            if (sub.equals("set") && a.length == 2 && s.hasPermission(P_SET)) {
                out.addAll(TIMES);
                out.add("default");
            } else if (sub.equals("world") && s.hasPermission(P_WORLD)) {
                if (a.length == 2) {
                    for (World w : Bukkit.getWorlds()) out.add(w.getName());
                    for (Map.Entry<String, Integer> e : plugin.config().getWorldSettings().entrySet()) {
                        if (!out.contains(e.getKey())) out.add(e.getKey());
                    }
                } else if (a.length == 3) {
                    out.add("set");
                } else if (a.length == 4 && a[2].equalsIgnoreCase("set")) {
                    out.addAll(TIMES);
                    out.add("default");
                }
            } else if (sub.equals("item") && s.hasPermission(P_ITEM)) {
                if (a.length == 2) out.add("add");
                else if (a.length == 3 && a[1].equalsIgnoreCase("add")) out.addAll(TIMES);
            }
        }
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
