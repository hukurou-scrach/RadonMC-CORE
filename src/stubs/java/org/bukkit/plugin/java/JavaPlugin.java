package org.bukkit.plugin.java;
import org.bukkit.Server;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File; import java.util.logging.Logger;
public class JavaPlugin {
    public Server getServer(){return null;} public YamlConfiguration getConfig(){return null;}
    public void saveDefaultConfig(){} public File getDataFolder(){return new File(".");}
    public void saveConfig(){}
    public Logger getLogger(){return Logger.getLogger("Radon");}
    public PluginCommand getCommand(String name){return null;}
    public void onEnable(){} public void onDisable(){}
    public void reloadConfig(){}
}
