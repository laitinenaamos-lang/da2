/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  io.papermc.paper.event.player.AsyncChatEvent
 *  net.citizensnpcs.api.CitizensAPI
 *  net.citizensnpcs.api.ai.Navigator
 *  net.citizensnpcs.api.ai.NavigatorParameters
 *  net.citizensnpcs.api.event.NPCSpawnEvent
 *  net.citizensnpcs.api.npc.NPC
 *  net.citizensnpcs.api.npc.NPC$Metadata
 *  net.citizensnpcs.api.trait.trait.Equipment
 *  net.citizensnpcs.api.trait.trait.Equipment$EquipmentSlot
 *  net.citizensnpcs.trait.LookClose
 *  net.citizensnpcs.trait.SitTrait
 *  net.citizensnpcs.trait.SkinTrait
 *  net.kyori.adventure.text.Component
 *  net.kyori.adventure.text.format.NamedTextColor
 *  net.kyori.adventure.text.format.TextColor
 *  net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
 *  org.bukkit.Bukkit
 *  org.bukkit.ChatColor
 *  org.bukkit.GameMode
 *  org.bukkit.Location
 *  org.bukkit.Material
 *  org.bukkit.block.Block
 *  org.bukkit.block.BlockFace
 *  org.bukkit.block.data.Bisected$Half
 *  org.bukkit.block.data.BlockData
 *  org.bukkit.block.data.type.Slab
 *  org.bukkit.block.data.type.Slab$Type
 *  org.bukkit.block.data.type.Stairs
 *  org.bukkit.configuration.ConfigurationSection
 *  org.bukkit.configuration.file.YamlConfiguration
 *  org.bukkit.entity.Entity
 *  org.bukkit.entity.EntityType
 *  org.bukkit.entity.FishHook
 *  org.bukkit.entity.HumanEntity
 *  org.bukkit.entity.Player
 *  org.bukkit.event.EventHandler
 *  org.bukkit.event.EventPriority
 *  org.bukkit.event.Listener
 *  org.bukkit.event.inventory.ClickType
 *  org.bukkit.event.inventory.InventoryClickEvent
 *  org.bukkit.event.inventory.InventoryCloseEvent
 *  org.bukkit.event.inventory.InventoryDragEvent
 *  org.bukkit.event.player.PlayerQuitEvent
 *  org.bukkit.event.player.PlayerTeleportEvent$TeleportCause
 *  org.bukkit.inventory.Inventory
 *  org.bukkit.inventory.InventoryHolder
 *  org.bukkit.inventory.ItemStack
 *  org.bukkit.plugin.Plugin
 *  org.bukkit.scheduler.BukkitTask
 *  org.bukkit.util.Vector
 */
package dev.rsnpc;

import dev.rsnpc.Gui;
import dev.rsnpc.RsNpcPlugin;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.ai.Navigator;
import net.citizensnpcs.api.ai.NavigatorParameters;
import net.citizensnpcs.api.event.NPCSpawnEvent;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.trait.trait.Equipment;
import net.citizensnpcs.trait.LookClose;
import net.citizensnpcs.trait.SitTrait;
import net.citizensnpcs.trait.SkinTrait;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

