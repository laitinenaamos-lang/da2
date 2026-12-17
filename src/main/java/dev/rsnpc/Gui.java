/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.kyori.adventure.text.Component
 *  net.kyori.adventure.text.format.TextColor
 *  net.kyori.adventure.text.format.TextDecoration
 *  org.bukkit.Material
 *  org.bukkit.inventory.Inventory
 *  org.bukkit.inventory.InventoryHolder
 *  org.bukkit.inventory.ItemFlag
 *  org.bukkit.inventory.ItemStack
 *  org.bukkit.inventory.meta.ItemMeta
 */
package dev.rsnpc;

import java.util.Arrays;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class Gui {
    public static final TextColor VIOLET = TextColor.color((int)0x8F00FF);

    private Gui() {
    }

    public static Component text(String s, TextColor c) {
        return Component.text((String)s, (TextColor)c).decoration(TextDecoration.ITALIC, false);
    }

    /** GUI filler from SantPack2: black_stained_glass_pane with custom_model_data 204 (minecraft:item/gui_filler) */
    public static ItemStack filler() {
        ItemStack it = new ItemStack(Material.BLACK_STAINED_GLASS_PANE);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text(" ").decoration(TextDecoration.ITALIC, false));
        meta.setCustomModelData(Integer.valueOf(204));
        meta.setHideTooltip(true);
        meta.addItemFlags(new ItemFlag[]{ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP});
        it.setItemMeta(meta);
        return it;
    }

    public static ItemStack item(Material m, Component name, boolean glint, Component ... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        if (name != null) {
            meta.displayName(name);
        }
        if (lore != null && lore.length > 0) {
            meta.lore(Arrays.asList(lore));
        }
        if (glint) {
            meta.setEnchantmentGlintOverride(Boolean.valueOf(true));
        }
        meta.addItemFlags(new ItemFlag[]{ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP});
        it.setItemMeta(meta);
        return it;
    }

    public static final class EditHolder
    implements InventoryHolder {
        public final int npcId;
        public final Page page;
        private Inventory inv;

        public EditHolder(int npcId, Page page) {
            this.npcId = npcId;
            this.page = page;
        }

        public void setInventory(Inventory inv) {
            this.inv = inv;
        }

        public Inventory getInventory() {
            return this.inv;
        }
    }

    public static final class ShopHolder
    implements InventoryHolder {
        public final boolean canSell;
        private Inventory inv;

        public ShopHolder(boolean canSell) {
            this.canSell = canSell;
        }

        public void setInventory(Inventory inv) {
            this.inv = inv;
        }

        public Inventory getInventory() {
            return this.inv;
        }
    }

    public static enum Page {
        MAIN,
        ARMOR,
        HANDS,
        PATH;

    }
}

