package org.bukkit.scheduler;
public interface BukkitScheduler {
    void runTaskTimer(Object plugin,Runnable runnable,long delay,long period);
}
