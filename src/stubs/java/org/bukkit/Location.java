package org.bukkit;
public class Location {
    private World world; private double x,y,z; private float yaw,pitch;
    public Location(World world, double x, double y, double z) { this(world,x,y,z,0,0); }
    public Location(World world, double x, double y, double z, float yaw, float pitch) { this.world=world; this.x=x; this.y=y; this.z=z; this.yaw=yaw; this.pitch=pitch; }
    public World getWorld() { return world; }
    public double getX(){return x;} public double getY(){return y;} public double getZ(){return z;}
    public float getYaw(){return yaw;} public float getPitch(){return pitch;}
    public int getBlockX(){return (int)x;} public int getBlockY(){return (int)y;} public int getBlockZ(){return (int)z;}
}
