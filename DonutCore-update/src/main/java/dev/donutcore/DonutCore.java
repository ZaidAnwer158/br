package dev.donutcore;

import dev.donutcore.admin.AdminCommand;
import dev.donutcore.admin.StatsCommand;
import dev.donutcore.afk.AfkRewardTask;
import dev.donutcore.auction.AuctionCommand;
import dev.donutcore.auction.AuctionManager;
import dev.donutcore.board.BoardManager;
import dev.donutcore.combat.CombatManager;
import dev.donutcore.data.DataManager;
import dev.donutcore.economy.EconomyCommands;
import dev.donutcore.home.HomeCommands;
import dev.donutcore.listener.GeneralListener;
import dev.donutcore.menu.MenuListener;
import dev.donutcore.sell.SellCommands;
import dev.donutcore.sell.WorthLore;
import dev.donutcore.sell.WorthManager;
import dev.donutcore.shop.ShopCommand;
import dev.donutcore.shop.ShopManager;
import dev.donutcore.teleport.LocationsManager;
import dev.donutcore.teleport.RtpCommand;
import dev.donutcore.teleport.RtpManager;
import dev.donutcore.teleport.SpawnCommands;
import dev.donutcore.teleport.TeleportManager;
import dev.donutcore.teleport.TpaCommands;
import dev.donutcore.teleport.TpaManager;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.List;

public final class DonutCore extends JavaPlugin {

    private static DonutCore instance;

    private DataManager data;
    private LocationsManager locations;
    private WorthManager worth;
    private WorthLore worthLore;
    private ShopManager shop;
    private AuctionManager auctions;
    private CombatManager combat;
    private TeleportManager teleports;
    private TpaManager tpa;
    private RtpManager rtp;
    private BoardManager boards;

    public static DonutCore get() {
        return instance;
    }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        saveIfMissing("worth.yml");
        saveIfMissing("shop.yml");

        data = new DataManager(this);
        locations = new LocationsManager(this);
        worth = new WorthManager(this);
        worthLore = new WorthLore(this);
        shop = new ShopManager(this);
        auctions = new AuctionManager(this);
        combat = new CombatManager(this);
        teleports = new TeleportManager(this);
        tpa = new TpaManager(this);
        rtp = new RtpManager(this);
        boards = new BoardManager(this);

        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(data, this);
        pm.registerEvents(new MenuListener(), this);
        pm.registerEvents(combat, this);
        pm.registerEvents(teleports, this);
        pm.registerEvents(boards, this);
        pm.registerEvents(new GeneralListener(this), this);

        EconomyCommands eco = new EconomyCommands(this);
        for (String c : List.of("balance", "pay", "baltop", "eco", "shards")) register(c, eco);

        SellCommands sell = new SellCommands(this);
        register("sell", sell);
        register("worth", sell);

        register("shop", new ShopCommand(this));
        register("auctionhouse", new AuctionCommand(this));

        HomeCommands homes = new HomeCommands(this);
        for (String c : List.of("home", "sethome", "delhome")) register(c, homes);

        TpaCommands tpaCommands = new TpaCommands(this);
        for (String c : List.of("tpa", "tpahere", "tpaccept", "tpdeny")) register(c, tpaCommands);

        register("rtp", new RtpCommand(this));

        SpawnCommands spawn = new SpawnCommands(this);
        for (String c : List.of("spawn", "setspawn", "afk", "setafk")) register(c, spawn);

        register("stats", new StatsCommand(this));
        register("donutcore", new AdminCommand(this));

        data.startTasks();
        auctions.startTasks();
        combat.startTask();
        boards.startTask();
        new AfkRewardTask(this).start();
        worthLore.start();

        getLogger().info("DonutCore enabled.");
    }

    @Override
    public void onDisable() {
        if (auctions != null) auctions.saveNow();
        if (data != null) data.shutdown();
    }

    public void reloadAll() {
        reloadConfig();
        worth.load();
        shop.load();
        boards.restart();
    }

    private void saveIfMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) saveResource(name, false);
    }

    private void register(String name, CommandExecutor executor) {
        PluginCommand cmd = getCommand(name);
        if (cmd == null) {
            getLogger().warning("Command missing from plugin.yml: " + name);
            return;
        }
        cmd.setExecutor(executor);
        if (executor instanceof TabCompleter tc) cmd.setTabCompleter(tc);
    }

    public DataManager data() { return data; }
    public LocationsManager locations() { return locations; }
    public WorthManager worth() { return worth; }
    public WorthLore worthLore() { return worthLore; }
    public ShopManager shop() { return shop; }
    public AuctionManager auctions() { return auctions; }
    public CombatManager combat() { return combat; }
    public TeleportManager teleports() { return teleports; }
    public TpaManager tpa() { return tpa; }
    public RtpManager rtp() { return rtp; }
    public BoardManager boards() { return boards; }
}
