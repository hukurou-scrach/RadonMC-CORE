package org.bukkit.inventory;
import java.util.HashMap;
public interface Inventory {
    int getSize(); void setItem(int slot,ItemStack item); HashMap<Integer,ItemStack> addItem(ItemStack... items);
}
