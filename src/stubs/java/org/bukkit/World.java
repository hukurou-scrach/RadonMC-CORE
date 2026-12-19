package org.bukkit;
public interface World {
    String getName();
    int getHighestBlockYAt(int x, int z);
    org.bukkit.block.Block getBlockAt(int x, int y, int z);
    boolean setSpawnLocation(Location location);
}
