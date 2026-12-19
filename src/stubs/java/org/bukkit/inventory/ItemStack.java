package org.bukkit.inventory;
import org.bukkit.Material;
import org.bukkit.inventory.meta.ItemMeta;
public class ItemStack {
    public ItemStack(Material material){this.material=material;} public ItemStack(Material material,int amount){this.material=material;this.amount=amount;}
    private Material material; private int amount=1; private ItemMeta meta;
    public Material getType(){return material;} public int getAmount(){return amount;} public void setAmount(int amount){this.amount=amount;}
    public ItemMeta getItemMeta(){return meta;} public boolean setItemMeta(ItemMeta meta){this.meta=meta;return true;}
    public ItemStack clone(){ItemStack i=new ItemStack(material,amount);i.setItemMeta(meta);return i;} public boolean isEmpty(){return false;}
}
