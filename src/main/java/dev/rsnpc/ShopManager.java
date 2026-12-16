/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.citizensnpcs.api.event.NPCRightClickEvent
 *  net.kyori.adventure.text.Component
 *  net.kyori.adventure.text.format.NamedTextColor
 *  net.kyori.adventure.text.format.TextColor
 *  org.bukkit.Bukkit
 *  org.bukkit.Material
 *  org.bukkit.Sound
 *  org.bukkit.configuration.ConfigurationSection
 *  org.bukkit.configuration.file.YamlConfiguration
 *  org.bukkit.entity.HumanEntity
 *  org.bukkit.entity.Player
 *  org.bukkit.event.EventHandler
 *  org.bukkit.event.Listener
 *  org.bukkit.event.inventory.ClickType
 *  org.bukkit.event.inventory.InventoryClickEvent
 *  org.bukkit.event.inventory.InventoryDragEvent
 *  org.bukkit.inventory.Inventory
 *  org.bukkit.inventory.InventoryHolder
 *  org.bukkit.inventory.ItemStack
 *  org.bukkit.inventory.PlayerInventory
 *  org.bukkit.inventory.meta.ItemMeta
 *  org.bukkit.plugin.Plugin
 */
package dev.rsnpc;

import dev.rsnpc.Gui;
import dev.rsnpc.RsNpcPlugin;
import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import net.citizensnpcs.api.event.NPCRightClickEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

