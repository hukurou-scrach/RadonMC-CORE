package org.bukkit.plugin.java;
import org.bukkit.Server;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.Plugin;
import java.io.File; import java.util.logging.Logger;
public class JavaPlugin implements Plugin {
    public Server getServer(){return null;} public FileConfiguration getConfig(){return null;}
    public void saveDefaultConfig(){} public File getDataFolder(){return new File(".");}
    public void saveConfig(){}
    public Logger getLogger(){return Logger.getLogger("Radon");}
    public PluginCommand getCommand(String name){return null;}
    public void onEnable(){} public void onDisable(){}
    public void reloadConfig(){}
}
