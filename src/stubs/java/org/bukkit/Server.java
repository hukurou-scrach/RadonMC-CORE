package org.bukkit;
import java.util.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicesManager;
import org.bukkit.plugin.Plugin;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.scheduler.BukkitScheduler;
public interface Server {
    PluginManager getPluginManager(); BukkitScheduler getScheduler(); ServicesManager getServicesManager();
    Collection<? extends Player> getOnlinePlayers(); Player getPlayerExact(String name);
    World getWorld(String name); void broadcastMessage(String message);
    Inventory createInventory(InventoryHolder owner,int size,String title);
}
