package dev.rsnpc;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.event.NPCRightClickEvent;
import net.citizensnpcs.api.event.NPCSpawnEvent;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.trait.LookClose;
import net.citizensnpcs.trait.SkinTrait;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Dark Auction: an NPC-bound auction house with 5 lots and a never-ending
 * closed -> preview -> bidding -> ended cycle that is based on real time
 * (epoch millis), so it keeps running across restarts and with nobody online.
 */
public class DarkAuctionManager implements Listener {
    public enum Phase { CLOSED, PREVIEW, BIDDING, ENDED }

    private enum AdminKind { RIG, POOL }

    // ---- layout of the 54 slot GUI ----
    private static final int[] COL = {0, 2, 4, 6, 8};
    private static final int[] PAPER = {37, 38, 39, 40, 41};
    private static final int EMERALD = 43;
    private static final int[] RIG_SLOTS = {2, 3, 4, 5, 6};
    private static final long ENDED_DISPLAY_MS = 20L * 60L * 1000L;
    private static final long HOUR = 3600L * 1000L;
    private static final java.util.Set<String> ADMIN_CMDS = new java.util.HashSet<>(java.util.Arrays.asList(
        "da:rigg", "da:setitem", "da:setstartingprice", "da:forcenextphase", "da:forcestop"));

    // ---- data ----
    private static final class Bid {
        UUID who; String name; double amount; long time;
    }

    private static final class Lot {
        ItemStack item; double start; long endAt; boolean awarded;
        String winnerName; double winnerBid;
        final List<Bid> bids = new ArrayList<>();
        Bid top() { return bids.isEmpty() ? null : bids.get(bids.size() - 1); }
    }

    private static final class PoolEntry {
        ItemStack item; double price;
        PoolEntry(ItemStack i, double p) { item = i; price = p; }
    }

    private static final class Prompt {
        final Lot lot; final long expires;
        Prompt(Lot l, long e) { lot = l; expires = e; }
    }

    private static final class Target {
        final AdminKind kind; final int slot;
        Target(AdminKind k, int s) { kind = k; slot = s; }
    }

    public static final class DaHolder implements InventoryHolder {
        int selected = -1;
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    public static final class AdminHolder implements InventoryHolder {
        final AdminKind kind;
        Inventory inv;
        AdminHolder(AdminKind k) { kind = k; }
        @Override public Inventory getInventory() { return inv; }
    }

    private final RsNpcPlugin plugin;
    private final File file;
    private final Random random = new Random();
    private final NamespacedKey priceKey;
    private final NamespacedKey decoKey;

    private Phase phase = Phase.CLOSED;
    private long phaseEnd;
    private long cooldownEnd;
    private final List<Lot> lots = new ArrayList<>();
    private final PoolEntry[] pool = new PoolEntry[54];
    private final ItemStack[] rigItems = new ItemStack[5];
    private final double[] rigPrices = new double[5];
    private final Map<UUID, Double> escrow = new HashMap<>();
    private final Map<UUID, List<ItemStack>> pending = new HashMap<>();
    private final Map<UUID, Prompt> prompts = new HashMap<>();
    private final Map<UUID, Target> targets = new HashMap<>();
    private final Map<Integer, Location> lastSeen = new HashMap<>();
    private final Map<Integer, Boolean> wasNear = new HashMap<>();
    private long lookTicks = 0L;
    private boolean dirty;

    public DarkAuctionManager(RsNpcPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "darkauction.yml");
        this.priceKey = new NamespacedKey(plugin, "da_price");
        this.decoKey = new NamespacedKey(plugin, "da_deco");
        java.util.Arrays.fill(rigPrices, Double.NaN);
    }

    // =====================================================================
    // lifecycle
    // =====================================================================

    public void start() {
        load();
        long now = System.currentTimeMillis();
        if (phaseEnd == 0L && lots.isEmpty()) {
            newRound(now);
        }
        Bukkit.getScheduler().runTaskTimer((Plugin) plugin, this::tick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer((Plugin) plugin, this::tickLook, 40L, 5L);
        Bukkit.getScheduler().runTaskLater((Plugin) plugin, () -> {
            for (NPC npc : CitizensAPI.getNPCRegistry()) {
                if (isDa(npc)) applyNpc(npc);
            }
        }, 60L);
    }

    public void shutdown() {
        saveNow();
    }

    private void newRound(long now) {
        pickLots();
        phase = Phase.CLOSED;
        phaseEnd = now + randomMs(2, 5);
        cooldownEnd = phaseEnd;
        saveNow();
    }

    private long randomMs(int minHours, int maxHours) {
        double h = minHours + random.nextDouble() * (maxHours - minHours);
        return (long) (h * HOUR);
    }

    // =====================================================================
    // phase machine
    // =====================================================================

    private void tick() {
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (int guard = 0; guard < 6; guard++) {
            if (!advance(now)) break;
            changed = true;
        }
        if (changed) saveNow();
        else if (dirty) saveNow();
        // per-lot end (lots can end at different times thanks to the anti-snipe)
        if (phase == Phase.BIDDING) {
            boolean any = false;
            for (Lot l : lots) {
                if (!l.awarded && now >= l.endAt) { award(l); any = true; }
            }
            if (any) saveNow();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            InventoryHolder h = p.getOpenInventory().getTopInventory().getHolder();
            if (h instanceof DaHolder) render((DaHolder) h, p);
        }
        expirePrompts(now);
    }

    /** returns true if a phase change happened */
    private boolean advance(long now) {
        switch (phase) {
            case CLOSED:
                if (now >= phaseEnd) {
                    phase = Phase.PREVIEW;
                    phaseEnd = now + randomMs(2, 5);
                    return true;
                }
                return false;
            case PREVIEW:
                if (now >= phaseEnd) {
                    phase = Phase.BIDDING;
                    long end = now + randomMs(3, 6);
                    for (Lot l : lots) l.endAt = end;
                    phaseEnd = end;
                    announce("The Dark Auction is now open for bidding!");
                    return true;
                }
                return false;
            case BIDDING: {
                for (Lot l : lots) {
                    if (!l.awarded && now >= l.endAt) award(l);
                }
                boolean allDone = true;
                for (Lot l : lots) if (!l.awarded) allDone = false;
                if (allDone) {
                    finishBidding(now);
                    return true;
                }
                return false;
            }
            case ENDED:
                if (now >= phaseEnd) {
                    lots.clear();
                    pickLots();
                    phase = Phase.CLOSED;
                    phaseEnd = Math.max(cooldownEnd, now + 60_000L);
                    return true;
                }
                return false;
        }
        return false;
    }

    private void finishBidding(long now) {
        // refund everything still held in the auction
        for (Map.Entry<UUID, Double> en : new ArrayList<>(escrow.entrySet())) {
            double left = round(en.getValue());
            if (left > 0.0) {
                plugin.economy().deposit(en.getKey(), left);
                Player p = Bukkit.getPlayer(en.getKey());
                if (p != null) {
                    p.sendMessage(line(Component.text("Dark Auction over. ", NamedTextColor.GRAY),
                        Component.text(fmt(left) + sym() + " returned to your balance.", NamedTextColor.GREEN)));
                }
            }
        }
        escrow.clear();
        phase = Phase.ENDED;
        phaseEnd = now + ENDED_DISPLAY_MS;
        cooldownEnd = now + randomMs(2, 5);
    }

    private void award(Lot lot) {
        lot.awarded = true;
        Bid top = lot.top();
        if (top == null) {
            lot.winnerName = null;
            lot.winnerBid = 0.0;
            return;
        }
        lot.winnerName = top.name;
        lot.winnerBid = top.amount;
        escrow.merge(top.who, -top.amount, Double::sum);
        if (escrow.getOrDefault(top.who, 0.0) < 0.0) escrow.put(top.who, 0.0);
        ItemStack give = clean(lot.item.clone());
        Player p = Bukkit.getPlayer(top.who);
        Component name = lot.item.effectiveName();
        if (p != null && p.isOnline()) {
            p.sendMessage(line(Component.text("You won ", NamedTextColor.GREEN), name,
                Component.text(" in the Dark Auction for " + fmt(top.amount) + sym() + "!", NamedTextColor.GREEN)));
            Where w = deliver(p, give);
            sayWhere(p, w);
        } else {
            pending.computeIfAbsent(top.who, k -> new ArrayList<>()).add(give);
        }
        dirty = true;
    }

    private void announce(String msg) {
        // quiet by default: only players standing at the NPC hear it
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (nearNpc(p, 32.0)) {
                p.sendMessage(Gui.text(msg, NamedTextColor.GOLD));
            }
        }
    }

