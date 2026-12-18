package org.bukkit.command;
import java.util.List;
public interface TabExecutor { boolean onCommand(CommandSender sender, Command command, String label, String[] args); List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args); }
