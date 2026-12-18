package org.bukkit.plugin;
import org.bukkit.event.Listener;
public interface PluginManager {
    void registerEvents(Listener listener,Object plugin);
    Object getPlugin(String name);
    void disablePlugin(Object plugin);
}
