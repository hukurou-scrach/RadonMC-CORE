package org.bukkit;
import java.util.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
public class Bukkit {
    private static Server server;
    public static Server getServer(){return server;}
    public static Collection<? extends Player> getOnlinePlayers(){return server.getOnlinePlayers();}
    public static Player getPlayerExact(String name){return server.getPlayerExact(name);}
    public static Player getPlayer(UUID id){return null;}
    public static World getWorld(String name){return server.getWorld(name);}
    public static void broadcastMessage(String message){server.broadcastMessage(message);}
    public static Inventory createInventory(InventoryHolder owner,int size,String title){return server.createInventory(owner,size,title);}
}