    // ---- admin forcing ----

    public String forceNextPhase() {
        long now = System.currentTimeMillis();
        switch (phase) {
            case BIDDING:
                for (Lot l : lots) l.endAt = now;
                break;
            default:
                phaseEnd = now;
        }
        for (int i = 0; i < 6; i++) if (!advance(now)) break;
        saveNow();
        return "Dark Auction is now in the " + phase.name().toLowerCase(Locale.ROOT) + " phase.";
    }

    public String forceStop() {
        if (phase != Phase.BIDDING) {
            return "Bidding is not running right now (phase: " + phase.name().toLowerCase(Locale.ROOT) + ").";
        }
        long now = System.currentTimeMillis();
        for (Lot l : lots) l.endAt = now;
        for (int i = 0; i < 6; i++) if (!advance(now)) break;
        saveNow();
        return "Bidding stopped. Winners were paid out.";
    }

    // =====================================================================
    // choosing lots
    // =====================================================================

    private double defaultPrice() {
        return Math.max(1.0, plugin.getConfig().getDouble("darkauction.default-starting-price", 1000.0));
    }

    private void pickLots() {
        lots.clear();
        Lot[] slots = new Lot[5];
        for (int i = 0; i < 5; i++) {
            if (rigItems[i] != null) {
                double pr = Double.isNaN(rigPrices[i]) || rigPrices[i] <= 0 ? defaultPrice() : rigPrices[i];
                slots[i] = newLot(rigItems[i], pr);
                rigItems[i] = null;
                rigPrices[i] = Double.NaN;
            }
        }
        List<PoolEntry> candidates = new ArrayList<>();
        for (PoolEntry e : pool) if (e != null && e.item != null) candidates.add(e);
        Collections.shuffle(candidates, random);
        int ci = 0;
        for (int i = 0; i < 5; i++) {
            if (slots[i] != null) continue;
            if (ci >= candidates.size()) break;
            PoolEntry e = candidates.get(ci++);
            double pr = e.price <= 0 ? defaultPrice() : e.price;
            slots[i] = newLot(e.item, pr);
        }
        for (Lot l : slots) if (l != null) lots.add(l);
    }

    private Lot newLot(ItemStack item, double start) {
        Lot l = new Lot();
        l.item = clean(item.clone());
        l.start = start;
        return l;
    }

    // =====================================================================
    // bidding
    // =====================================================================

    private double inc() { return plugin.getConfig().getDouble("darkauction.bid-increment", 50.0); }
    private double firstInc() { return plugin.getConfig().getDouble("darkauction.first-bid-increment", 1.0); }

    private double minNext(Lot lot) {
        Bid t = lot.top();
        return t == null ? round(lot.start + firstInc()) : round(t.amount + inc());
    }

    private double committed(UUID id) {
        double c = 0.0;
        for (Lot l : lots) {
            Bid t = l.top();
            if (!l.awarded && t != null && t.who.equals(id)) c += t.amount;
        }
        return c;
    }

    private double ownTop(Lot lot, UUID id) {
        Bid t = lot.top();
        return (!lot.awarded && t != null && t.who.equals(id)) ? t.amount : 0.0;
    }

    private double highestOwn(Lot lot, UUID id) {
        double best = 0.0;
        for (Bid b : lot.bids) if (b.who.equals(id) && b.amount > best) best = b.amount;
        return best;
    }

    /** the most this player could bid on this lot right now (balance + money held in the DA) */
    public double maxBid(UUID id, Lot lot) {
        double held = escrow.getOrDefault(id, 0.0);
        double busy = committed(id) - ownTop(lot, id);
        return round(plugin.economy().balance(id) + held - busy);
    }

    private boolean biddable(Lot lot, long now) {
        return phase == Phase.BIDDING && !lot.awarded && now < lot.endAt;
    }

