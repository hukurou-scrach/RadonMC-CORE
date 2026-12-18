package org.bukkit.event.inventory;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.InventoryView; import org.bukkit.inventory.ItemStack;
public class InventoryClickEvent {
    public HumanEntity getWhoClicked(){return null;} public InventoryView getView(){return null;}
    public void setCancelled(boolean value){}
    public int getRawSlot(){return 0;} public ItemStack getCurrentItem(){return null;}
}
