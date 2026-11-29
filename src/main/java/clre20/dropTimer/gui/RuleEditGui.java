package clre20.dropTimer.gui;

import clre20.dropTimer.DropTimer;
import clre20.dropTimer.rule.Rule;
import clre20.dropTimer.util.Msg;
import clre20.dropTimer.util.TimeUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * 規則設定（3 排）。
 */
public final class RuleEditGui extends Gui {

    private static final int ITEM = 4, TIME = 10, MATCH = 12, WORLDS = 14, UP = 15, DOWN = 16,
            CANCEL = 18, DELETE = 22, SAVE = 26;

    private final DropTimer plugin;
    private final RuleDraft draft;
    private final int listPage;

    RuleEditGui(DropTimer plugin, RuleDraft draft, int listPage) {
        super(27, draft.isNew() ? Msg.t("gui.edit.title-new") : Msg.t("gui.edit.title", "id", draft.id));
        this.plugin = plugin;
        this.draft = draft;
        this.listPage = listPage;
    }

    /** 列表總數（新規則還沒加進去，所以 +1） */
    private int total() {
        int size = plugin.rules().all().size();
        return draft.isNew() ? size + 1 : size;
    }

    @Override
    protected void render() {
        draft.index = Math.max(0, Math.min(draft.index, total() - 1));

        ItemStack shown = draft.item.clone();
        ItemMeta meta = shown.getItemMeta();
        List<Component> lore = new ArrayList<>();
        if (meta.lore() != null) lore.addAll(meta.lore());
        if (!lore.isEmpty()) lore.add(Component.empty());
        lore.addAll(Msg.lore(RuleListGui.infoLines(draft.seconds, draft.exact, draft.worlds, draft.index, total())));
        lore.addAll(Msg.lore(Msg.lines("gui.edit.item-lore")));
        meta.lore(lore);
        shown.setItemMeta(meta);
        set(ITEM, shown);

        set(TIME, icon(Material.CLOCK, Msg.t("gui.edit.time.name", "time", TimeUtil.format(draft.seconds)),
                Msg.lines("gui.edit.time.lore")));

        set(MATCH, draft.exact
                ? icon(Material.NAME_TAG, Msg.t("gui.edit.match-exact.name"), Msg.lines("gui.edit.match-exact.lore"))
                : icon(Material.PAPER, Msg.t("gui.edit.match-type.name"), Msg.lines("gui.edit.match-type.lore")));

        set(WORLDS, icon(Material.COMPASS, draft.worlds.isEmpty() ? Msg.t("gui.edit.worlds.name-all")
                        : Msg.t("gui.edit.worlds.name", "count", draft.worlds.size()), worldLore()));

        Object[] pos = {"index", draft.index + 1, "total", total()};
        set(UP, draft.index > 0
                ? icon(Material.LIME_DYE, Msg.t("gui.edit.up.name"), Msg.lines("gui.edit.up.lore", pos))
                : icon(Material.GRAY_DYE, Msg.t("gui.edit.up.name-disabled"), Msg.lines("gui.edit.up.lore-disabled", pos)));
        set(DOWN, draft.index < total() - 1
                ? icon(Material.ORANGE_DYE, Msg.t("gui.edit.down.name"), Msg.lines("gui.edit.down.lore", pos))
                : icon(Material.GRAY_DYE, Msg.t("gui.edit.down.name-disabled"), Msg.lines("gui.edit.down.lore-disabled", pos)));

        set(CANCEL, icon(Material.BARRIER, Msg.t("gui.edit.cancel.name"), Msg.lines("gui.edit.cancel.lore")));
        if (!draft.isNew()) {
            set(DELETE, draft.deleteArmed
                    ? glow(icon(Material.LAVA_BUCKET, Msg.t("gui.edit.delete-confirm.name"), Msg.lines("gui.edit.delete-confirm.lore")))
                    : icon(Material.LAVA_BUCKET, Msg.t("gui.edit.delete.name"), Msg.lines("gui.edit.delete.lore")));
        }
        set(SAVE, icon(Material.LIME_CONCRETE, Msg.t("gui.edit.save.name"), Msg.lines("gui.edit.save.lore")));
        fillEmpty(0, 27);
    }

    private List<String> worldLore() {
        List<String> l = new ArrayList<>();
        if (draft.worlds.isEmpty()) l.add(Msg.t("gui.edit.worlds.all"));
        else for (String w : draft.worlds) l.add(Msg.t("gui.edit.worlds.entry", "world", w));
        l.addAll(Msg.lines("gui.edit.worlds.hint"));
        return l;
    }

    @Override
    public void onTopClick(Player player, int slot) {
        if (slot != DELETE && draft.deleteArmed) {
            draft.deleteArmed = false;
        }
        switch (slot) {
            case TIME -> askTime(player);
            case MATCH -> {
                draft.exact = !draft.exact;
                refresh();
            }
            case WORLDS -> new WorldSelectGui(plugin, this, draft).open(player);
            case UP -> {
                if (draft.index > 0) draft.index--;
                refresh();
            }
            case DOWN -> {
                if (draft.index < total() - 1) draft.index++;
                refresh();
            }
            case CANCEL -> new RuleListGui(plugin, listPage).open(player);
            case DELETE -> delete(player);
            case SAVE -> save(player);
            default -> refresh();
        }
    }

    private void askTime(Player player) {
        plugin.chatInput().ask(player, Msg.t("gui.edit.time.prompt"),
                text -> {
                    Integer v = TimeUtil.parse(text, true);
                    if (v == null) {
                        Msg.say(player, "gui.edit.time.invalid");
                    } else {
                        draft.seconds = v;
                        if (v == TimeUtil.NEVER) Msg.say(player, "command.never-warning");
                    }
                    open(player);
                },
                () -> open(player));
    }

    private void delete(Player player) {
        if (draft.isNew()) return;
        if (!draft.deleteArmed) {
            draft.deleteArmed = true;
            refresh();
            return;
        }
        plugin.rules().remove(draft.id);
        int n = plugin.despawn().applyAll();
        Msg.say(player, "gui.edit.deleted", "id", draft.id, "count", n);
        new RuleListGui(plugin, listPage).open(player);
    }

    private void save(Player player) {
        int id = draft.isNew() ? plugin.rules().nextId() : draft.id;
        if (!draft.isNew() && plugin.rules().get(id) == null) {
            Msg.say(player, "gui.edit.gone");
            new RuleListGui(plugin, listPage).open(player);
            return;
        }
        Rule rule = new Rule(id, draft.item, draft.seconds, draft.exact, draft.worlds);
        plugin.rules().put(rule, draft.index);
        int n = plugin.despawn().applyAll();
        Msg.say(player, "gui.edit.saved", "id", id, "time", TimeUtil.format(rule.seconds()), "count", n);
        new RuleListGui(plugin, draft.index / 45).open(player);
    }
}
