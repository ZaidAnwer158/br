package dev.donutcore.sell;

import dev.donutcore.DonutCore;
import dev.donutcore.util.Msg;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows an item's sell price in its tooltip. Lines are added to items in player inventories
 * every second and tagged so they can be removed or updated cleanly later.
 */
public final class WorthLore {

    private final DonutCore plugin;
    private final NamespacedKey key;

    public WorthLore(DonutCore plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "worthlore");
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
        }, 20L, 20L);
    }

    public void refresh(Player p) {
        boolean enabled = plugin.getConfig().getBoolean("worth-lore.enabled", true);
        ItemStack[] contents = p.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack it = contents[i];
            if (it == null || it.getType().isAir()) continue;
            if (apply(it, enabled ? p : null)) p.getInventory().setItem(i, it);
        }
    }

    /** Removes our lines from an item (used before listing on the auction house). */
    public void strip(ItemStack item) {
        if (item != null && !item.getType().isAir()) apply(item, null);
    }

    /** Returns true if the item was changed. A null player means "remove our lines". */
    private boolean apply(ItemStack item, Player viewer) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        int old = pdc.getOrDefault(key, PersistentDataType.INTEGER, 0);

        List<Component> base = new ArrayList<>();
        List<Component> existing = meta.lore();
        if (existing != null) base.addAll(existing);
        if (old > 0 && base.size() >= old) {
            base = new ArrayList<>(base.subList(0, base.size() - old));
        }

        List<Component> added = new ArrayList<>();
        if (viewer != null) {
            double unit = plugin.worth().worth(item.getType());
            if (unit > 0) {
                double mult = plugin.worth().multiplier(viewer);
                for (String line : plugin.getConfig().getStringList("worth-lore.lines")) {
                    added.add(Msg.item(line,
                            Msg.p("unit", Msg.money(unit * mult)),
                            Msg.p("total", Msg.money(unit * mult * item.getAmount())),
                            Msg.p("amount", item.getAmount())));
                }
            }
        }

        List<Component> result = new ArrayList<>(base);
        result.addAll(added);
        List<Component> current = existing == null ? List.of() : existing;
        if (old == added.size() && result.equals(current)) return false;

        meta.lore(result.isEmpty() ? null : result);
        if (added.isEmpty()) pdc.remove(key);
        else pdc.set(key, PersistentDataType.INTEGER, added.size());
        item.setItemMeta(meta);
        return true;
    }
}