    private void placeBid(Player p, Lot lot, double amount) {
        long now = System.currentTimeMillis();
        if (!lots.contains(lot) || !biddable(lot, now)) {
            p.sendMessage(Gui.text("Bidding on that item is over.", NamedTextColor.RED));
            return;
        }
        if (!plugin.economy().available()) {
            p.sendMessage(Gui.text("The Coins plugin is not installed, bidding is unavailable.", NamedTextColor.RED));
            return;
        }
        amount = round(amount);
        double min = minNext(lot);
        if (amount + 1e-9 < min) {
            p.sendMessage(Gui.text("Your bid must be at least " + fmt(min) + sym() + ".", NamedTextColor.RED));
            return;
        }
        UUID id = p.getUniqueId();
        double max = maxBid(id, lot);
        if (amount > max + 1e-9) {
            p.sendMessage(Gui.text("You can't afford that. Your max bid is " + fmt(max) + sym() + ".", NamedTextColor.RED));
            return;
        }
        double held = escrow.getOrDefault(id, 0.0);
        double newCommitted = committed(id) - ownTop(lot, id) + amount;
        double need = round(newCommitted - held);
        if (need > 0.0) {
            if (!plugin.economy().withdraw(id, need)) {
                p.sendMessage(Gui.text("Payment failed, your bid was not placed.", NamedTextColor.RED));
                return;
            }
            escrow.put(id, round(held + need));
        }
        Bid previous = lot.top();
        Bid b = new Bid();
        b.who = id; b.name = p.getName(); b.amount = amount; b.time = now;
        lot.bids.add(b);
        if (lot.bids.size() > 100) lot.bids.remove(0);
        if (lot.endAt - now < 20_000L) lot.endAt = now + 20_000L;

        Component itemName = lot.item.effectiveName();
        p.sendMessage(line(Component.text("You have placed a bid of ", NamedTextColor.GREEN),
            Component.text(fmt(amount) + sym(), NamedTextColor.GOLD),
            Component.text(" on ", NamedTextColor.GREEN), itemName, Component.text("!", NamedTextColor.GREEN)));
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.2f);

