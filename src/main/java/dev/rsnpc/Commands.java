/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.citizensnpcs.api.npc.NPC
 *  net.kyori.adventure.text.format.NamedTextColor
 *  net.kyori.adventure.text.format.TextColor
 *  org.bukkit.Material
 *  org.bukkit.command.Command
 *  org.bukkit.command.CommandExecutor
 *  org.bukkit.command.CommandSender
 *  org.bukkit.command.TabCompleter
 *  org.bukkit.entity.Player
 */
package dev.rsnpc;

import dev.rsnpc.Gui;
import dev.rsnpc.RsNpcPlugin;
import dev.rsnpc.ShopManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.citizensnpcs.api.npc.NPC;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

public class Commands
implements CommandExecutor,
TabCompleter {
    private static final String ADMIN = "rsnpc.admin";
    private final RsNpcPlugin plugin;

    public Commands(RsNpcPlugin plugin) {
        this.plugin = plugin;
    }

    private static void say(CommandSender s, String text, NamedTextColor c) {
        s.sendMessage(Gui.text(text, (TextColor)c));
    }

    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String lowered = cmd.getName().toLowerCase(Locale.ROOT);
        if (lowered.equals("da") || lowered.equals("darkauction") || lowered.startsWith("da:")) {
            return this.plugin.auction().command(sender, lowered, args);
        }
        switch (cmd.getName().toLowerCase(Locale.ROOT)) {
            case "rs": {
                return this.rs(sender, args);
            }
            case "rsnpc": {
                return this.rsnpc(sender, args);
            }
        }
        if (!(sender instanceof Player)) {
            Commands.say(sender, "Only players can use this command.", NamedTextColor.RED);
            return true;
        }
        Player p = (Player)sender;
        if (!p.hasPermission(ADMIN)) {
            Commands.say((CommandSender)p, "You don't have permission.", NamedTextColor.RED);
            return true;
        }
        switch (cmd.getName().toLowerCase(Locale.ROOT)) {
            case "spawntownnpc": {
                this.plugin.towns().startCreate(p);
                return true;
            }
            case "editnpc": {
                if (args.length == 0) {
                    Commands.say((CommandSender)p, "Usage: /editnpc <npc name>", NamedTextColor.RED);
                    return true;
                }
                NPC npc = this.plugin.towns().findTown(String.join((CharSequence)" ", args));
                if (npc == null) {
                    Commands.say((CommandSender)p, "No town NPC with that name.", NamedTextColor.RED);
                    return true;
                }
                this.plugin.towns().open(p, npc.getId(), Gui.Page.MAIN);
                return true;
            }
            case "setresttime": {
                return this.plugin.towns().handleRestTime(p, args);
            }
            case "startpoint": {
                return this.plugin.towns().handlePathPoint(p, "start");
            }
            case "sidepoint": {
                return this.plugin.towns().handlePathPoint(p, "side");
            }
            case "endpoint": {
                return this.plugin.towns().handlePathPoint(p, "end");
            }
            case "pathconfirrm": {
                return this.plugin.towns().handlePathPoint(p, "confirm");
            }
        }
        return false;
    }

    private boolean rs(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player) {
                Player p = (Player)sender;
                this.plugin.shop().open(p, false);
            } else {
                Commands.say(sender, "Only players can open the shop.", NamedTextColor.RED);
            }
            return true;
        }
        if (!sender.hasPermission(ADMIN)) {
            Commands.say(sender, "You don't have permission.", NamedTextColor.RED);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "setitem": {
                double price;
                if (args.length < 3) {
                    Commands.say(sender, "Usage: /rs setitem <item> <amount you get for selling 1>", NamedTextColor.RED);
                    return true;
                }
                Material m = Material.matchMaterial((String)args[1]);
                if (m == null || !m.isItem() || m.isAir()) {
                    Commands.say(sender, "Unknown item: " + args[1], NamedTextColor.RED);
                    return true;
                }
                try {
                    price = Double.parseDouble(args[2]);
                }
                catch (NumberFormatException e) {
                    Commands.say(sender, "That is not a number: " + args[2], NamedTextColor.RED);
                    return true;
                }
                if (!(price > 0.0) || Double.isInfinite(price)) {
                    Commands.say(sender, "The price must be above 0.", NamedTextColor.RED);
                    return true;
                }
                this.plugin.shop().setItem(m, price);
                Commands.say(sender, ShopManager.pretty(m) + " can now be sold for " + ShopManager.fmt(price) + " coins each.", NamedTextColor.GREEN);
                return true;
            }
            case "removeitem": {
                if (args.length < 2) {
                    Commands.say(sender, "Usage: /rs removeitem <item>", NamedTextColor.RED);
                    return true;
                }
                Material m = Material.matchMaterial((String)args[1]);
                if (m == null || !this.plugin.shop().removeItem(m)) {
                    Commands.say(sender, "That item is not in the shop pool.", NamedTextColor.RED);
                    return true;
                }
                Commands.say(sender, ShopManager.pretty(m) + " removed from the shop.", NamedTextColor.GREEN);
                return true;
            }
            case "rotate": {
                this.plugin.shop().rotate();
                Commands.say(sender, "Rotation Shop rotated. The next natural rotation still happens at 12 am / 12 pm.", NamedTextColor.GREEN);
                return true;
            }
        }
        Commands.say(sender, "Usage: /rs [setitem <item> <price>|removeitem <item>|rotate]", NamedTextColor.RED);
        return true;
    }

    private boolean rsnpc(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            Commands.say(sender, "Only players can use this command.", NamedTextColor.RED);
            return true;
        }
        Player p = (Player)sender;
        if (!p.hasPermission(ADMIN)) {
            Commands.say((CommandSender)p, "You don't have permission.", NamedTextColor.RED);
            return true;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("spawn") && (args[1].equalsIgnoreCase("darkauction") || args[1].equalsIgnoreCase("da"))) {
            this.plugin.auction().spawnNpc(p);
            Commands.say((CommandSender)p, "Dark Auction NPC spawned.", NamedTextColor.GREEN);
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("spawn")) {
            this.plugin.towns().spawnViolet(p);
            Commands.say((CommandSender)p, "Shop NPC spawned.", NamedTextColor.GREEN);
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("remove")) {
            Commands.say((CommandSender)p, this.plugin.towns().removeNearest(p) ? "NPC removed." : "No Violet or town NPC within 5 blocks.", NamedTextColor.GREEN);
            return true;
        }
        Commands.say((CommandSender)p, "Usage: /rsnpc <spawn|remove>", NamedTextColor.RED);
        return true;
    }

    public List<String> onTabComplete(CommandSender sender, Command cmd, String label, String[] args) {
        ArrayList<String> out;
        block9: {
            String name;
            block10: {
                block12: {
                    block11: {
                        out = new ArrayList<String>();
                        name = cmd.getName().toLowerCase(Locale.ROOT);
                        if (!name.equals("rs") || !sender.hasPermission(ADMIN)) break block10;
                        if (args.length != 1) break block11;
                        for (String s : new String[]{"setitem", "removeitem", "rotate"}) {
                            Commands.add(out, s, args[0]);
                        }
                        break block9;
                    }
                    if (args.length != 2 || !args[0].equalsIgnoreCase("setitem")) break block12;
                    String prefix = args[1].toLowerCase(Locale.ROOT);
                    for (Material m : Material.values()) {
                        if (!m.isItem() || m.isAir() || m.isLegacy()) continue;
                        String key = m.getKey().getKey();
                        if (key.startsWith(prefix)) {
                            out.add(key);
                        }
                        if (out.size() < 50) {
                            continue;
                        }
                        break block9;
                    }
                    break block9;
                }
                if (args.length != 2 || !args[0].equalsIgnoreCase("removeitem")) break block9;
                for (Material m : this.plugin.shop().pool().keySet()) {
                    Commands.add(out, m.getKey().getKey(), args[1]);
                }
                break block9;
            }
            if (name.equals("rsnpc") && args.length == 2 && args[0].equalsIgnoreCase("spawn")) {
                Commands.add(out, "darkauction", args[1]);
            } else if (name.equals("rsnpc") && args.length == 1) {
                Commands.add(out, "spawn", args[0]);
                Commands.add(out, "remove", args[0]);
            } else if (name.equals("editnpc") && args.length >= 1 && sender.hasPermission(ADMIN)) {
                String typed = String.join((CharSequence)" ", args);
                for (String n : this.plugin.towns().townNames()) {
                    Commands.add(out, n, typed);
                }
            }
        }
        return out;
    }

    private static void add(List<String> out, String option, String typed) {
        if (option.toLowerCase(Locale.ROOT).startsWith(typed.toLowerCase(Locale.ROOT))) {
            out.add(option);
        }
    }
}