public class TownNpcManager
implements Listener {
    private static final int[] ARMOR_SLOTS = new int[]{9, 12, 14, 17};
    private static final int[] HAND_SLOTS = new int[]{11, 15};
    private final RsNpcPlugin plugin;
    private final File file;
    private final Map<Integer, Settings> settings = new HashMap<Integer, Settings>();
    private final Map<UUID, Prompt> prompts = new HashMap<UUID, Prompt>();
    private final Map<Integer, Runner> runners = new HashMap<Integer, Runner>();
    private final Map<Integer, UseState> useStates = new HashMap<Integer, UseState>();
    private final Map<Integer, Location> lastSeen = new HashMap<Integer, Location>();
    private final Map<Integer, Boolean> wasNear = new HashMap<Integer, Boolean>();
    private long lookTicks = 0L;
    private final Set<Integer> holding = new HashSet<Integer>();

    public TownNpcManager(RsNpcPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "towns.yml");
    }

    public void start() {
        this.load();
        Bukkit.getScheduler().runTaskTimer((Plugin)this.plugin, this::tickRunners, 20L, 10L);
        Bukkit.getScheduler().runTaskTimer((Plugin)this.plugin, this::tickUseItem, 40L, 10L);
        Bukkit.getScheduler().runTaskTimer((Plugin)this.plugin, this::tickVioletLook, 40L, 5L);
        Bukkit.getScheduler().runTaskLater((Plugin)this.plugin, () -> {
            for (NPC npc : CitizensAPI.getNPCRegistry()) {
                if (this.settings.containsKey(npc.getId())) {
                    this.apply(npc);
                }
                if (!this.isViolet(npc)) continue;
                this.applyViolet(npc);
            }
        }, 60L);
    }

    private void load() {
        this.settings.clear();
        if (!this.file.exists()) {
            return;
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration((File)this.file);
        ConfigurationSection sec = cfg.getConfigurationSection("npcs");
        if (sec == null) {
            return;
        }
        for (String key : sec.getKeys(false)) {
            ConfigurationSection c = sec.getConfigurationSection(key);
            if (c == null) continue;
            Settings s = new Settings();
            s.sit = c.getBoolean("sit");
            s.useItem = c.getBoolean("use-item");
            for (int i = 0; i < 4; ++i) {
                s.armor[i] = c.getItemStack("armor." + i);
            }
            s.main = c.getItemStack("main");
            s.off = c.getItemStack("off");
            try {
                s.speed = SpeedMode.valueOf(c.getString("speed", "NONE"));
            }
            catch (IllegalArgumentException i) {
                // empty catch block
            }
            s.restSeconds = c.getInt("rest");
            s.start = c.getLocation("start");
            s.end = c.getLocation("end");
            List raw = c.getList("sides");
            if (raw != null) {
                for (Object o : raw) {
                    if (!(o instanceof Location)) continue;
                    Location l = (Location)o;
                    s.sides.add(l);
                }
            }
            try {
                this.settings.put(Integer.parseInt(key), s);
            }
            catch (NumberFormatException numberFormatException) {}
        }
    }

    public void save() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (Map.Entry<Integer, Settings> e : this.settings.entrySet()) {
            String p = "npcs." + String.valueOf(e.getKey()) + ".";
            Settings s = e.getValue();
            cfg.set(p + "sit", (Object)s.sit);
            cfg.set(p + "use-item", (Object)s.useItem);
            for (int i = 0; i < 4; ++i) {
                cfg.set(p + "armor." + i, (Object)s.armor[i]);
            }
            cfg.set(p + "main", (Object)s.main);
            cfg.set(p + "off", (Object)s.off);
            cfg.set(p + "speed", (Object)s.speed.name());
            cfg.set(p + "rest", (Object)s.restSeconds);
            cfg.set(p + "start", (Object)s.start);
            cfg.set(p + "end", (Object)s.end);
            cfg.set(p + "sides", s.sides);
        }
        try {
            this.plugin.getDataFolder().mkdirs();
            cfg.save(this.file);
        }
        catch (IOException e) {
            this.plugin.getLogger().warning("Could not save towns.yml: " + String.valueOf(e));
        }
    }

    private String shopName() {
        StringBuilder sb = new StringBuilder("\u00a7x");
        for (char c : this.plugin.shopColorHex().toCharArray()) {
            sb.append('\u00a7').append(c);
        }
        return String.valueOf(sb) + this.plugin.shopNameText();
    }

    private Location centered(Player p) {
        Location l = p.getLocation();
        return new Location(l.getWorld(), (double)l.getBlockX() + 0.5, l.getY(), (double)l.getBlockZ() + 0.5, l.getYaw(), l.getPitch());
    }

    private void face(NPC npc, Location look) {
        if (npc == null || !npc.isSpawned() || look == null) {
            return;
        }
        Location eye = npc.getEntity().getLocation().add(0.0, 1.62, 0.0);
        Vector dir = look.getDirection().multiply(10);
        npc.faceLocation(eye.add(dir));
    }

    private void faceLater(NPC npc, Location look) {
        for (long delay : new long[]{2L, 40L}) {
            Bukkit.getScheduler().runTaskLater((Plugin)this.plugin, () -> this.face(npc, look), delay);
        }
    }

    public void spawnViolet(Player p) {
        String skin = this.plugin.shopSkin();
        NPC npc = CitizensAPI.getNPCRegistry().createNPC(EntityType.PLAYER, this.shopName());
        npc.data().setPersistent("rsnpc-kind", (Object)"violet");
        ((SkinTrait)npc.getOrAddTrait(SkinTrait.class)).setSkinName(skin);
        npc.setProtected(true);
        npc.data().setPersistent(NPC.Metadata.COLLIDABLE, (Object)false);
        this.applyViolet(npc);
        Location at = this.centered(p);
        npc.spawn(at);
        this.faceLater(npc, at);
    }

    private int lookRange() {
        return this.plugin.shopLookRange();
    }

    private boolean isViolet(NPC npc) {
        return "violet".equals(npc.data().get("rsnpc-kind"));
    }

    private void applyViolet(NPC npc) {
        String wantedName = this.shopName();
        if (!wantedName.equals(npc.getName())) {
            npc.setName(wantedName);
        }
        String skin = this.plugin.shopSkin();
        SkinTrait skinTrait = (SkinTrait)npc.getOrAddTrait(SkinTrait.class);
        if (skinTrait.getSkinName() == null || !skinTrait.getSkinName().equalsIgnoreCase(skin)) {
            skinTrait.setSkinName(skin);
        }
        LookClose look = (LookClose)npc.getOrAddTrait(LookClose.class);
        look.lookClose(true);
        look.setRange((double)this.lookRange());
    }

    private void tickVioletLook() {
        double range = this.lookRange();
        double rangeSq = range * range;
        ++this.lookTicks;
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            if (!this.isViolet(npc) || !npc.isSpawned()) continue;
            Location here = npc.getEntity().getLocation();
            Player nearest = null;
            double best = rangeSq;
            for (Player pl : here.getWorld().getPlayers()) {
                double d;
                if (pl.getGameMode() == GameMode.SPECTATOR || !((d = pl.getLocation().distanceSquared(here)) <= best)) continue;
                best = d;
                nearest = pl;
            }
            int id = npc.getId();
            if (nearest != null) {
                this.lastSeen.put(id, nearest.getEyeLocation());
                this.wasNear.put(id, true);
                continue;
            }
            Location seen = this.lastSeen.get(id);
            boolean justLeft = this.wasNear.getOrDefault(id, false);
            this.wasNear.put(id, false);
            if (seen == null || seen.getWorld() == null || !seen.getWorld().equals((Object)here.getWorld()) || !justLeft && this.lookTicks % 8L != 0L) continue;
            npc.faceLocation(seen);
        }
    }

    private void createTownNpc(Player p, String name, String skin) {
        NPC npc = CitizensAPI.getNPCRegistry().createNPC(EntityType.PLAYER, ChatColor.translateAlternateColorCodes((char)'&', (String)name));
        npc.data().setPersistent("rsnpc-kind", (Object)"town");
        ((LookClose)npc.getOrAddTrait(LookClose.class)).lookClose(false);
        ((SkinTrait)npc.getOrAddTrait(SkinTrait.class)).setSkinName(skin);
        npc.setProtected(true);
        npc.data().setPersistent(NPC.Metadata.COLLIDABLE, (Object)false);
        Location at = this.centered(p);
        npc.spawn(at);
        this.faceLater(npc, at);
        this.settings.put(npc.getId(), new Settings());
        this.save();
        TownNpcManager.msg(p, "Created town NPC " + name + ". Use /editnpc " + name + " to edit it.", NamedTextColor.GREEN);
    }

    public boolean removeNearest(Player p) {
        NPC best = null;
        double bestD = 25.0;
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            double d;
            Object kind = npc.data().get("rsnpc-kind");
            if (kind == null || !npc.isSpawned() || !npc.getEntity().getWorld().equals((Object)p.getWorld()) || !((d = npc.getEntity().getLocation().distanceSquared(p.getLocation())) < bestD)) continue;
            bestD = d;
            best = npc;
        }
        if (best == null) {
            return false;
        }
        this.settings.remove(best.getId());
        this.runners.remove(best.getId());
        best.destroy();
        this.save();
        return true;
    }

    public NPC findTown(String name) {
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            if (!"town".equals(npc.data().get("rsnpc-kind")) || !npc.getName().equalsIgnoreCase(name) && !ChatColor.stripColor((String)npc.getName()).equalsIgnoreCase(name)) continue;
            return npc;
        }
        return null;
    }

    public List<String> townNames() {
        ArrayList<String> names = new ArrayList<String>();
        for (NPC npc : CitizensAPI.getNPCRegistry()) {
            if (!"town".equals(npc.data().get("rsnpc-kind"))) continue;
            names.add(ChatColor.stripColor((String)npc.getName()));
        }
        return names;
    }

    @EventHandler
    public void onSpawn(NPCSpawnEvent e) {
        NPC npc = e.getNPC();
        if (this.isViolet(npc)) {
            Bukkit.getScheduler().runTaskLater((Plugin)this.plugin, () -> this.applyViolet(npc), 5L);
        }
        if (!this.settings.containsKey(npc.getId())) {
            return;
        }
        Bukkit.getScheduler().runTaskLater((Plugin)this.plugin, () -> this.apply(npc), 5L);
    }

    private ItemStack copy(ItemStack it) {
        return it == null ? null : it.clone();
    }

    public void apply(NPC npc) {
        Settings s = this.settings.get(npc.getId());
        if (s == null || !npc.isSpawned()) {
            return;
        }
        ((LookClose)npc.getOrAddTrait(LookClose.class)).lookClose(false);
        Equipment eq = (Equipment)npc.getOrAddTrait(Equipment.class);
        eq.set(Equipment.EquipmentSlot.HELMET, this.copy(s.armor[0]));
        eq.set(Equipment.EquipmentSlot.CHESTPLATE, this.copy(s.armor[1]));
        eq.set(Equipment.EquipmentSlot.LEGGINGS, this.copy(s.armor[2]));
        eq.set(Equipment.EquipmentSlot.BOOTS, this.copy(s.armor[3]));
        eq.set(Equipment.EquipmentSlot.HAND, this.copy(s.main));
        eq.set(Equipment.EquipmentSlot.OFF_HAND, this.copy(s.off));
        this.applySit(npc, s);
        this.restartRunner(npc.getId());
    }

    private void applySit(NPC npc, Settings s) {
        SitTrait sit = (SitTrait)npc.getOrAddTrait(SitTrait.class);
        if (s.sit) {
            if (!sit.isSitting()) {
                sit.setSitting(this.seatLocation(npc.getEntity().getLocation()));
            }
        } else if (sit.isSitting()) {
            sit.setSitting(null);
        }
    }

    private Location seatLocation(Location loc) {
        Block here = loc.getBlock();
        Block support = here.isPassable() ? here.getRelative(BlockFace.DOWN) : here;
        double top = this.surfaceY(support);
        return new Location(loc.getWorld(), (double)support.getX() + 0.5, top, (double)support.getZ() + 0.5, loc.getYaw(), 0.0f);
    }

    private double surfaceY(Block b) {
        BlockData data = b.getBlockData();
        double y = b.getY();
        if (data instanceof Stairs) {
            Stairs st = (Stairs)data;
            return st.getHalf() == Bisected.Half.TOP ? y + 1.0 : y + 0.5;
        }
        if (data instanceof Slab) {
            Slab slab = (Slab)data;
            return slab.getType() == Slab.Type.BOTTOM ? y + 0.5 : y + 1.0;
        }
        if (b.getBoundingBox().getHeight() > 0.0) {
            return b.getBoundingBox().getMaxY();
        }
        return y + 1.0;
    }

    private double speedFor(SpeedMode m) {
        return switch (m.ordinal()) {
            default -> throw new MatchException(null, null);
            case 0 -> 1.0;
            case 1 -> 0.625;
            case 2 -> 1.3;
            case 3 -> 1.9500000000000002;
        };
    }

    private void restartRunner(int id) {
        Settings s;
        this.runners.remove(id);
        NPC npc = CitizensAPI.getNPCRegistry().getById(id);
        if (npc != null && npc.isSpawned()) {
            npc.getNavigator().cancelNavigation();
        }
        if ((s = this.settings.get(id)) == null || s.sit || !s.hasPath()) {
            return;
        }
        this.runners.put(id, new Runner());
    }

    private void tickRunners() {
        long now = System.currentTimeMillis();
        for (Map.Entry<Integer, Runner> en : new ArrayList<Map.Entry<Integer, Runner>>(this.runners.entrySet())) {
            NPC npc = CitizensAPI.getNPCRegistry().getById(en.getKey().intValue());
            Settings s = this.settings.get(en.getKey());
            Runner r = en.getValue();
            if (npc == null || s == null || !npc.isSpawned() || s.sit || !s.hasPath() || r.waitUntil > now) continue;
            List<Location> route = s.route();
            if (r.index < 0 || r.index >= route.size()) {
                r.index = Math.min(1, route.size() - 1);
            }
            Location target = route.get(r.index);
            Location cur = npc.getEntity().getLocation();
            Navigator nav = npc.getNavigator();
            if (cur.getWorld() == null || !cur.getWorld().equals((Object)target.getWorld())) {
                npc.teleport(target, PlayerTeleportEvent.TeleportCause.PLUGIN);
                continue;
            }
            if (cur.distanceSquared(target) <= 2.25) {
                nav.cancelNavigation();
                this.setSprint(npc, false);
                int last = r.forward ? route.size() - 1 : 0;
                r.faceLoc = target;
                this.face(npc, target);
                if (r.index == last) {
                    r.forward = !r.forward;
                    r.index = r.forward ? Math.min(1, route.size() - 1) : Math.max(route.size() - 2, 0);
                    r.waitUntil = now + (long)s.restSeconds * 1000L;
                    continue;
                }
                r.index = r.index + (r.forward ? 1 : -1);
                r.waitUntil = now + (long)(this.plugin.getConfig().getDouble("side-point-pause-seconds", 2.0) * 1000.0);
                continue;
            }
            if (!nav.isNavigating()) {
                NavigatorParameters params = nav.getDefaultParameters();
                params.baseSpeed((float)this.speedFor(s.speed));
                params.range(300.0f);
                nav.setTarget(target);
            }
            this.setSprint(npc, s.speed == SpeedMode.SPRINT || s.speed == SpeedMode.FASTEST);
        }
    }

    private void setSprint(NPC npc, boolean on) {
        Entity entity = npc.getEntity();
        if (entity instanceof Player) {
            Player pl = (Player)entity;
            pl.setSprinting(on);
        }
    }

    private void tickUseItem() {
        long now = System.currentTimeMillis();
        for (Map.Entry<Integer, Settings> en : this.settings.entrySet()) {
            boolean rod;
            Entity entity;
            int id = en.getKey();
            Settings s = en.getValue();
            if (!s.useItem) {
                this.stopUse(id);
                continue;
            }
            NPC npc = CitizensAPI.getNPCRegistry().getById(id);
            if (npc == null || !npc.isSpawned() || !((entity = npc.getEntity()) instanceof Player)) continue;
            Player pl = (Player)entity;
            UseState st = this.useStates.computeIfAbsent(id, k -> new UseState());
            boolean bl = rod = s.main != null && s.main.getType() == Material.FISHING_ROD;
            if (rod) {
                this.tickFishing(pl, st, now);
                continue;
            }
            if (st.hook != null) {
                st.hook.remove();
                st.hook = null;
            }
            if (st.secondAt > 0L) {
                if (now < st.secondAt) continue;
                pl.swingMainHand();
                st.secondAt = 0L;
                continue;
            }
            if (now < st.nextCycle) continue;
            pl.swingMainHand();
            st.secondAt = now + 1000L;
            st.nextCycle = now + 60000L;
        }
    }

    private void tickFishing(Player pl, UseState st, long now) {
        boolean out;
        boolean bl = out = st.hook != null && st.hook.isValid();
        if (st.secondAt > 0L) {
            if (now >= st.secondAt) {
                this.cast(pl, st, now);
                st.secondAt = 0L;
            }
            return;
        }
        if (!out) {
            if (now - st.lastCast >= 5000L) {
                this.cast(pl, st, now);
            }
            return;
        }
        if (now >= st.nextCycle) {
            pl.swingMainHand();
            st.hook.remove();
            st.hook = null;
            st.secondAt = now + 1000L;
        }
    }

    private void cast(Player pl, UseState st, long now) {
        pl.swingMainHand();
        st.hook = (FishHook)pl.launchProjectile(FishHook.class);
        st.lastCast = now;
        st.nextCycle = now + 60000L;
    }

    private void stopUse(int id) {
        UseState st = this.useStates.remove(id);
        if (st != null && st.hook != null) {
            st.hook.remove();
        }
    }

    public void shutdown() {
        for (Integer id : new ArrayList<Integer>(this.useStates.keySet())) {
            this.stopUse(id);
        }
    }

    private static void msg(Player p, String s, NamedTextColor c) {
        p.sendMessage(Gui.text(s, (TextColor)c));
    }

    private void setPrompt(Player p, Prompt prompt, long timeoutTicks, Runnable onTimeout) {
        this.clearPrompt(p.getUniqueId());
        prompt.timeout = Bukkit.getScheduler().runTaskLater((Plugin)this.plugin, () -> {
            if (this.prompts.get(p.getUniqueId()) == prompt) {
                this.prompts.remove(p.getUniqueId());
                onTimeout.run();
            }
        }, timeoutTicks);
        this.prompts.put(p.getUniqueId(), prompt);
    }

    private void clearPrompt(UUID id) {
        Prompt old = this.prompts.remove(id);
        if (old != null && old.timeout != null) {
            old.timeout.cancel();
        }
    }

    public void startCreate(Player p) {
        Prompt pr = new Prompt();
        pr.type = PromptType.CREATE_NAME;
        this.setPrompt(p, pr, 1200L, () -> TownNpcManager.msg(p, "Town NPC creation timed out.", NamedTextColor.RED));
        TownNpcManager.msg(p, "Type the NPC's name in chat (you can use & colour codes).", NamedTextColor.GREEN);
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        Prompt pr = this.prompts.get(p.getUniqueId());
        if (pr == null) {
            return;
        }
        if (pr.type != PromptType.CREATE_NAME && pr.type != PromptType.CREATE_SKIN) {
            return;
        }
        e.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> {
            if (this.prompts.get(p.getUniqueId()) != pr || text.isEmpty()) {
                return;
            }
            if (pr.type == PromptType.CREATE_NAME) {
                pr.name = text;
                pr.type = PromptType.CREATE_SKIN;
                TownNpcManager.msg(p, "Now type the player name to use as the skin.", NamedTextColor.GREEN);
            } else {
                this.clearPrompt(p.getUniqueId());
                this.createTownNpc(p, pr.name, text);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        this.clearPrompt(e.getPlayer().getUniqueId());
    }

    public boolean handleRestTime(Player p, String[] args) {
        int sec;
        Prompt pr = this.prompts.get(p.getUniqueId());
        if (pr == null || pr.type != PromptType.REST) {
            TownNpcManager.msg(p, "Click the clock in the path menu first.", NamedTextColor.RED);
            return true;
        }
        if (args.length < 1) {
            TownNpcManager.msg(p, "Usage: /setresttime <seconds>", NamedTextColor.RED);
            return true;
        }
        try {
            sec = Integer.parseInt(args[0]);
        }
        catch (NumberFormatException ex) {
            TownNpcManager.msg(p, "That is not a whole number of seconds.", NamedTextColor.RED);
            return true;
        }
        if (sec < 0) {
            sec = 0;
        }
        Settings s = this.settings.get(pr.npcId);
        this.clearPrompt(p.getUniqueId());
        if (s != null) {
            s.restSeconds = sec;
            this.save();
        }
        TownNpcManager.msg(p, "Rest time set to " + sec + " seconds.", NamedTextColor.GREEN);
        this.open(p, pr.npcId, Gui.Page.PATH);
        return true;
    }

    public boolean handlePathPoint(Player p, String which) {
        Prompt pr = this.prompts.get(p.getUniqueId());
        if (pr == null || pr.type != PromptType.PATH) {
            TownNpcManager.msg(p, "Click the path block in the path menu first.", NamedTextColor.RED);
            return true;
        }
        Location here = new Location(p.getWorld(), (double)p.getLocation().getBlockX() + 0.5, p.getLocation().getY(), (double)p.getLocation().getBlockZ() + 0.5, p.getLocation().getYaw(), p.getLocation().getPitch());
        switch (which) {
            case "start": {
                pr.start = here;
                TownNpcManager.msg(p, "Start point set.", NamedTextColor.GREEN);
                break;
            }
            case "side": {
                pr.sides.add(here);
                TownNpcManager.msg(p, "Side point " + pr.sides.size() + " added.", NamedTextColor.GREEN);
                break;
            }
            case "end": {
                pr.end = here;
                TownNpcManager.msg(p, "End point set.", NamedTextColor.GREEN);
                break;
            }
            default: {
                if (pr.start == null || pr.end == null) {
                    TownNpcManager.msg(p, "You need both a /startpoint and an /endpoint first.", NamedTextColor.RED);
                    return true;
                }
                Settings s = this.settings.get(pr.npcId);
                this.clearPrompt(p.getUniqueId());
                if (s == null) {
                    return true;
                }
                s.start = pr.start;
                s.end = pr.end;
                s.sides = new ArrayList<Location>(pr.sides);
                this.save();
                NPC npc = CitizensAPI.getNPCRegistry().getById(pr.npcId);
                if (npc != null && npc.isSpawned()) {
                    npc.teleport(s.start, PlayerTeleportEvent.TeleportCause.PLUGIN);
                    this.apply(npc);
                }
                TownNpcManager.msg(p, "Path saved.", NamedTextColor.GREEN);
                this.open(p, pr.npcId, Gui.Page.PATH);
            }
        }
        return true;
    }

    public void open(Player p, int npcId, Gui.Page page) {
        Settings s = this.settings.get(npcId);
        if (s == null) {
            return;
        }
        Gui.EditHolder holder = new Gui.EditHolder(npcId, page);
        NPC npc = CitizensAPI.getNPCRegistry().getById(npcId);
        String name = npc == null ? "NPC" : ChatColor.stripColor((String)npc.getName());
        Inventory inv = Bukkit.createInventory((InventoryHolder)holder, (int)27, (Component)Component.text((String)("Edit " + name + " - " + page.name().toLowerCase())));
        holder.setInventory(inv);
        this.decorate(inv, holder, s, true);
        p.openInventory(inv);
    }

    private Component state(boolean on) {
        return on ? Gui.text("Enabled", (TextColor)NamedTextColor.GREEN) : Gui.text("Disabled", (TextColor)NamedTextColor.RED);
    }

    private ItemStack filler() {
        return Gui.filler();
    }

    private void common(Inventory inv) {
        inv.setItem(8, Gui.item(Material.GREEN_CONCRETE, Gui.text("Save", (TextColor)NamedTextColor.GREEN), false, new Component[0]));
        inv.setItem(26, Gui.item(Material.BARRIER, Gui.text("Close", (TextColor)NamedTextColor.RED), false, new Component[0]));
    }

    private void decorate(Inventory inv, Gui.EditHolder h, Settings s, boolean initial) {
        switch (h.page) {
            case MAIN: {
                this.common(inv);
                inv.setItem(10, Gui.item(Material.OAK_STAIRS, Gui.text("Sit", (TextColor)NamedTextColor.WHITE), s.sit, this.state(s.sit)));
                inv.setItem(12, Gui.item(Material.DIAMOND_CHESTPLATE, Gui.text("Armor", (TextColor)NamedTextColor.WHITE), false, Gui.text("Click to edit armor and handhelds", (TextColor)NamedTextColor.GRAY)));
                inv.setItem(14, Gui.item(Material.FISHING_ROD, Gui.text("Use Item", (TextColor)NamedTextColor.WHITE), s.useItem, this.state(s.useItem)));
                inv.setItem(16, Gui.item(Material.DIRT_PATH, Gui.text("Path", (TextColor)NamedTextColor.WHITE), s.hasPath(), Gui.text("Click to edit the walking path", (TextColor)NamedTextColor.GRAY)));
                break;
            }
            case ARMOR: {
                int i;
                this.common(inv);
                inv.setItem(0, Gui.item(Material.IRON_SWORD, Gui.text("Handhelds", (TextColor)NamedTextColor.WHITE), false, new Component[0]));
                inv.setItem(18, Gui.item(Material.OAK_DOOR, Gui.text("Back", (TextColor)NamedTextColor.WHITE), false, new Component[0]));
                for (i = 9; i <= 17; ++i) {
                    inv.setItem(i, this.filler());
                }
                for (i = 0; i < 4; ++i) {
                    inv.setItem(ARMOR_SLOTS[i], initial ? this.copy(s.armor[i]) : inv.getItem(ARMOR_SLOTS[i]));
                }
                break;
            }
            case HANDS: {
                this.common(inv);
                inv.setItem(0, Gui.item(Material.IRON_SWORD, Gui.text("Handhelds", (TextColor)NamedTextColor.WHITE), false, new Component[0]));
                inv.setItem(18, Gui.item(Material.OAK_DOOR, Gui.text("Back", (TextColor)NamedTextColor.WHITE), false, new Component[0]));
                inv.setItem(20, Gui.item(Material.DIAMOND_SWORD, Gui.text("Main Hand", (TextColor)NamedTextColor.WHITE), false, new Component[0]));
                inv.setItem(24, Gui.item(Material.SHIELD, Gui.text("Off Hand", (TextColor)NamedTextColor.WHITE), false, new Component[0]));
                for (int i = 9; i <= 17; ++i) {
                    inv.setItem(i, this.filler());
                }
                inv.setItem(HAND_SLOTS[0], initial ? this.copy(s.main) : inv.getItem(HAND_SLOTS[0]));
                inv.setItem(HAND_SLOTS[1], initial ? this.copy(s.off) : inv.getItem(HAND_SLOTS[1]));
                break;
            }
            case PATH: {
                this.common(inv);
                inv.setItem(9, Gui.item(Material.DIRT_PATH, Gui.text("Set Path", (TextColor)NamedTextColor.WHITE), s.hasPath(), Gui.text((String)(s.hasPath() ? "Path set (" + s.route().size() + " points)" : "No path yet"), (TextColor)NamedTextColor.GRAY)));
                inv.setItem(11, Gui.item(Material.LEATHER_BOOTS, Gui.text("Slow", (TextColor)NamedTextColor.WHITE), s.speed == SpeedMode.SLOW, this.state(s.speed == SpeedMode.SLOW)));
                inv.setItem(12, Gui.item(Material.IRON_BOOTS, Gui.text("Sprint", (TextColor)NamedTextColor.WHITE), s.speed == SpeedMode.SPRINT, this.state(s.speed == SpeedMode.SPRINT)));
                inv.setItem(13, Gui.item(Material.DIAMOND_BOOTS, Gui.text("Fastest", (TextColor)NamedTextColor.WHITE), s.speed == SpeedMode.FASTEST, this.state(s.speed == SpeedMode.FASTEST)));
                if (s.restSeconds > 0) {
                    inv.setItem(15, Gui.item(Material.CLOCK, Gui.text("Rest Time", (TextColor)NamedTextColor.WHITE), true, Gui.text("Waits " + s.restSeconds + " seconds", (TextColor)NamedTextColor.GRAY)));
                    break;
                }
                inv.setItem(15, Gui.item(Material.CLOCK, Gui.text("Rest Time", (TextColor)NamedTextColor.WHITE), false, new Component[0]));
            }
        }
    }

    private boolean isEditSlot(Gui.Page page, int slot) {
        int[] slots;
        for (int s : slots = page == Gui.Page.ARMOR ? ARMOR_SLOTS : (page == Gui.Page.HANDS ? HAND_SLOTS : new int[]{})) {
            if (s != slot) continue;
            return true;
        }
        return false;
    }

    private void readBack(Gui.EditHolder h, Inventory inv) {
        Settings s = this.settings.get(h.npcId);
        if (s == null) {
            return;
        }
        if (h.page == Gui.Page.ARMOR) {
            for (int i = 0; i < 4; ++i) {
                s.armor[i] = this.copy(inv.getItem(ARMOR_SLOTS[i]));
            }
        } else if (h.page == Gui.Page.HANDS) {
            s.main = this.copy(inv.getItem(HAND_SLOTS[0]));
            s.off = this.copy(inv.getItem(HAND_SLOTS[1]));
        } else {
            return;
        }
        NPC npc = CitizensAPI.getNPCRegistry().getById(h.npcId);
        if (npc != null) {
            this.apply(npc);
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        InventoryHolder inventoryHolder = top.getHolder();
        if (!(inventoryHolder instanceof Gui.EditHolder)) {
            return;
        }
        Gui.EditHolder h = (Gui.EditHolder)inventoryHolder;
        HumanEntity humanEntity = e.getWhoClicked();
        if (!(humanEntity instanceof Player)) {
            return;
        }
        Player p = (Player)humanEntity;
        int raw = e.getRawSlot();
        if (raw < 0) {
            return;
        }
        boolean editPage = h.page == Gui.Page.ARMOR || h.page == Gui.Page.HANDS;
        ClickType click = e.getClick();
        if (raw >= top.getSize()) {
            if (!editPage || click.isShiftClick() || click == ClickType.DOUBLE_CLICK) {
                e.setCancelled(true);
            }
            return;
        }
        if (editPage && this.isEditSlot(h.page, raw)) {
            if (click.isShiftClick() || click == ClickType.DOUBLE_CLICK) {
                e.setCancelled(true);
                return;
            }
            Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> this.readBack(h, top));
            return;
        }
        e.setCancelled(true);
        this.button(p, h, top, raw);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        Inventory top = e.getView().getTopInventory();
        InventoryHolder inventoryHolder = top.getHolder();
        if (!(inventoryHolder instanceof Gui.EditHolder)) {
            return;
        }
        Gui.EditHolder h = (Gui.EditHolder)inventoryHolder;
        boolean editPage = h.page == Gui.Page.ARMOR || h.page == Gui.Page.HANDS;
        Iterator iterator = e.getRawSlots().iterator();
        while (iterator.hasNext()) {
            int raw = (Integer)iterator.next();
            if (raw >= top.getSize() || editPage && this.isEditSlot(h.page, raw)) continue;
            e.setCancelled(true);
            return;
        }
        if (editPage) {
            Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> this.readBack(h, top));
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        Inventory top = e.getView().getTopInventory();
        InventoryHolder inventoryHolder = top.getHolder();
        if (inventoryHolder instanceof Gui.EditHolder) {
            Gui.EditHolder h = (Gui.EditHolder)inventoryHolder;
            this.readBack(h, top);
            this.save();
        }
    }

    private void button(Player p, Gui.EditHolder h, Inventory inv, int slot) {
        Settings s = this.settings.get(h.npcId);
        NPC npc = CitizensAPI.getNPCRegistry().getById(h.npcId);
        if (s == null || npc == null) {
            p.closeInventory();
            return;
        }
        if (slot == 26) {
            p.closeInventory();
            return;
        }
        if (slot == 8) {
            this.readBack(h, inv);
            this.save();
            if (h.page == Gui.Page.MAIN) {
                p.closeInventory();
            } else {
                this.open(p, h.npcId, Gui.Page.MAIN);
            }
            return;
        }
        block0 : switch (h.page) {
            case MAIN: {
                switch (slot) {
                    case 10: {
                        s.sit = !s.sit;
                        this.apply(npc);
                        this.decorate(inv, h, s, false);
                        break block0;
                    }
                    case 12: {
                        this.open(p, h.npcId, Gui.Page.ARMOR);
                        break block0;
                    }
                    case 14: {
                        s.useItem = !s.useItem;
                        this.decorate(inv, h, s, false);
                        break block0;
                    }
                    case 16: {
                        this.open(p, h.npcId, Gui.Page.PATH);
                        break block0;
                    }
                }
                break;
            }
            case ARMOR: {
                if (slot != 0) break;
                this.open(p, h.npcId, Gui.Page.HANDS);
                break;
            }
            case HANDS: {
                if (slot != 18) break;
                this.open(p, h.npcId, Gui.Page.ARMOR);
                break;
            }
            case PATH: {
                switch (slot) {
                    case 9: {
                        this.startPathPrompt(p, h.npcId);
                        break block0;
                    }
                    case 11: {
                        this.toggleSpeed(s, SpeedMode.SLOW, npc, inv, h);
                        break block0;
                    }
                    case 12: {
                        this.toggleSpeed(s, SpeedMode.SPRINT, npc, inv, h);
                        break block0;
                    }
                    case 13: {
                        this.toggleSpeed(s, SpeedMode.FASTEST, npc, inv, h);
                        break block0;
                    }
                    case 15: {
                        this.startRestPrompt(p, h.npcId);
                        break block0;
                    }
                }
            }
        }
    }

    private void toggleSpeed(Settings s, SpeedMode mode, NPC npc, Inventory inv, Gui.EditHolder h) {
        s.speed = s.speed == mode ? SpeedMode.NONE : mode;
        npc.getNavigator().cancelNavigation();
        this.decorate(inv, h, s, false);
    }

    private void startRestPrompt(Player p, int npcId) {
        p.closeInventory();
        Prompt pr = new Prompt();
        pr.type = PromptType.REST;
        pr.npcId = npcId;
        this.setPrompt(p, pr, 1800L, () -> {
            TownNpcManager.msg(p, "Rest time setup timed out.", NamedTextColor.RED);
            this.open(p, npcId, Gui.Page.PATH);
        });
        TownNpcManager.msg(p, "do /setresttime <seconds> to set the amount of time the npc waits until it moves on", NamedTextColor.GREEN);
    }

    private void startPathPrompt(Player p, int npcId) {
        p.closeInventory();
        Prompt pr = new Prompt();
        pr.type = PromptType.PATH;
        pr.npcId = npcId;
        this.setPrompt(p, pr, 3600L, () -> {
            TownNpcManager.msg(p, "Path setup timed out.", NamedTextColor.RED);
            this.open(p, npcId, Gui.Page.PATH);
        });
        TownNpcManager.msg(p, "do /startpoint to set the starting place, do /sidepoint to set a point inside the path, do /endpoint to set the place where the route ends, do /pathconfirrm to save it", NamedTextColor.GREEN);
    }

    public static class Settings {
        boolean sit;
        boolean useItem;
        ItemStack[] armor = new ItemStack[4];
        ItemStack main;
        ItemStack off;
        SpeedMode speed = SpeedMode.NONE;
        int restSeconds;
        Location start;
        Location end;
        List<Location> sides = new ArrayList<Location>();

        boolean hasPath() {
            return this.start != null && this.end != null;
        }

        List<Location> route() {
            ArrayList<Location> r = new ArrayList<Location>();
            r.add(this.start);
            r.addAll(this.sides);
            r.add(this.end);
            return r;
        }
    }

    public static enum SpeedMode {
        NONE,
        SLOW,
        SPRINT,
        FASTEST;

    }

    private static class Runner {
        int index = 1;
        boolean forward = true;
        long waitUntil = 0L;
        Location faceLoc;

        private Runner() {
        }
    }

    private static class UseState {
        long nextCycle = 0L;
        long secondAt = 0L;
        long lastCast = 0L;
        FishHook hook;

        private UseState() {
        }
    }

    private static class Prompt {
        PromptType type;
        int npcId;
        String name;
        Location start;
        Location end;
        List<Location> sides = new ArrayList<Location>();
        BukkitTask timeout;

        private Prompt() {
        }
    }

    private static enum PromptType {
        CREATE_NAME,
        CREATE_SKIN,
        REST,
        PATH;

    }
}

