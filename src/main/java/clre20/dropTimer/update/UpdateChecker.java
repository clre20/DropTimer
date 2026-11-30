package clre20.dropTimer.update;

import clre20.dropTimer.DropTimer;
import clre20.dropTimer.command.DtCommand;
import clre20.dropTimer.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * 檢查 GitHub 最新 Release，只提示不下載。
 * 讀 github.com 的轉址（不走 api.github.com，不受每小時 60 次限制）；結果快取 10 分鐘、不定時輪詢。
 * 有新版本時，具備 droptimer.version 的玩家登入 3 秒後收到提醒（有 HttpHub 時由 HttpHub 統一提醒）。
 */
public final class UpdateChecker implements Listener {

    public enum State { NEW, LATEST, DEV, NONE, FAILED }

    public record Result(State state, String current, String latest) {
    }

    public static final String REPO = "clre20/DropTimer";
    public static final String URL = "https://github.com/" + REPO + "/releases";
    private static final long CACHE_MS = 10 * 60 * 1000L;
    private static final long FAIL_CACHE_MS = 60 * 1000L;

    private final DropTimer plugin;
    private final String current;
    private CompletableFuture<Result> cached;
    private long cachedAt;
    private long ttl = CACHE_MS;

    public UpdateChecker(DropTimer plugin) {
        this.plugin = plugin;
        this.current = plugin.getPluginMeta().getVersion();
    }

    /** 檢查結果（快取有效或正在查時直接用）；完成回呼在背景執行緒。 */
    public synchronized CompletableFuture<Result> check() {
        long now = System.currentTimeMillis();
        if (cached != null && (!cached.isDone() || now - cachedAt < ttl)) {
            return cached;
        }
        cachedAt = now;
        cached = UpdateLookup.latest(REPO, "DropTimer/" + current).handle((latest, err) -> {
            Result r;
            if (err != null) {
                r = new Result(State.FAILED, current, null);
            } else if (latest == null) {
                r = new Result(State.NONE, current, null);
            } else {
                int cmp = UpdateLookup.compare(latest, current);
                r = new Result(cmp > 0 ? State.NEW : cmp < 0 ? State.DEV : State.LATEST, current, latest);
            }
            synchronized (UpdateChecker.this) {
                ttl = r.state() == State.FAILED ? FAIL_CACHE_MS : CACHE_MS;
            }
            return r;
        });
        return cached;
    }

    /** 啟動時在後台輸出結果。 */
    public void logOnStartup() {
        check().thenAccept(r -> {
            if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, () -> plugin.getLogger().info(Msg.console("update-" + key(r), vars(r))));
            }
        });
    }

    /** /dt version */
    public void reply(CommandSender to) {
        Msg.say(to, "version.current", "current", current);
        if (!plugin.config().isUpdateCheckEnabled()) {
            Msg.say(to, "version.disabled");
            return;
        }
        Msg.say(to, "version.checking");
        UUID id = to instanceof Player p ? p.getUniqueId() : null;
        check().thenAccept(r -> {
            if (!plugin.isEnabled()) {
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> {
                CommandSender target = id == null ? Bukkit.getConsoleSender() : Bukkit.getPlayer(id);
                if (target != null) {
                    Msg.say(target, "version." + key(r), vars(r));
                }
            });
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        // 有 HttpHub 時由 HttpHub 統一提醒（避免重複提醒與重複查詢）
        if (!plugin.config().isUpdateNotifyOnJoin() || !p.hasPermission(DtCommand.P_VERSION)
                || Bukkit.getPluginManager().isPluginEnabled("HttpHub")) {
            return;
        }
        UUID id = p.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (Bukkit.getPlayer(id) == null) {
                return;
            }
            check().thenAccept(r -> {
                if (r.state() != State.NEW || !plugin.isEnabled()) {
                    return;
                }
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Player again = Bukkit.getPlayer(id);
                    if (again != null) {
                        Msg.say(again, "version.join-notify", vars(r));
                    }
                });
            });
        }, 60L);
    }

    private static String key(Result r) {
        return switch (r.state()) {
            case NEW -> "newer";
            case LATEST -> "latest";
            case DEV -> "dev";
            case NONE -> "none";
            case FAILED -> "failed";
        };
    }

    private static Object[] vars(Result r) {
        return new Object[]{"current", r.current(), "latest", r.latest() == null ? "-" : r.latest(), "url", URL};
    }
}