        if (previous != null && !previous.who.equals(id)) {
            Player out = Bukkit.getPlayer(previous.who);
            if (out != null) {
                out.sendMessage(line(Component.text("\u231B Someone has outbid you! ", NamedTextColor.RED),
                    Component.text("New Bid: ", NamedTextColor.GOLD),
                    Component.text(fmt(amount) + sym(), NamedTextColor.GOLD),
                    Component.text(" on ", NamedTextColor.GOLD), itemName,
                    Component.text("! ", NamedTextColor.GOLD),
                    Component.text("(" + p.getName() + ")", NamedTextColor.GRAY)));
                out.playSound(out.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.8f);
            }
        }
        saveNow();
        refreshOpen();
    }

    // =====================================================================
    // delivering items
    // =====================================================================

    private enum Where { INVENTORY, ENDER_CHEST, DROPPED }

    private Where deliver(Player p, ItemStack it) {
        Map<Integer, ItemStack> left = p.getInventory().addItem(it);
        if (left.isEmpty()) return Where.INVENTORY;
        Where w = Where.ENDER_CHEST;
        for (ItemStack rest : left.values()) {
            Map<Integer, ItemStack> left2 = p.getEnderChest().addItem(rest);
            for (ItemStack r2 : left2.values()) {
                Item dropped = p.getWorld().dropItem(p.getLocation(), r2);
                dropped.setOwner(p.getUniqueId());
                w = Where.DROPPED;
            }
        }
        return w;
    }

    private void sayWhere(Player p, Where w) {
        if (w == Where.ENDER_CHEST) {
            p.sendMessage(Gui.text("Your inventory was full, so the item may be in your ender chest.", NamedTextColor.YELLOW));
        } else if (w == Where.DROPPED) {
            p.sendMessage(Gui.text("Your inventory and ender chest were full, so the item was dropped at your feet.", NamedTextColor.YELLOW));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        if (!pending.containsKey(id)) return;
        Bukkit.getScheduler().runTaskLater((Plugin) plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            List<ItemStack> items = pending.remove(id);
            if (p == null || items == null) return;
            p.sendMessage(Gui.text("You won " + items.size() + " item(s) in the Dark Auction while you were away!", NamedTextColor.GREEN));
            Where worst = Where.INVENTORY;
            for (ItemStack it : items) {
                Where w = deliver(p, it);
                if (w.ordinal() > worst.ordinal()) worst = w;
            }
            sayWhere(p, worst);
            saveNow();
        }, 40L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        prompts.remove(e.getPlayer().getUniqueId());
    }

    // =====================================================================
    // NPC
    // =====================================================================

    private String npcName() {
        String hex = plugin.getConfig().getString("darkauction.npc-color", "#8B0000").replace("#", "");
        if (!hex.matches("[0-9a-fA-F]{6}")) hex = "8B0000";
        StringBuilder sb = new StringBuilder("\u00a7x");
        for (char c : hex.toCharArray()) sb.append('\u00a7').append(c);
        return sb + plugin.getConfig().getString("darkauction.npc-name", "Dark Auctioneer");
    }

    private String npcSkin() { return plugin.getConfig().getString("darkauction.npc-skin", "GrimReaper"); }
    private int lookRange() { return Math.max(1, plugin.getConfig().getInt("darkauction.look-range", plugin.shopLookRange())); }
    private double radius() { return Math.max(1.0, plugin.getConfig().getDouble("darkauction.command-radius", 5.0)); }

    private boolean isDa(NPC npc) {
        return "darkauction".equals(npc.data().get("rsnpc-kind"));
    }

    public void spawnNpc(Player p) {
        NPC npc = CitizensAPI.getNPCRegistry().createNPC(EntityType.PLAYER, npcName());
        npc.data().setPersistent("rsnpc-kind", "darkauction");
        ((SkinTrait) npc.getOrAddTrait(SkinTrait.class)).setSkinName(npcSkin());
        npc.setProtected(true);
        npc.data().setPersistent(NPC.Metadata.COLLIDABLE, false);
        applyNpc(npc);
        Location l = p.getLocation();
        Location at = new Location(l.getWorld(), l.getBlockX() + 0.5, l.getY(), l.getBlockZ() + 0.5, l.getYaw(), l.getPitch());
        npc.spawn(at);
        for (long delay : new long[]{2L, 40L}) {
            Bukkit.getScheduler().runTaskLater((Plugin) plugin, () -> {
                if (npc.isSpawned()) {
                    Location eye = npc.getEntity().getLocation().add(0.0, 1.62, 0.0);
                    npc.faceLocation(eye.add(at.getDirection().multiply(10)));
                }
            }, delay);
        }
    }

    private void applyNpc(NPC npc) {
        String wanted = npcName();
        if (!wanted.equals(npc.getName())) npc.setName(wanted);
        SkinTrait skin = (SkinTrait) npc.getOrAddTrait(SkinTrait.class);
        if (skin.getSkinName() == null || !skin.getSkinName().equalsIgnoreCase(npcSkin())) skin.setSkinName(npcSkin());
        LookClose look = (LookClose) npc.getOrAddTrait(LookClose.class);
        look.lookClose(true);
        look.setRange((double) lookRange());
    }

    @EventHandler
    public void onNpcSpawn(NPCSpawnEvent e) {
        NPC npc = e.getNPC();
        if (isDa(npc)) {
            Bukkit.getScheduler().runTaskLater((Plugin) plugin, () -> applyNpc(npc), 5L);
        }
    }

    /** same player tracking as the Rotation Shop NPC: look at the nearest player, remember where they went */
    private void tickLook() {
        double range = lookRange();
        double rangeSq = range * range;
        lookTicks++;
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            if (!isDa(npc) || !npc.isSpawned()) continue;
            Location here = npc.getEntity().getLocation();
            Player nearest = null;
            double best = rangeSq;
            for (Player pl : here.getWorld().getPlayers()) {
                if (pl.getGameMode() == GameMode.SPECTATOR) continue;
                double d = pl.getLocation().distanceSquared(here);
                if (d <= best) { best = d; nearest = pl; }
            }
            int id = npc.getId();
            if (nearest != null) {
                lastSeen.put(id, nearest.getEyeLocation());
                wasNear.put(id, true);
                continue;
            }
            Location seen = lastSeen.get(id);
            boolean justLeft = wasNear.getOrDefault(id, false);
            wasNear.put(id, false);
            if (seen == null || seen.getWorld() == null || !seen.getWorld().equals(here.getWorld())) continue;
            if (!justLeft && lookTicks % 8L != 0L) continue;
            npc.faceLocation(seen);
        }
    }

    private boolean nearNpc(Player p, double r) {
        double rr = r * r;
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            if (!isDa(npc) || !npc.isSpawned()) continue;
            Location l = npc.getEntity().getLocation();
            if (l.getWorld().equals(p.getWorld()) && l.distanceSquared(p.getLocation()) <= rr) return true;
        }
        return false;
    }

    @EventHandler
    public void onNpcClick(NPCRightClickEvent e) {
        if (isDa(e.getNPC())) open(e.getClicker());
    }

    // =====================================================================
    // commands
    // =====================================================================

    public boolean command(CommandSender sender, String name, String[] args) {
        switch (name) {
            case "da":
            case "darkauction": {
                if (args.length >= 1 && sender.hasPermission("rsnpc.admin")) {
                    String sub = "da:" + args[0].toLowerCase(Locale.ROOT);
                    if (ADMIN_CMDS.contains(sub)) {
                        return command(sender, sub, java.util.Arrays.copyOfRange(args, 1, args.length));
                    }
                }
                if (!(sender instanceof Player)) { say(sender, "Only players can use this command.", NamedTextColor.RED); return true; }
                Player p = (Player) sender;
                if (!nearNpc(p, radius())) {
                    say(p, "You need to be next to the Dark Auction NPC to use this.", NamedTextColor.RED);
                    return true;
                }
                open(p);
                return true;
            }
        }
        if (!sender.hasPermission("rsnpc.admin")) { say(sender, "You don't have permission.", NamedTextColor.RED); return true; }
        switch (name) {
            case "da:forcenextphase":
                say(sender, forceNextPhase(), NamedTextColor.GREEN);
                return true;
            case "da:forcestop":
                say(sender, forceStop(), NamedTextColor.GREEN);
                return true;
        }
        if (!(sender instanceof Player)) { say(sender, "Only players can use this command.", NamedTextColor.RED); return true; }
        Player p = (Player) sender;
        switch (name) {
            case "da:rigg":
                openRig(p);
                return true;
            case "da:setitem":
                openPool(p);
                return true;
            case "da:setstartingprice": {
                Target t = targets.get(p.getUniqueId());
                if (t == null) {
                    say(p, "Shift-click an item in /da:rigg or /da:setitem first.", NamedTextColor.RED);
                    return true;
                }
                if (args.length < 1) { say(p, "Usage: /da:setstartingprice <amount>", NamedTextColor.RED); return true; }
                double v = parseAmount(args[0]);
                if (Double.isNaN(v) || v <= 0) { say(p, "That is not a valid amount.", NamedTextColor.RED); return true; }
                v = round(v);
                if (t.kind == AdminKind.RIG) {
                    if (rigItems[t.slot] == null) { say(p, "That slot is empty now.", NamedTextColor.RED); return true; }
                    rigPrices[t.slot] = v;
                } else {
                    PoolEntry e = pool[t.slot];
                    if (e == null) { say(p, "That slot is empty now.", NamedTextColor.RED); return true; }
                    e.price = v;
                }
                targets.remove(p.getUniqueId());
                saveNow();
                say(p, "Starting price set to " + fmt(v) + sym() + ".", NamedTextColor.GREEN);
                if (t.kind == AdminKind.RIG) openRig(p); else openPool(p);
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent e) {
        String msg = e.getMessage();
        if (msg.length() < 4 || !msg.regionMatches(true, 1, "da:", 0, 3)) return;
        String[] parts = msg.substring(1).trim().split("\\s+");
        String name = parts[0].toLowerCase(Locale.ROOT);
        if (!ADMIN_CMDS.contains(name)) return;
        e.setCancelled(true);
        command(e.getPlayer(), name, java.util.Arrays.copyOfRange(parts, 1, parts.length));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onConsoleCommand(ServerCommandEvent e) {
        String msg = e.getCommand();
        if (msg.length() < 3 || !msg.regionMatches(true, 0, "da:", 0, 3)) return;
        String[] parts = msg.trim().split("\\s+");
        String name = parts[0].toLowerCase(Locale.ROOT);
        if (!ADMIN_CMDS.contains(name)) return;
        e.setCancelled(true);
        command(e.getSender(), name, java.util.Arrays.copyOfRange(parts, 1, parts.length));
    }

    private static void say(CommandSender s, String text, NamedTextColor c) {
        s.sendMessage(Gui.text(text, c));
    }

    // =====================================================================
    // player GUI
    // =====================================================================

    /**
     * Prefixes the title with the custom background glyph from the Dark Auction resource pack, so everything
     * except the real slots looks like flat filler (the same trick SantPack2 uses for its ender/warp menus).
     */
    private Component bgTitle(char glyph, Component title) {
        if (!plugin.getConfig().getBoolean("darkauction.use-gui-background", true)) return title;
        Component bg = Component.text("\uf801" + glyph + "\uf802", NamedTextColor.WHITE)
            .font(net.kyori.adventure.key.Key.key("darkauction", "gui"));
        return bg.append(title.font(net.kyori.adventure.key.Key.key("minecraft", "default")));
    }

    public void open(Player p) {
        DaHolder holder = new DaHolder();
        Inventory inv = Bukkit.createInventory(holder, 54,
            bgTitle('\ue100', Component.text("Dark Auction", TextColor.color(0xAA0000)).decoration(TextDecoration.BOLD, true)));
        holder.inv = inv;
        render(holder, p);
        p.openInventory(inv);
    }

    private void refreshOpen() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            InventoryHolder h = p.getOpenInventory().getTopInventory().getHolder();
            if (h instanceof DaHolder) render((DaHolder) h, p);
        }
    }

    // ---- item builders ----

    private String sym() { return plugin.getConfig().getString("darkauction.coin-symbol", "\u26C3"); }

    private ItemStack base(Material m, String modelKey) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        applyModel(meta, modelKey);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        it.setItemMeta(meta);
        return it;
    }

    private void applyModel(ItemMeta meta, String key) {
        if (key == null || key.isBlank()) return;
        NamespacedKey nk = NamespacedKey.fromString(key.toLowerCase(Locale.ROOT));
        if (nk != null) meta.setItemModel(nk);
    }

    private String model(String path, String def) {
        return plugin.getConfig().getString("darkauction.models." + path, def);
    }

    private Material mat(String path, Material def) {
        Material m = Material.matchMaterial(plugin.getConfig().getString("darkauction.materials." + path, def.name()));
        return m == null ? def : m;
    }

    private ItemStack filler() {
        return Gui.filler();
    }

    private ItemStack named(ItemStack it, Component name, Component... lore) {
        ItemMeta meta = it.getItemMeta();
        meta.displayName(name.decoration(TextDecoration.ITALIC, false));
        if (lore.length > 0) {
            List<Component> l = new ArrayList<>();
            for (Component c : lore) l.add(c.decoration(TextDecoration.ITALIC, false));
            meta.lore(l);
        } else {
            meta.lore(null);
        }
        it.setItemMeta(meta);
        return it;
    }

    private Component label(String label, String value, NamedTextColor valueColor) {
        return Component.text(label + ": ", NamedTextColor.WHITE).append(Component.text(value, valueColor));
    }

    /** a copy of the lot's item with its lore replaced by the auction info */
    private ItemStack lotItem(Lot lot, Component... lore) {
        ItemStack it = lot.item.clone();
        it.setAmount(Math.max(1, Math.min(it.getAmount(), 64)));
        ItemMeta meta = it.getItemMeta();
        Component name = it.effectiveName();
        if (!meta.hasDisplayName()) name = name.color(NamedTextColor.YELLOW);
        meta.displayName(name.decoration(TextDecoration.ITALIC, false));
        List<Component> l = new ArrayList<>();
        l.add(Component.empty());
        for (Component c : lore) l.add(c.decoration(TextDecoration.ITALIC, false));
        meta.lore(l);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP, ItemFlag.HIDE_ENCHANTS);
        it.setItemMeta(meta);
        return it;
    }

    private void render(DaHolder h, Player viewer) {
        Inventory inv = h.inv;
        long now = System.currentTimeMillis();
        ItemStack fill = filler();
        for (int i = 0; i < 54; i++) inv.setItem(i, fill);
        UUID me = viewer.getUniqueId();
        Component closed = Component.text("Bidding closed", NamedTextColor.RED);

        for (int i = 0; i < 5; i++) {
            if (i >= lots.size()) {
                inv.setItem(COL[i], named(base(Material.CLOCK, model("closed-clock", "darkauction:closed_clock")),
                    Component.text("No item", NamedTextColor.GRAY)));
                inv.setItem(18 + COL[i], named(base(mat("scale", Material.PHANTOM_MEMBRANE), model("closed-scale", "darkauction:closed_scale")),
                    Component.text("No item", NamedTextColor.GRAY)));
                continue;
            }
            Lot lot = lots.get(i);
            int c = COL[i];
            boolean lotEnded = phase == Phase.ENDED || (phase == Phase.BIDDING && (lot.awarded || now >= lot.endAt));
            ItemStack clock;
            ItemStack item;
            ItemStack scale;
            if (phase == Phase.CLOSED) {
                clock = named(base(Material.CLOCK, model("closed-clock", "darkauction:closed_clock")), closed);
                String key = lot.item.getType().getKey().getKey();
                String pattern = plugin.getConfig().getString("darkauction.models.closed-item-pattern", "darkauction:closed_item");
                item = named(base(lot.item.getType(), pattern.replace("%item%", key)), closed);
                scale = named(base(mat("scale", Material.PHANTOM_MEMBRANE), model("closed-scale", "darkauction:closed_scale")), closed);
            } else if (phase == Phase.PREVIEW) {
                clock = named(new ItemStack(Material.CLOCK),
                    Component.text(fmtTime(phaseEnd - now) + " Till bidding starts", NamedTextColor.GREEN));
                item = lotItem(lot, label("Starting Value", fmt(lot.start) + sym(), NamedTextColor.GOLD));
                scale = named(base(mat("scale", Material.PHANTOM_MEMBRANE), model("scale", "darkauction:scale")),
                    Component.text("Bidding Not Open Yet", NamedTextColor.YELLOW));
            } else if (!lotEnded) {
                clock = named(new ItemStack(Material.CLOCK),
                    Component.text("Bidding ends in " + fmtTime(lot.endAt - now), NamedTextColor.GREEN));
                Bid t = lot.top();
                item = lotItem(lot,
                    label("Starting Value", fmt(lot.start) + sym(), NamedTextColor.GOLD),
                    label("Current Bid", t == null ? "None" : fmt(t.amount) + sym(), NamedTextColor.GOLD),
                    label("Current Bidder", t == null ? "None" : t.name, NamedTextColor.GOLD));
                boolean sel = h.selected == i;
                scale = named(base(mat("scale", Material.PHANTOM_MEMBRANE),
                    sel ? model("scale-selected", "darkauction:scale_selected") : model("scale", "darkauction:scale")),
                    Component.text("Bidding Open", NamedTextColor.GREEN));
                if (sel) glint(scale);
            } else {
                clock = named(new ItemStack(Material.CLOCK), Component.text("Bidding ended", NamedTextColor.RED));
                Bid t = lot.top();
                String who = lot.awarded ? lot.winnerName : (t == null ? null : t.name);
                double fin = lot.awarded ? lot.winnerBid : (t == null ? 0 : t.amount);
                item = lotItem(lot,
                    label("Starting Value", fmt(lot.start) + sym(), NamedTextColor.GOLD),
                    who == null ? Component.text("Nobody bid on this item.", NamedTextColor.GRAY)
                        : label("Winner", who, NamedTextColor.GOLD),
                    who == null ? Component.empty() : label("Winning Bid", fmt(fin) + sym(), NamedTextColor.GOLD));
                boolean sel = h.selected == i;
                scale = named(base(mat("scale", Material.PHANTOM_MEMBRANE),
                    sel ? model("scale-selected", "darkauction:scale_selected") : model("scale", "darkauction:scale")),
                    Component.text("Bidding ended", NamedTextColor.RED));
                if (sel) glint(scale);
            }
            inv.setItem(c, clock);
            inv.setItem(9 + c, item);
            inv.setItem(18 + c, scale);
        }

        // bid history + emerald for the selected item
        if (h.selected >= 0 && h.selected < lots.size() && phase != Phase.CLOSED && phase != Phase.PREVIEW) {
            Lot lot = lots.get(h.selected);
            List<Bid> bids = lot.bids;
            for (int k = 0; k < 5; k++) {
                int idx = bids.size() - 1 - k;
                if (idx < 0) break;
                Bid b = bids.get(idx);
                ItemStack paper = base(Material.PAPER, model("paper", ""));
                inv.setItem(PAPER[k], named(paper, Component.text(b.name, NamedTextColor.GOLD),
                    label("Bid", fmt(b.amount) + sym(), NamedTextColor.GOLD),
                    Component.text(fmtTime(now - b.time) + " ago", NamedTextColor.GRAY)));
            }
            if (biddable(lot, now)) {
                Bid t = lot.top();
                double mine = highestOwn(lot, me);
                ItemStack em = base(Material.EMERALD_BLOCK, model("confirm", ""));
                inv.setItem(EMERALD, named(em,
                    Component.text("Bid on ", NamedTextColor.WHITE).append(lot.item.effectiveName().color(NamedTextColor.GREEN)),
                    label("Winning Bid", t == null ? "None" : fmt(t.amount) + sym(), NamedTextColor.GOLD),
                    label("Minimum (Higher) Bid", fmt(minNext(lot)) + sym(), NamedTextColor.GOLD),
                    label("Your Highest Bid", mine <= 0 ? "None" : fmt(mine) + sym(), NamedTextColor.RED)));
            }
        }
    }

    private void glint(ItemStack it) {
        ItemMeta meta = it.getItemMeta();
        meta.setEnchantmentGlintOverride(Boolean.TRUE);
        it.setItemMeta(meta);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        InventoryHolder holder = top.getHolder();
        if (holder instanceof DaHolder) {
            e.setCancelled(true);
            if (!(e.getWhoClicked() instanceof Player)) return;
            Player p = (Player) e.getWhoClicked();
            if (!top.equals(e.getClickedInventory())) return;
            ClickType ct = e.getClick();
            if (ct != ClickType.LEFT && ct != ClickType.RIGHT && ct != ClickType.SHIFT_LEFT && ct != ClickType.SHIFT_RIGHT) return;
            DaHolder h = (DaHolder) holder;
            int slot = e.getSlot();
            long now = System.currentTimeMillis();
            for (int i = 0; i < 5 && i < lots.size(); i++) {
                if (slot == 18 + COL[i]) {
                    if (phase == Phase.CLOSED || phase == Phase.PREVIEW) return;
                    h.selected = h.selected == i ? -1 : i;
                    p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                    render(h, p);
                    return;
                }
            }
            if (slot == EMERALD && h.selected >= 0 && h.selected < lots.size()) {
                Lot lot = lots.get(h.selected);
                if (!biddable(lot, now)) { render(h, p); return; }
                final Lot chosen = lot;
                Bukkit.getScheduler().runTask((Plugin) plugin, () -> {
                    p.closeInventory();
                    prompts.put(p.getUniqueId(), new Prompt(chosen, System.currentTimeMillis() + 60_000L));
                    p.sendMessage(Component.text("Enter the amount you'd like to bid in chat, or \"cancel\" to cancel.", NamedTextColor.GREEN));
                    p.sendMessage(Component.text("Max Bid Amount: ", NamedTextColor.GRAY)
                        .append(Component.text(fmtLong(maxBid(p.getUniqueId(), chosen)) + sym(), NamedTextColor.GOLD)));
                });
            }
            return;
        }
        if (holder instanceof AdminHolder) {
            handleAdminClick(e, (AdminHolder) holder, top);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        InventoryHolder holder = e.getView().getTopInventory().getHolder();
        if (holder instanceof DaHolder) {
            e.setCancelled(true);
            return;
        }
        if (holder instanceof AdminHolder && ((AdminHolder) holder).kind == AdminKind.RIG) {
            for (int raw : e.getRawSlots()) {
                if (raw < 9 && !isRigSlot(raw)) { e.setCancelled(true); return; }
            }
        }
    }

    // =====================================================================
    // chat prompt for the bid amount
    // =====================================================================

    private void expirePrompts(long now) {
        for (Map.Entry<UUID, Prompt> en : new ArrayList<>(prompts.entrySet())) {
            if (now >= en.getValue().expires) {
                prompts.remove(en.getKey());
                Player p = Bukkit.getPlayer(en.getKey());
                if (p != null) p.sendMessage(Gui.text("Bid cancelled (took too long).", NamedTextColor.GRAY));
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        Prompt pr = prompts.get(p.getUniqueId());
        if (pr == null) return;
        e.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        Bukkit.getScheduler().runTask((Plugin) plugin, () -> {
            if (prompts.get(p.getUniqueId()) != pr) return;
            if (text.equalsIgnoreCase("cancel")) {
                prompts.remove(p.getUniqueId());
                p.sendMessage(Gui.text("Bid cancelled.", NamedTextColor.GRAY));
                return;
            }
            double amount = parseAmount(text);
            if (Double.isNaN(amount) || amount <= 0) {
                p.sendMessage(Gui.text("That is not a valid amount. Type a number, or \"cancel\".", NamedTextColor.RED));
                return;
            }
            prompts.remove(p.getUniqueId());
            placeBid(p, pr.lot, amount);
        });
    }

    /** accepts 1500, 1,500, 1.5k, 2m, 1b */
    static double parseAmount(String raw) {
        String s = raw.trim().toLowerCase(Locale.ROOT).replace(",", "").replace("_", "");
        double mult = 1.0;
        if (s.endsWith("k")) { mult = 1_000.0; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("m")) { mult = 1_000_000.0; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("b")) { mult = 1_000_000_000.0; s = s.substring(0, s.length() - 1); }
        try {
            double v = Double.parseDouble(s) * mult;
            return Double.isInfinite(v) ? Double.NaN : v;
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    // =====================================================================
    // admin GUIs (/da:rigg and /da:setitem)
    // =====================================================================

    private boolean isRigSlot(int s) {
        for (int r : RIG_SLOTS) if (r == s) return true;
        return false;
    }

    private ItemStack deco(ItemStack src, double price) {
        ItemStack it = src.clone();
        ItemMeta meta = it.getItemMeta();
        double shown = Double.isNaN(price) || price <= 0 ? defaultPrice() : price;
        List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.add(Component.empty());
        lore.add(Gui.text("Starting price: " + fmt(shown) + sym() + (Double.isNaN(price) || price <= 0 ? " (default)" : ""), NamedTextColor.GOLD));
        lore.add(Gui.text("Shift-click to change it", NamedTextColor.GRAY));
        meta.lore(lore);
        meta.getPersistentDataContainer().set(decoKey, PersistentDataType.INTEGER, 3);
        if (!Double.isNaN(price) && price > 0) {
            meta.getPersistentDataContainer().set(priceKey, PersistentDataType.DOUBLE, price);
        }
        it.setItemMeta(meta);
        return it;
    }

    private double priceOf(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return Double.NaN;
        Double d = it.getItemMeta().getPersistentDataContainer().get(priceKey, PersistentDataType.DOUBLE);
        return d == null ? Double.NaN : d;
    }

    /** removes the admin decoration (and the price tag) so the item is exactly what the admin put in */
    private ItemStack clean(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return it;
        ItemMeta meta = it.getItemMeta();
        Integer n = meta.getPersistentDataContainer().get(decoKey, PersistentDataType.INTEGER);
        if (n != null && meta.hasLore()) {
            List<Component> lore = new ArrayList<>(meta.lore());
            for (int i = 0; i < n && !lore.isEmpty(); i++) lore.remove(lore.size() - 1);
            meta.lore(lore.isEmpty() ? null : lore);
        }
        meta.getPersistentDataContainer().remove(decoKey);
        meta.getPersistentDataContainer().remove(priceKey);
        it.setItemMeta(meta);
        return it;
    }

    public void openRig(Player p) {
        AdminHolder h = new AdminHolder(AdminKind.RIG);
        Inventory inv = Bukkit.createInventory(h, 9, bgTitle('\ue101', Component.text("Dark Auction - Next Items", NamedTextColor.DARK_RED)));
        h.inv = inv;
        ItemStack fill = filler();
        for (int i = 0; i < 9; i++) inv.setItem(i, fill);
        for (int i = 0; i < 5; i++) {
            inv.setItem(RIG_SLOTS[i], null);
            if (rigItems[i] != null) inv.setItem(RIG_SLOTS[i], deco(rigItems[i], rigPrices[i]));
        }
        p.openInventory(inv);
    }

    public void openPool(Player p) {
        AdminHolder h = new AdminHolder(AdminKind.POOL);
        Inventory inv = Bukkit.createInventory(h, 54, Component.text("Da items"));
        h.inv = inv;
        for (int i = 0; i < 54; i++) {
            if (pool[i] != null) inv.setItem(i, deco(pool[i].item, pool[i].price));
        }
        p.openInventory(inv);
    }

    private void handleAdminClick(InventoryClickEvent e, AdminHolder h, Inventory top) {
        if (!(e.getWhoClicked() instanceof Player)) return;
        Player p = (Player) e.getWhoClicked();
        if (!p.hasPermission("rsnpc.admin")) { e.setCancelled(true); return; }
        boolean inTop = top.equals(e.getClickedInventory());
        if (h.kind == AdminKind.RIG && inTop && !isRigSlot(e.getSlot())) {
            e.setCancelled(true);
            return;
        }
        if (inTop && e.getClick().isShiftClick()) {
            ItemStack it = e.getCurrentItem();
            e.setCancelled(true);
            if (it == null || it.getType().isAir()) return;
            int slot = e.getSlot();
            int index = h.kind == AdminKind.RIG ? indexOfRig(slot) : slot;
            targets.put(p.getUniqueId(), new Target(h.kind, index));
            Bukkit.getScheduler().runTask((Plugin) plugin, () -> {
                p.closeInventory();
                p.sendMessage(Gui.text("Now type /da:setstartingprice <amount> to set the starting price (k/m/b allowed).", NamedTextColor.YELLOW));
            });
            return;
        }
        if (h.kind == AdminKind.RIG && !inTop && e.getClick().isShiftClick()) {
            // shift-click from the player's inventory: let it land only in the 5 real slots
            e.setCancelled(true);
            ItemStack it = e.getCurrentItem();
            if (it == null || it.getType().isAir()) return;
            for (int s : RIG_SLOTS) {
                if (top.getItem(s) == null) {
                    top.setItem(s, it.clone());
                    e.setCurrentItem(null);
                    return;
                }
            }
        }
    }

    private int indexOfRig(int slot) {
        for (int i = 0; i < RIG_SLOTS.length; i++) if (RIG_SLOTS[i] == slot) return i;
        return 0;
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        InventoryHolder holder = e.getInventory().getHolder();
        if (!(holder instanceof AdminHolder)) return;
        AdminHolder h = (AdminHolder) holder;
        Inventory inv = e.getInventory();
        if (h.kind == AdminKind.RIG) {
            for (int i = 0; i < 5; i++) {
                ItemStack it = inv.getItem(RIG_SLOTS[i]);
                if (it == null || it.getType().isAir()) {
                    rigItems[i] = null;
                    rigPrices[i] = Double.NaN;
                } else {
                    double pr = priceOf(it);
                    rigItems[i] = clean(it.clone());
                    rigPrices[i] = pr;
                }
            }
        } else {
            for (int i = 0; i < 54; i++) {
                ItemStack it = inv.getItem(i);
                if (it == null || it.getType().isAir()) {
                    pool[i] = null;
                } else {
                    double pr = priceOf(it);
                    if (Double.isNaN(pr) && pool[i] != null && pool[i].item != null
                            && pool[i].item.isSimilar(clean(it.clone()))) {
                        pr = pool[i].price;
                    }
                    pool[i] = new PoolEntry(clean(it.clone()), pr);
                }
            }
        }
        if (lots.isEmpty() && phase == Phase.CLOSED) {
            pickLots();
        }
        saveNow();
        refreshOpen();
    }

    // =====================================================================
    // persistence
    // =====================================================================

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        try {
            phase = Phase.valueOf(cfg.getString("phase", "CLOSED"));
        } catch (IllegalArgumentException ex) {
            phase = Phase.CLOSED;
        }
        phaseEnd = cfg.getLong("phase-end", 0L);
        cooldownEnd = cfg.getLong("cooldown-end", 0L);

        lots.clear();
        ConfigurationSection ls = cfg.getConfigurationSection("lots");
        if (ls != null) {
            for (String key : ls.getKeys(false)) {
                ConfigurationSection s = ls.getConfigurationSection(key);
                if (s == null) continue;
                ItemStack it = s.getItemStack("item");
                if (it == null) continue;
                Lot l = new Lot();
                l.item = it;
                l.start = s.getDouble("start");
                l.endAt = s.getLong("end");
                l.awarded = s.getBoolean("awarded");
                l.winnerName = s.getString("winner-name");
                l.winnerBid = s.getDouble("winner-bid");
                for (Map<?, ?> m : s.getMapList("bids")) {
                    try {
                        Bid b = new Bid();
                        b.who = UUID.fromString(String.valueOf(m.get("who")));
                        b.name = String.valueOf(m.get("name"));
                        b.amount = ((Number) m.get("amount")).doubleValue();
                        b.time = ((Number) m.get("time")).longValue();
                        l.bids.add(b);
                    } catch (Exception ignored) { }
                }
                lots.add(l);
            }
        }
        java.util.Arrays.fill(pool, null);
        ConfigurationSection ps = cfg.getConfigurationSection("pool");
        if (ps != null) {
            for (String key : ps.getKeys(false)) {
                try {
                    int slot = Integer.parseInt(key);
                    ItemStack it = ps.getItemStack(key + ".item");
                    if (slot >= 0 && slot < 54 && it != null) pool[slot] = new PoolEntry(it, ps.getDouble(key + ".price", Double.NaN));
                } catch (NumberFormatException ignored) { }
            }
        }
        for (int i = 0; i < 5; i++) {
            rigItems[i] = cfg.getItemStack("rig." + i + ".item");
            rigPrices[i] = cfg.isSet("rig." + i + ".price") ? cfg.getDouble("rig." + i + ".price") : Double.NaN;
        }
        escrow.clear();
        ConfigurationSection es = cfg.getConfigurationSection("escrow");
        if (es != null) {
            for (String key : es.getKeys(false)) {
                try { escrow.put(UUID.fromString(key), es.getDouble(key)); } catch (IllegalArgumentException ignored) { }
            }
        }
        pending.clear();
        ConfigurationSection pd = cfg.getConfigurationSection("pending");
        if (pd != null) {
            for (String key : pd.getKeys(false)) {
                try {
                    UUID id = UUID.fromString(key);
                    List<ItemStack> list = new ArrayList<>();
                    for (Object o : pd.getList(key, new ArrayList<>())) if (o instanceof ItemStack) list.add((ItemStack) o);
                    if (!list.isEmpty()) pending.put(id, list);
                } catch (IllegalArgumentException ignored) { }
            }
        }
    }

    public void saveNow() {
        dirty = false;
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("phase", phase.name());
        cfg.set("phase-end", phaseEnd);
        cfg.set("cooldown-end", cooldownEnd);
        for (int i = 0; i < lots.size(); i++) {
            Lot l = lots.get(i);
            String p = "lots." + i + ".";
            cfg.set(p + "item", l.item);
            cfg.set(p + "start", l.start);
            cfg.set(p + "end", l.endAt);
            cfg.set(p + "awarded", l.awarded);
            cfg.set(p + "winner-name", l.winnerName);
            cfg.set(p + "winner-bid", l.winnerBid);
            List<Map<String, Object>> bl = new ArrayList<>();
            for (Bid b : l.bids) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("who", b.who.toString());
                m.put("name", b.name);
                m.put("amount", b.amount);
                m.put("time", b.time);
                bl.add(m);
            }
            cfg.set(p + "bids", bl);
        }
        for (int i = 0; i < 54; i++) {
            if (pool[i] == null) continue;
            cfg.set("pool." + i + ".item", pool[i].item);
            cfg.set("pool." + i + ".price", pool[i].price);
        }
        for (int i = 0; i < 5; i++) {
            if (rigItems[i] == null) continue;
            cfg.set("rig." + i + ".item", rigItems[i]);
            if (!Double.isNaN(rigPrices[i])) cfg.set("rig." + i + ".price", rigPrices[i]);
        }
        for (Map.Entry<UUID, Double> en : escrow.entrySet()) {
            if (en.getValue() > 0.0) cfg.set("escrow." + en.getKey(), en.getValue());
        }
        for (Map.Entry<UUID, List<ItemStack>> en : pending.entrySet()) {
            cfg.set("pending." + en.getKey(), en.getValue());
        }
        try {
            plugin.getDataFolder().mkdirs();
            cfg.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save darkauction.yml: " + ex);
        }
    }

    // =====================================================================
    // small helpers
    // =====================================================================

    private static Component line(Component... parts) {
        Component c = Component.empty();
        for (Component p : parts) c = c.append(p);
        return c;
    }

    private static double round(double v) { return Math.round(v * 100.0) / 100.0; }

    static String fmt(double v) {
        v = round(v);
        if (v == Math.floor(v)) return Long.toString((long) v);
        return String.format(Locale.US, "%.2f", v);
    }

    /** like fmt but keeps full precision for the "Max Bid Amount" line */
    static String fmtLong(double v) {
        return fmt(v);
    }

    static String fmtTime(long ms) {
        long s = Math.max(0L, (ms + 999L) / 1000L);
        long h = s / 3600L, m = (s % 3600L) / 60L, sec = s % 60L;
        if (h > 0) return h + "h " + m + "m " + sec + "s";
        if (m > 0) return m + "m " + sec + "s";
        return sec + "s";
    }
}
