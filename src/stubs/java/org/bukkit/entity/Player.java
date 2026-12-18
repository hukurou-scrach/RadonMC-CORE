package org.bukkit.entity;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.PlayerInventory;
public interface Player extends CommandSender, OfflinePlayer {
    UUID getUniqueId(); String getName(); World getWorld(); Location getLocation();
    void teleport(Location location); void setInvulnerable(boolean value);
    PlayerInventory getInventory(); InventoryView getOpenInventory(); void openInventory(Inventory inventory);
    void closeInventory(); void sendActionBar(String message);
}
