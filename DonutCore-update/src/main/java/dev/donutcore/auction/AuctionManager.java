package dev.donutcore.auction;

import dev.donutcore.DonutCore;
import dev.donutcore.data.PlayerData;
import dev.donutcore.util.FileUtil;
import dev.donutcore.util.Items;
import dev.donutcore.util.Msg;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Player auction house. Data lives in auctions.yml (items stored with Paper's byte serialization). */
public final class AuctionManager {

    private final DonutCore plugin;
    private final File file;
    private final Map<UUID, Listing> active = new LinkedHashMap<>();
    private final Map<UUID, List<ItemStack>> claims = new HashMap<>();
    private boolean dirty;

    public AuctionManager(DonutCore plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "auctions.yml");
        load();
    }

    // ---------- storage ----------

    private static String encode(ItemStack item) {
        return Base64.getEncoder().encodeToString(item.serializeAsBytes());
    }

    private static ItemStack decode(String data) {
        return ItemStack.deserializeBytes(Base64.getDecoder().decode(data));
    }

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection ls = y.getConfigurationSection("listings");
        if (ls != null) {
            for (String key : ls.getKeys(false)) {
                ConfigurationSection s = ls.getConfigurationSection(key);
                if (s == null) continue;
                try {
                    UUID id = UUID.fromString(key);
                    active.put(id, new Listing(id, UUID.fromString(s.getString("seller", "")),
                            s.getString("seller-name", "?"), decode(s.getString("item", "")),
                            s.getDouble("price"), s.getLong("created"), s.getLong("expires")));
                } catch (Exception e) {
                    plugin.getLogger().warning("Skipping broken auction listing " + key + ": " + e.getMessage());
                }
            }
        }
        ConfigurationSection cs = y.getConfigurationSection("claims");
        if (cs != null) {
            for (String key : cs.getKeys(false)) {
                try {
                    List<ItemStack> list = new ArrayList<>();
                    for (String b64 : cs.getStringList(key)) list.add(decode(b64));
                    if (!list.isEmpty()) claims.put(UUID.fromString(key), list);
                } catch (Exception e) {
                    plugin.getLogger().warning("Skipping broken auction claims for " + key + ": " + e.getMessage());
                }
            }
        }
    }

    private String serialize() {
        YamlConfiguration y = new YamlConfiguration();
        for (Listing l : active.values()) {
            String p = "listings." + l.id() + ".";
            y.set(p + "seller", l.seller().toString());
            y.set(p + "seller-name", l.sellerName());
            y.set(p + "item", encode(l.item()));
            y.set(p + "price", l.price());
            y.set(p + "created", l.created());
            y.set(p + "expires", l.expires());
        }
        for (Map.Entry<UUID, List<ItemStack>> e : claims.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            y.set("claims." + e.getKey(), e.getValue().stream().map(AuctionManager::encode).toList());
        }
        return y.saveToString();
    }

    public void saveNow() {
        FileUtil.writeAtomic(file, serialize());
        dirty = false;
    }

    private void saveAsync() {
        String content = serialize();
        dirty = false;
        plugin.data().runIo(() -> FileUtil.writeAtomic(file, content));
    }

    public void startTasks() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            expireListings();
            if (dirty) saveAsync();
        }, 20L * 30, 20L * 30);
    }

    private void expireListings() {
        List<Listing> expired = active.values().stream().filter(Listing::expired).toList();
        for (Listing l : expired) {
            active.remove(l.id());
            claims.computeIfAbsent(l.seller(), k -> new ArrayList<>()).add(l.item());
            dirty = true;
            Player seller = Bukkit.getPlayer(l.seller());
            if (seller != null) Msg.send(seller, "ah-expired");
        }
    }

    // ---------- queries ----------

    public Listing get(UUID id) {
        return active.get(id);
    }

    public List<Listing> listings(String filter) {
        String f = filter == null ? null : filter.toLowerCase(Locale.ROOT);
        return active.values().stream()
                .filter(l -> !l.expired())
                .filter(l -> f == null || matches(l.item(), f))
                .sorted(Comparator.comparingLong(Listing::created).reversed())
                .toList();
    }

    public List<Listing> listingsOf(UUID seller) {
        return active.values().stream().filter(l -> l.seller().equals(seller))
                .sorted(Comparator.comparingLong(Listing::created).reversed()).toList();
    }

    public List<ItemStack> claims(UUID player) {
        return claims.getOrDefault(player, List.of());
    }

    private static boolean matches(ItemStack item, String filter) {
        return item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ').contains(filter);
    }

    public int limit(Player player) {
        int max = plugin.getConfig().getInt("auction.default-max-listings", 5);
        for (int i = 1; i <= 100; i++) {
            if (player.hasPermission("donutcore.ah.limit." + i)) max = Math.max(max, i);
        }
        return max;
    }

    // ---------- actions ----------

    public void list(Player player, double price) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            Msg.send(player, "ah-no-item");
            return;
        }
        List<String> blacklist = plugin.getConfig().getStringList("auction.blacklist");
        for (String b : blacklist) {
            Material m = Material.matchMaterial(b);
            if (m == hand.getType()) {
                Msg.send(player, "ah-blacklisted");
                return;
            }
        }
        double min = plugin.getConfig().getDouble("auction.min-price", 1);
        double max = plugin.getConfig().getDouble("auction.max-price", 1e12);
        if (price < min || price > max) {
            Msg.send(player, "ah-price-range", Msg.p("min", Msg.money(min)), Msg.p("max", Msg.money(max)));
            return;
        }
        int limit = limit(player);
        if (listingsOf(player.getUniqueId()).size() >= limit) {
            Msg.send(player, "ah-limit", Msg.p("limit", limit));
            return;
        }
        ItemStack item = hand.clone();
        plugin.worthLore().strip(item);
        player.getInventory().setItemInMainHand(null);
        long now = System.currentTimeMillis();
        long duration = plugin.getConfig().getLong("auction.listing-hours", 48) * 3600_000L;
        Listing l = new Listing(UUID.randomUUID(), player.getUniqueId(), player.getName(), item, price, now, now + duration);
        active.put(l.id(), l);
        dirty = true;
        Msg.send(player, "ah-listed", Msg.p("amount", item.getAmount()),
                Msg.c("item", itemName(item)), Msg.p("price", Msg.money(price)));
    }

    public void buy(Player buyer, UUID id) {
        Listing l = active.get(id);
        if (l == null || l.expired()) {
            Msg.send(buyer, "ah-gone");
            return;
        }
        if (l.seller().equals(buyer.getUniqueId())) {
            Msg.send(buyer, "ah-own");
            return;
        }
        PlayerData b = plugin.data().get(buyer);
        if (!b.takeMoney(l.price())) {
            Msg.send(buyer, "not-enough-money");
            return;
        }
        active.remove(id);
        dirty = true;
        double tax = l.price() * plugin.getConfig().getDouble("auction.tax-percent", 0) / 100.0;
        plugin.data().get(l.seller()).addMoney(l.price() - tax);
        Items.give(buyer, l.item().clone());
        Component name = itemName(l.item());
        Msg.send(buyer, "ah-bought", Msg.p("amount", l.item().getAmount()), Msg.c("item", name),
                Msg.p("price", Msg.money(l.price())), Msg.p("player", l.sellerName()));
        Player seller = Bukkit.getPlayer(l.seller());
        if (seller != null) {
            Msg.send(seller, "ah-sold", Msg.p("amount", l.item().getAmount()), Msg.c("item", name),
                    Msg.p("price", Msg.money(l.price() - tax)), Msg.p("player", buyer.getName()));
        }
    }

    public void cancel(Player player, UUID id) {
        Listing l = active.get(id);
        if (l == null || !l.seller().equals(player.getUniqueId())) {
            Msg.send(player, "ah-gone");
            return;
        }
        active.remove(id);
        dirty = true;
        Items.give(player, l.item().clone());
        Msg.send(player, "ah-cancelled");
    }

    public void claim(Player player, int index) {
        List<ItemStack> list = claims.get(player.getUniqueId());
        if (list == null || index < 0 || index >= list.size()) return;
        ItemStack item = list.remove(index);
        if (list.isEmpty()) claims.remove(player.getUniqueId());
        dirty = true;
        Items.give(player, item);
        Msg.send(player, "ah-claimed");
    }

    public static Component itemName(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName() && meta.displayName() != null) return meta.displayName();
        return Component.text(Items.pretty(item.getType()));
    }
}
