package org.bukkit;
public class World {
    public String getName() { return "world"; }
    public int getHighestBlockYAt(int x, int z) { return 64; }
    public org.bukkit.block.Block getBlockAt(int x, int y, int z) { return new org.bukkit.block.Block(); }
    public boolean setSpawnLocation(Location location) { return true; }
}
