/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.bukkit.command.CommandExecutor
 *  org.bukkit.command.TabCompleter
 *  org.bukkit.event.Listener
 *  org.bukkit.plugin.Plugin
 *  org.bukkit.plugin.java.JavaPlugin
 */
package dev.rsnpc;

import dev.rsnpc.Commands;
import dev.rsnpc.Economy;
import dev.rsnpc.ShopManager;
import dev.rsnpc.TownNpcManager;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.TabCompleter;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public class RsNpcPlugin
extends JavaPlugin {
    private Economy economy;
    private ShopManager shop;
    private TownNpcManager towns;
    private DarkAuctionManager auction;

    public void onEnable() {
        this.saveDefaultConfig();
        this.economy = new Economy(this);
        this.shop = new ShopManager(this);
        this.towns = new TownNpcManager(this);
        this.auction = new DarkAuctionManager(this);
        this.getServer().getPluginManager().registerEvents((Listener)this.shop, (Plugin)this);
        this.getServer().getPluginManager().registerEvents((Listener)this.towns, (Plugin)this);
        this.getServer().getPluginManager().registerEvents((Listener)this.auction, (Plugin)this);
        Commands commands = new Commands(this);
        for (String name : new String[]{"rs", "rsnpc", "spawntownnpc", "editnpc", "setresttime", "startpoint", "sidepoint", "endpoint", "pathconfirrm", "da", "darkauction", "da:rigg", "da:setstartingprice", "da:forcenextphase", "da:forcestop", "da:setitem"}) {
            if (this.getCommand(name) == null) continue;
            this.getCommand(name).setExecutor((CommandExecutor)commands);
            this.getCommand(name).setTabCompleter((TabCompleter)commands);
        }
        this.shop.start();
        this.towns.start();
        this.auction.start();
        if (!this.economy.available()) {
            this.getLogger().warning("Coins plugin not found: shop sales will be refused until it is installed.");
        }
    }

    public void onDisable() {
        if (this.shop != null) {
            this.shop.save();
        }
        if (this.auction != null) {
            this.auction.shutdown();
        }
        if (this.towns != null) {
            this.towns.shutdown();
            this.towns.save();
        }
    }

    public String shopNameText() {
        return this.getConfig().getString("shop.npc-name", "FemboyHass");
    }

    public String shopColorHex() {
        String hex = this.getConfig().getString("shop.npc-color", "#FFB6C1").replace("#", "");
        return hex.matches("[0-9a-fA-F]{6}") ? hex : "FFB6C1";
    }

    public String shopSkin() {
        return this.getConfig().getString("shop.npc-skin", "mangkorn5kdlove");
    }

    public int shopLookRange() {
        return Math.max(1, this.getConfig().getInt("shop.look-range", 8));
    }

    public Economy economy() {
        return this.economy;
    }

    public ShopManager shop() {
        return this.shop;
    }

    public TownNpcManager towns() {
        return this.towns;
    }

    public DarkAuctionManager auction() {
        return this.auction;
    }
}

