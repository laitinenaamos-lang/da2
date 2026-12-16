/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.bukkit.Bukkit
 *  org.bukkit.plugin.Plugin
 */
package dev.rsnpc;

import dev.rsnpc.RsNpcPlugin;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

public class Economy {
    private final RsNpcPlugin plugin;

    public Economy(RsNpcPlugin plugin) {
        this.plugin = plugin;
    }

    private Plugin coins() {
        Plugin p = Bukkit.getPluginManager().getPlugin("Coins");
        return p != null && p.isEnabled() ? p : null;
    }

    public boolean available() {
        return this.coins() != null;
    }

    public boolean deposit(UUID id, double amount) {
        Plugin coins = this.coins();
        if (coins == null) {
            return false;
        }
        try {
            Object balances = coins.getClass().getMethod("getBalances", new Class[0]).invoke((Object)coins, new Object[0]);
            balances.getClass().getMethod("deposit", UUID.class, Double.TYPE).invoke(balances, id, amount);
            return true;
        }
        catch (ReflectiveOperationException e) {
            this.plugin.getLogger().warning("Could not pay through Coins: " + String.valueOf(e));
            return false;
        }
    }

    public double balance(UUID id) {
        Plugin coins = this.coins();
        if (coins == null) {
            return 0.0;
        }
        try {
            Object balances = coins.getClass().getMethod("getBalances", new Class[0]).invoke((Object)coins, new Object[0]);
            Object v = balances.getClass().getMethod("get", UUID.class).invoke(balances, id);
            return ((Number)v).doubleValue();
        }
        catch (ReflectiveOperationException e) {
            this.plugin.getLogger().warning("Could not read balance through Coins: " + String.valueOf(e));
            return 0.0;
        }
    }

    public boolean withdraw(UUID id, double amount) {
        Plugin coins = this.coins();
        if (coins == null) {
            return false;
        }
        try {
            Object balances = coins.getClass().getMethod("getBalances", new Class[0]).invoke((Object)coins, new Object[0]);
            Object ok = balances.getClass().getMethod("withdraw", UUID.class, Double.TYPE).invoke(balances, id, amount);
            return Boolean.TRUE.equals(ok);
        }
        catch (ReflectiveOperationException e) {
            this.plugin.getLogger().warning("Could not withdraw through Coins: " + String.valueOf(e));
            return false;
        }
    }
}