public class ShopManager
implements Listener {
    private final RsNpcPlugin plugin;
    private final File file;
    private final Map<Material, Double> pool = new LinkedHashMap<Material, Double>();
    private final List<Material> current = new ArrayList<Material>();
    private long slotId = Long.MIN_VALUE;
    private final Random random = new Random();

    public ShopManager(RsNpcPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "shop.yml");
    }

    private ZoneId zone() {
        try {
            return ZoneId.of(this.plugin.getConfig().getString("timezone", "Europe/Paris"));
        }
        catch (Exception e) {
            return ZoneId.of("Europe/Paris");
        }
    }

    private long currentSlot() {
        ZonedDateTime n = ZonedDateTime.now(this.zone());
        return n.toLocalDate().toEpochDay() * 2L + (long)(n.getHour() >= 12 ? 1 : 0);
    }

    private ZonedDateTime nextRotation() {
        ZoneId z = this.zone();
        ZonedDateTime n = ZonedDateTime.now(z);
        if (n.getHour() < 12) {
            return n.toLocalDate().atTime(12, 0).atZone(z);
        }
        return n.toLocalDate().plusDays(1L).atStartOfDay(z);
    }

    private String timeLeft() {
        Duration d = Duration.between(ZonedDateTime.now(this.zone()), this.nextRotation());
        long s = Math.max(0L, d.getSeconds());
        return s / 3600L + "h " + s % 3600L / 60L + "m " + s % 60L + "s";
    }

    public void start() {
        this.load();
        long now = this.currentSlot();
        if (this.slotId != now) {
            this.slotId = now;
            this.rotate();
        } else {
            this.topUp();
        }
        Bukkit.getScheduler().runTaskTimer((Plugin)this.plugin, this::tick, 20L, 20L);
    }

    private void tick() {
        long now = this.currentSlot();
        if (now != this.slotId) {
            this.slotId = now;
            this.rotate();
        } else {
            this.refreshOpen();
        }
    }

    private void load() {
        Material m;
        this.pool.clear();
        this.current.clear();
        if (!this.file.exists()) {
            return;
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration((File)this.file);
        ConfigurationSection sec = cfg.getConfigurationSection("pool");
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                m = Material.matchMaterial((String)key);
                if (m == null) continue;
                this.pool.put(m, sec.getDouble(key));
            }
        }
        for (String s : cfg.getStringList("current")) {
            m = Material.matchMaterial((String)s);
            if (m == null || !this.pool.containsKey(m)) continue;
            this.current.add(m);
        }
        this.slotId = cfg.getLong("slot", Long.MIN_VALUE);
    }

    public void save() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (Map.Entry<Material, Double> entry : this.pool.entrySet()) {
            cfg.set("pool." + entry.getKey().name(), (Object)entry.getValue());
        }
        ArrayList<String> cur = new ArrayList<String>();
        for (Material m : this.current) {
            cur.add(m.name());
        }
        cfg.set("current", cur);
        cfg.set("slot", (Object)this.slotId);
        try {
            this.plugin.getDataFolder().mkdirs();
            cfg.save(this.file);
        }
        catch (IOException iOException) {
            this.plugin.getLogger().warning("Could not save shop.yml: " + String.valueOf(iOException));
        }
    }

    public Map<Material, Double> pool() {
        return this.pool;
    }

    public void setItem(Material m, double price) {
        this.pool.put(m, price);
        this.topUp();
        this.refreshOpen();
        this.save();
    }

    public boolean removeItem(Material m) {
        if (this.pool.remove(m) == null) {
            return false;
        }
        this.current.remove(m);
        this.topUp();
        this.refreshOpen();
        this.save();
        return true;
    }

    private void topUp() {
        ArrayList<Material> spare = new ArrayList<Material>(this.pool.keySet());
        spare.removeAll(this.current);
        Collections.shuffle(spare, this.random);
        for (Material m : spare) {
            if (this.current.size() >= 4) break;
            this.current.add(m);
        }
    }

    public void rotate() {
        ArrayList<Material> previous = new ArrayList<Material>(this.current);
        ArrayList<Material> fresh = new ArrayList<Material>(this.pool.keySet());
        fresh.removeAll(previous);
        Collections.shuffle(fresh, this.random);
        ArrayList<Material> next = new ArrayList<Material>();
        for (Material m : fresh) {
            if (next.size() >= 4) break;
            next.add(m);
        }
        if (next.size() < 4) {
            ArrayList<Material> rest = new ArrayList<Material>(this.pool.keySet());
            rest.removeAll(next);
            Collections.shuffle(rest, this.random);
            for (Material m : rest) {
                if (next.size() >= 4) break;
                next.add(m);
            }
        }
        this.current.clear();
        this.current.addAll(next);
        this.refreshOpen();
        this.save();
    }

    public void open(Player p, boolean canSell) {
        Gui.ShopHolder holder = new Gui.ShopHolder(canSell);
        Inventory inv = Bukkit.createInventory((InventoryHolder)holder, (int)9, (Component)Component.text((String)"Rotation Shop", (TextColor)TextColor.color((int)Integer.parseInt(this.plugin.shopColorHex(), 16))));
        holder.setInventory(inv);
        this.fill(inv, canSell);
        p.openInventory(inv);
    }

    private void fill(Inventory inv, boolean canSell) {
        inv.clear();
        String left = this.timeLeft();
        for (int i = 0; i < this.current.size() && i < 4; ++i) {
            Material m = this.current.get(i);
            Double price = this.pool.get(m);
            if (price == null) continue;
            ArrayList<Object> lore = new ArrayList<Object>();
            lore.add(Gui.text("Sell 1: " + ShopManager.fmt(price) + " coins", (TextColor)NamedTextColor.GOLD));
            lore.add(Component.empty());
            if (canSell) {
                lore.add(Gui.text("Left/Right click: sell 1", (TextColor)NamedTextColor.GRAY));
                lore.add(Gui.text("Shift click: sell all", (TextColor)NamedTextColor.GRAY));
            } else {
                lore.add(Gui.text("Visit Violet to sell items", (TextColor)NamedTextColor.RED));
            }
            lore.add(Component.empty());
            lore.add(Gui.text("Resets in: " + left, (TextColor)NamedTextColor.AQUA));
            inv.setItem(1 + 2 * i, Gui.item(m, null, false, lore.toArray(new Component[0])));
        }
    }

    private void refreshOpen() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Inventory top = p.getOpenInventory().getTopInventory();
            InventoryHolder inventoryHolder = top.getHolder();
            if (!(inventoryHolder instanceof Gui.ShopHolder)) continue;
            Gui.ShopHolder h = (Gui.ShopHolder)inventoryHolder;
            this.fill(top, h.canSell);
        }
    }

    @EventHandler
    public void onNpcClick(NPCRightClickEvent e) {
        if ("violet".equals(e.getNPC().data().get("rsnpc-kind"))) {
            this.open(e.getClicker(), true);
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        InventoryHolder inventoryHolder = top.getHolder();
        if (!(inventoryHolder instanceof Gui.ShopHolder)) {
            return;
        }
        Gui.ShopHolder h = (Gui.ShopHolder)inventoryHolder;
        e.setCancelled(true);
        HumanEntity humanEntity = e.getWhoClicked();
        if (!(humanEntity instanceof Player)) {
            return;
        }
        Player p = (Player)humanEntity;
        if (!top.equals((Object)e.getClickedInventory())) {
            return;
        }
        int slot = e.getSlot();
        if (slot < 1 || slot > 7 || slot % 2 == 0) {
            return;
        }
        int index = (slot - 1) / 2;
        if (index >= this.current.size()) {
            return;
        }
        ClickType click = e.getClick();
        if (click != ClickType.LEFT && click != ClickType.RIGHT && click != ClickType.SHIFT_LEFT && click != ClickType.SHIFT_RIGHT) {
            return;
        }
        if (!h.canSell) {
            p.sendMessage(Gui.text("You can only sell items by talking to Violet.", (TextColor)NamedTextColor.RED));
            return;
        }
        Material m = this.current.get(index);
        Double price = this.pool.get(m);
        if (price == null) {
            return;
        }
        this.sell(p, m, price, click.isShiftClick());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Gui.ShopHolder) {
            e.setCancelled(true);
        }
    }

    private boolean isCustom(ItemStack it) {
        if (!it.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = it.getItemMeta();
        return meta.hasDisplayName() || meta.hasLore();
    }

    private void sell(Player p, Material m, double price, boolean all) {
        if (!this.plugin.economy().available()) {
            p.sendMessage(Gui.text("The Coins plugin is not installed, selling is unavailable.", (TextColor)NamedTextColor.RED));
            return;
        }
        PlayerInventory inv = p.getInventory();
        ItemStack[] contents = inv.getStorageContents();
        int need = all ? Integer.MAX_VALUE : 1;
        int taken = 0;
        for (int i = 0; i < contents.length && taken < need; ++i) {
            ItemStack it = contents[i];
            if (it == null || it.getType() != m || this.isCustom(it)) continue;
            int take = Math.min(it.getAmount(), need - taken);
            taken += take;
            if (take >= it.getAmount()) {
                contents[i] = null;
                continue;
            }
            it.setAmount(it.getAmount() - take);
        }
        if (taken == 0) {
            p.sendMessage(Gui.text("You don't have any " + ShopManager.pretty(m) + " to sell.", (TextColor)NamedTextColor.RED));
            return;
        }
        double total = price * (double)taken;
        if (!this.plugin.economy().deposit(p.getUniqueId(), total)) {
            p.sendMessage(Gui.text("Payment failed, nothing was sold.", (TextColor)NamedTextColor.RED));
            return;
        }
        inv.setStorageContents(contents);
        p.sendMessage(Gui.text("Sold " + taken + "x " + ShopManager.pretty(m) + " for " + ShopManager.fmt(total) + " coins.", (TextColor)NamedTextColor.GREEN));
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.2f);
    }

    static String pretty(Material m) {
        return m.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    static String fmt(double v) {
        if (v == Math.floor(v)) {
            return String.format(Locale.US, "%,d", (long)v);
        }
        return String.format(Locale.US, "%,.2f", v);
    }
}

