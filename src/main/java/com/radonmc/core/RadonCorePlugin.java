package com.radonmc.core;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.Material;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class RadonCorePlugin extends JavaPlugin implements Listener, TabExecutor {
    private SQLiteDatabase database;
    private Economy vault;
    private final Map<UUID, Long> combat = new HashMap<>();
    private final Map<UUID, Long> rtpCooldown = new HashMap<>();
    private final Map<UUID, UUID> teleportRequests = new HashMap<>();
    private final Map<UUID, Boolean> afk = new HashMap<>();
    private final Map<UUID, BillRequest> billRequests = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        database = new SQLiteDatabase();
        try {
            database.connect(new File(getDataFolder(), "radonmc.sqlite"));
        } catch (SQLException exception) {
            getLogger().severe("Could not open SQLite database: " + exception.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        setupVault();
        getServer().getPluginManager().registerEvents(this, this);
        for (String command : Arrays.asList("radon","afk","afkzone","amethyst","tools","auction","billford","bounty","setthings","shop","home","keyall","combat","order","rtp","sell","warpgui","team","tpa","tpaccept","tpadeny")) {
            if (getCommand(command) != null) {
                getCommand(command).setExecutor(this);
                getCommand(command).setTabCompleter(this);
            }
        }
        startSchedulers();
        getLogger().info("RadonMC-CORE enabled.");
    }

    @Override
    public void onDisable() {
        if (database != null) {
            try {
                database.close();
            } catch (Exception exception) {
                getLogger().warning("Could not close SQLite database: " + exception.getMessage());
            }
        }
    }

    private void setupVault() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) return;
        RegisteredServiceProvider<Economy> provider =
                getServer().getServicesManager().getRegistration(Economy.class);
        if (provider != null) vault = provider.getProvider();
    }

    private void startSchedulers() {
        getServer().getScheduler().runTaskTimer(this, () -> {
            long combatMs = getConfig().getLong("combat.duration-seconds", 30) * 1000L;
            combat.entrySet().removeIf(entry -> System.currentTimeMillis() - entry.getValue() > combatMs);
        }, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, () -> {
            double reward = getConfig().getDouble("afk.reward-per-minute", 100.0);
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (afk.getOrDefault(player.getUniqueId(), false)) {
                    deposit(player, reward);
                    player.sendActionBar(color("&a+ " + format(reward) + " AFK reward"));
                }
            }
        }, 1200L, 1200L);
    }

    public double balance(Player player) {
        if (vault != null) return vault.getBalance(player);
        try (PreparedStatement ps = database.connection().prepareStatement(
                "CREATE TABLE IF NOT EXISTS fallback_balances (uuid TEXT PRIMARY KEY, amount REAL NOT NULL);")) {
            ps.execute();
        } catch (SQLException ignored) {}
        try (PreparedStatement ps = database.connection().prepareStatement("SELECT amount FROM fallback_balances WHERE uuid=?")) {
            ps.setString(1, player.getUniqueId().toString());
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getDouble("amount") : 0.0; }
        } catch (SQLException exception) { return 0.0; }
    }

    public boolean withdraw(Player player, double amount) {
        if (amount < 0 || balance(player) < amount) return false;
        if (vault != null) return vault.withdrawPlayer(player, amount).transactionSuccess();
        try (PreparedStatement ps = database.connection().prepareStatement(
                "INSERT INTO fallback_balances(uuid,amount) VALUES(?,?) ON CONFLICT(uuid) DO UPDATE SET amount=amount-excluded.amount")) {
            ps.setString(1, player.getUniqueId().toString());
            ps.setDouble(2, -amount);
            ps.executeUpdate();
            return true;
        } catch (SQLException exception) { return false; }
    }

    public void deposit(Player player, double amount) {
        if (vault != null) vault.depositPlayer(player, amount);
        else {
            try (PreparedStatement ps = database.connection().prepareStatement(
                    "INSERT INTO fallback_balances(uuid,amount) VALUES(?,?) ON CONFLICT(uuid) DO UPDATE SET amount=amount+excluded.amount")) {
                ps.setString(1, player.getUniqueId().toString());
                ps.setDouble(2, amount);
                ps.executeUpdate();
            } catch (SQLException ignored) {}
        }
    }

    public String format(double amount) {
        return getConfig().getString("economy.currency-symbol", "$") + String.format(Locale.US, "%,.2f", amount);
    }

    private String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    private void msg(CommandSender sender, String text) {
        sender.sendMessage(color("&8[&bRadon&fMC&8] &r" + text));
    }

    private void openMainMenu(Player player) {
        openNamedGui(player, "&8RadonMC | Menu", 54);
        Inventory inventory = player.getOpenInventory().getTopInventory();
        inventory.setItem(10, namedItem(Material.EMERALD, "&aShop", "&7Browse server items"));
        inventory.setItem(11, namedItem(Material.GOLD_INGOT, "&6Auction House", "&7Browse player listings"));
        inventory.setItem(12, namedItem(Material.RED_BED, "&cHomes", "&7Manage and visit your homes"));
        inventory.setItem(13, namedItem(Material.ENDER_PEARL, "&bWarps", "&7Travel to a server warp"));
        inventory.setItem(14, namedItem(Material.DIAMOND_PICKAXE, "&3Tools", "&7Open the tools menu"));
        inventory.setItem(19, namedItem(Material.AMETHYST_SHARD, "&dAmethyst", "&7View your balance"));
        inventory.setItem(20, namedItem(Material.DIAMOND_SWORD, "&cBounties", "&7View active bounties"));
        inventory.setItem(21, namedItem(Material.WRITABLE_BOOK, "&eOrders", "&7Browse player orders"));
        inventory.setItem(22, namedItem(Material.SHIELD, "&9Teams", "&7View team options"));
        inventory.setItem(23, namedItem(Material.PAPER, "&bPlayer Teleport", "&7Choose an online player"));
        inventory.setItem(24, namedItem(Material.COMPASS, "&aRandom Teleport", "&7Choose a safe destination"));
        inventory.setItem(30, namedItem(Material.CLOCK, "&eAFK Mode", "&7Toggle AFK status"));
        inventory.setItem(31, namedItem(Material.HOPPER, "&6Sell Hand Item", "&7Sell the item in your hand"));
        inventory.setItem(32, namedItem(Material.IRON_SWORD, "&cCombat Status", "&7View your combat timer"));
        inventory.setItem(33, namedItem(Material.GOLD_INGOT, "&6Bills", "&7View bill payment instructions"));
    }

    private String plainTitle(String title) {
        return ChatColor.stripColor(title);
    }

    @EventHandler
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim) || !(event.getDamager() instanceof Player attacker)) return;
        long now = System.currentTimeMillis();
        combat.put(attacker.getUniqueId(), now);
        combat.put(victim.getUniqueId(), now);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        combat.remove(event.getPlayer().getUniqueId());
        afk.remove(event.getPlayer().getUniqueId());
        teleportRequests.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            msg(sender, "&cThis command is available in-game.");
            return true;
        }
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "radon", "menu" -> openMainMenu(player);
            case "afk" -> toggleAfk(player);
            case "afkzone" -> handleAfkZone(player, args);
            case "amethyst" -> handleAmethyst(player, args);
            case "tools" -> openTools(player);
            case "auction" -> handleAuction(player, args);
            case "billford" -> handleBillford(player, args);
            case "bounty" -> handleBounty(player, args);
            case "setthings" -> handleSetthings(player, args);
            case "shop" -> openShop(player);
            case "home" -> handleHome(player, args);
            case "keyall" -> handleKeyall(player, args);
            case "combat" -> handleCombat(player);
            case "order" -> handleOrder(player, args);
            case "rtp" -> handleRtp(player);
            case "sell" -> handleSell(player);
            case "warpgui" -> openWarps(player);
            case "team" -> handleTeam(player, args);
            case "tpa" -> handleTpa(player, args);
            case "tpaccept" -> acceptTpa(player);
            case "tpadeny" -> denyTpa(player);
            default -> msg(player, "&cUnknown command.");
        }
        return true;
    }

    private void toggleAfk(Player player) {
        boolean next = !afk.getOrDefault(player.getUniqueId(), false);
        afk.put(player.getUniqueId(), next);
        msg(player, next ? "&aAFK mode enabled." : "&eAFK mode disabled.");
        player.setInvulnerable(next);
    }

    private void handleAfkZone(Player player, String[] args) {
        if (!player.hasPermission("radonmc.afkzone")) {
            msg(player, "&cYou don't have permission to change the AFK zone.");
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("set")) {
            getConfig().set("afkzone.world", player.getWorld().getName());
            getConfig().set("afkzone.x", player.getLocation().getBlockX());
            getConfig().set("afkzone.y", player.getLocation().getBlockY());
            getConfig().set("afkzone.z", player.getLocation().getBlockZ());
            saveConfig();
            msg(player, "&aAFK zone center saved.");
            return;
        }
        msg(player, "&7Usage: /afkzone set");
    }

    private void handleAmethyst(Player player, String[] args) {
        try {
            if (args.length == 3 && args[0].equalsIgnoreCase("give") && player.hasPermission("radonmc.admin")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    msg(player, "&cPlayer not found or offline.");
                    return;
                }
                database.addAmethyst(target.getUniqueId(), Integer.parseInt(args[2]));
                msg(player, "&aAdded &d" + args[2] + " Amethyst &ato " + target.getName() + ".");
                return;
            }
            if (args.length == 3 && args[0].equalsIgnoreCase("set") && player.hasPermission("radonmc.admin")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    msg(player, "&cPlayer not found.");
                    return;
                }
                database.setAmethyst(target.getUniqueId(), Integer.parseInt(args[2]));
                msg(player, "&aUpdated " + target.getName() + "'s Amethyst balance.");
                return;
            }
            int amount = database.getAmethyst(player.getUniqueId());
            openNamedGui(player, "&5Amethyst", 27);
            Inventory inventory = player.getOpenInventory().getTopInventory();
            ItemStack gem = namedItem(Material.AMETHYST_SHARD, "&dAmethyst Balance", "&7Balance: &f" + amount);
            inventory.setItem(13, gem);
            msg(player, "&dYour Amethyst balance: &f" + amount);
        } catch (Exception exception) {
            msg(player, "&cUsage: /amethyst [give|set <player> <amount>]");
        }
    }

    private void openTools(Player player) {
        openNamedGui(player, "&bTools", 27);
        Inventory inventory = player.getOpenInventory().getTopInventory();
        inventory.setItem(10, namedItem(Material.DIAMOND_PICKAXE, "&bMining Tools", "&7Mining tool options"));
        inventory.setItem(12, namedItem(Material.DIAMOND_AXE, "&bWoodcutting Tools", "&7Woodcutting tool options"));
        inventory.setItem(14, namedItem(Material.DIAMOND_SHOVEL, "&bDigging Tools", "&7Digging tool options"));
        inventory.setItem(16, namedItem(Material.COMPASS, "&bTool Settings", "&7Customize your tools"));
    }

    private void handleAuction(Player player, String[] args) {
        try {
            if (args.length == 0 || args[0].equalsIgnoreCase("browse")) {
                openAuction(player);
                return;
            }
            if (args[0].equalsIgnoreCase("start") && args.length == 2) {
                ItemStack hand = player.getInventory().getItemInMainHand();
                if (hand.getType().isAir()) {
                    msg(player, "&cHold the item you want to list.");
                    return;
                }
                double price = Double.parseDouble(args[1]);
                long endsAt = System.currentTimeMillis() + getConfig().getLong("auction.default-duration-seconds", 86400) * 1000L;
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "INSERT INTO auctions(owner,owner_name,item,item_amount,price,ends_at) VALUES(?,?,?,?,?,?)")) {
                    ps.setString(1, player.getUniqueId().toString());
                    ps.setString(2, player.getName());
                    ps.setString(3, hand.getType().name());
                    ps.setInt(4, hand.getAmount());
                    ps.setDouble(5, price);
                    ps.setLong(6, endsAt);
                    ps.executeUpdate();
                    player.getInventory().setItemInMainHand(null);
                    msg(player, "&aListing created for &e" + format(price) + "&a.");
                }
                return;
            }
            if (args[0].equalsIgnoreCase("cancel") && args.length == 2) {
                int id = Integer.parseInt(args[1]);
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "DELETE FROM auctions WHERE id=? AND owner=? AND claimed=0")) {
                    ps.setInt(1, id);
                    ps.setString(2, player.getUniqueId().toString());
                    if (ps.executeUpdate() > 0) msg(player, "&aListing cancelled and returned.");
                    else msg(player, "&cThat listing could not be cancelled.");
                }
                return;
            }
            msg(player, "&7Usage: /auction [browse|start <price>|cancel <id>]");
        } catch (Exception exception) {
            msg(player, "&cInvalid auction command.");
        }
    }

    private void openAuction(Player player) {
        openNamedGui(player, "&6Auctions", 54);
        Inventory inventory = player.getOpenInventory().getTopInventory();
        try (PreparedStatement ps = database.connection().prepareStatement(
                "SELECT id,owner_name,item,item_amount,price FROM auctions WHERE claimed=0 AND ends_at>? ORDER BY id DESC LIMIT 45")) {
            ps.setLong(1, System.currentTimeMillis());
            try (ResultSet rs = ps.executeQuery()) {
                int slot = 0;
                while (rs.next()) {
                    Material material = Material.matchMaterial(rs.getString("item"));
                    if (material == null) material = Material.PAPER;
                    ItemStack item = namedItem(material, "&e#" + rs.getInt("id") + " &f" + rs.getString("owner_name"),
                            "&7Price: &a" + format(rs.getDouble("price")),
                            "&7Amount: &f" + rs.getInt("item_amount"),
                            "&eClick to purchase");
                    inventory.setItem(slot++, item);
                }
            }
        } catch (SQLException exception) {
            msg(player, "&cCouldn't load auction listings.");
        }
    }

    private void handleBillford(Player player, String[] args) {
        if (args.length == 0) {
            openNamedGui(player, "&8RadonMC | Bills", 27);
            player.getOpenInventory().getTopInventory().setItem(13,
                    namedItem(Material.GOLD_INGOT, "&6Bill Payments",
                            "&7Send: /billford send <player> <amount>",
                            "&7Pay: /billford accept"));
            return;
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("send")) {
            Player target = Bukkit.getPlayerExact(args[1]);
            try {
                double amount = Double.parseDouble(args[2]);
                if (target == null) {
                    msg(player, "&cPlayer not found.");
                    return;
                }
                if (amount <= 0) {
                    msg(player, "&cInvalid amount.");
                    return;
                }
                billRequests.put(target.getUniqueId(), new BillRequest(player.getUniqueId(), player.getName(), amount));
                msg(target, "&f" + player.getName() + " sent you a bill for &e" + format(amount) + "&f. Use &b/billford accept&f to pay.");
                msg(player, "&aBill request sent.");
            } catch (NumberFormatException exception) {
                msg(player, "&cInvalid amount.");
            }
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("accept")) {
            BillRequest request = billRequests.remove(player.getUniqueId());
            if (request == null) {
                msg(player, "&cYou don't have any pending bills.");
                return;
            }
            if (!withdraw(player, request.amount)) {
                msg(player, "&cInsufficient balance.");
                return;
            }
            Player sender = Bukkit.getPlayer(request.sender);
            if (sender != null) {
                deposit(sender, request.amount);
                msg(sender, "&a" + player.getName() + " paid your bill.");
            }
            msg(player, "&aBill paid: &f" + format(request.amount));
            return;
        }
        msg(player, "&7Usage: /billford send <player> <amount> | /billford accept");
    }

    private void handleBounty(Player player, String[] args) {
        try {
            if (args.length == 0) {
                openBountyGui(player);
                return;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("place")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    msg(player, "&cPlayer not found.");
                    return;
                }
                if (target == player) {
                    msg(player, "&cYou can't place a bounty on yourself.");
                    return;
                }
                openNamedGui(player, "&4Bounty: " + target.getName(), 27);
                player.getOpenInventory().getTopInventory().setItem(13,
                        namedItem(Material.DIAMOND_SWORD, "&cPlace a bounty", "&7Use /bounty add " + target.getName() + " <amount>"));
                return;
            }
            if (args.length == 3 && args[0].equalsIgnoreCase("add")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                double amount = Double.parseDouble(args[2]);
                if (target == null) {
                    msg(player, "&cPlayer not found.");
                    return;
                }
                if (amount < getConfig().getDouble("bounty.minimum", 100.0) || !withdraw(player, amount)) {
                    msg(player, "&cCheck the minimum bounty and your balance.");
                    return;
                }
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "INSERT INTO bounties(target,target_name,amount) VALUES(?,?,?) ON CONFLICT(target) DO UPDATE SET amount=amount+excluded.amount")) {
                    ps.setString(1, target.getUniqueId().toString());
                    ps.setString(2, target.getName());
                    ps.setDouble(3, amount);
                    ps.executeUpdate();
                }
                Bukkit.broadcastMessage(color("&8[&cBounty&8] &f" + target.getName() + " &7— &e" + format(amount)));
                return;
            }
            if (args.length == 1 && args[0].equalsIgnoreCase("top")) {
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "SELECT target_name,amount FROM bounties ORDER BY amount DESC LIMIT 10");
                     ResultSet rs = ps.executeQuery()) {
                    msg(player, "&c&lBounty Leaderboard");
                    while (rs.next()) msg(player, "&f" + rs.getString("target_name") + " &8• &e" + format(rs.getDouble("amount")));
                }
                return;
            }
            msg(player, "&7Usage: /bounty place <player> | /bounty add <player> <amount> | /bounty top");
        } catch (Exception exception) {
            msg(player, "&cInvalid bounty command.");
        }
    }

    private void handleSetthings(Player player, String[] args) {
        if (!player.hasPermission("radonmc.admin")) {
            msg(player, "&cPermission denied.");
            return;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("setwarp")) {
            try {
                database.setWarp(args[1].toLowerCase(Locale.ROOT), player.getLocation());
                msg(player, "&aWarp saved: &f" + args[1]);
            } catch (SQLException exception) {
                msg(player, "&cCouldn't save that warp.");
            }
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("setspawn")) {
            player.getWorld().setSpawnLocation(player.getLocation());
            msg(player, "&aWorld spawn updated.");
            return;
        }
        msg(player, "&7Usage: /setthings setspawn | /setthings setwarp <name>");
    }

    private void openShop(Player player) {
        openNamedGui(player, "&0Radon Shop", 27);
        Inventory inventory = player.getOpenInventory().getTopInventory();
        inventory.setItem(10, namedItem(Material.STONE, "&f64x Stone", "&aBuy: " + format(64), "&cSell: " + format(16)));
        inventory.setItem(12, namedItem(Material.DIAMOND, "&bDiamond", "&aBuy: " + format(2500), "&cSell: " + format(800)));
        inventory.setItem(14, namedItem(Material.EMERALD, "&aEmerald", "&aBuy: " + format(300), "&cSell: " + format(120)));
        inventory.setItem(16, namedItem(Material.NETHERITE_INGOT, "&5Netherite Ingot", "&aBuy: " + format(15000), "&cSell: " + format(6000)));
    }

    private void handleHome(Player player, String[] args) {
        try {
            if (args.length == 0) {
                openNamedGui(player, "&aHomes", 27);
                Inventory inventory = player.getOpenInventory().getTopInventory();
                int slot = 0;
                for (String name : database.getHomes(player.getUniqueId())) {
                    inventory.setItem(slot++, namedItem(Material.RED_BED, "&a" + name, "&7Click to teleport"));
                    if (slot >= 27) break;
                }
                return;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("set")) {
                int limit = getConfig().getInt("homes.default-limit", 3);
                if (database.getHomes(player.getUniqueId()).size() >= limit && !database.getHomes(player.getUniqueId()).contains(args[1])) {
                    msg(player, "&cYou've reached your home limit.");
                    return;
                }
                database.setHome(player.getUniqueId(), args[1].toLowerCase(Locale.ROOT), player.getLocation());
                msg(player, "&aHome saved: &f" + args[1]);
                return;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("delete")) {
                if (database.deleteHome(player.getUniqueId(), args[1].toLowerCase(Locale.ROOT)))
                    msg(player, "&aHome deleted: &f" + args[1]);
                else msg(player, "&cHome not found.");
                return;
            }
            if (args.length == 1) {
                Location location = database.getHome(player.getUniqueId(), args[0].toLowerCase(Locale.ROOT));
                if (location == null) {
                    msg(player, "&cHome not found.");
                    return;
                }
                player.teleport(location);
                msg(player, "&aTeleported to home: &f" + args[0]);
                return;
            }
        } catch (SQLException exception) {
            msg(player, "&cCouldn't save or load your homes.");
        }
    }

    private void handleKeyall(Player player, String[] args) {
        if (!player.hasPermission("radonmc.admin")) {
            msg(player, "&cPermission denied.");
            return;
        }
        if (args.length != 2) {
            msg(player, "&7Usage: /keyall <key-name> <amount>");
            return;
        }
        try {
            int amount = Integer.parseInt(args[1]);
            ItemStack key = namedItem(Material.TRIAL_KEY, "&6" + args[0], "&7Server Key");
            key.setAmount(Math.min(amount, 64));
            int recipients = 0;
            for (Player target : Bukkit.getOnlinePlayers()) {
                target.getInventory().addItem(key.clone());
                msg(target, "&6&lKEY DROP &7• &fYou received a &e" + args[0] + "&f key.");
                recipients++;
            }
            try (PreparedStatement ps = database.connection().prepareStatement(
                    "INSERT INTO key_history(giver,key_name,recipients,created_at) VALUES(?,?,?,?)")) {
                ps.setString(1, player.getUniqueId().toString());
                ps.setString(2, args[0]);
                ps.setInt(3, recipients);
                ps.setLong(4, System.currentTimeMillis());
                ps.executeUpdate();
            }
            Bukkit.broadcastMessage(color("&6&lKEYALL &7by &e" + player.getName()));
        } catch (Exception exception) {
            msg(player, "&cUsage: /keyall <key-name> <amount>");
        }
    }

    private void handleCombat(Player player) {
        Long lastHit = combat.get(player.getUniqueId());
        long duration = getConfig().getLong("combat.duration-seconds", 30) * 1000L;
        long remaining = lastHit == null ? 0 : duration - (System.currentTimeMillis() - lastHit);
        msg(player, remaining > 0
                ? "&cIn combat: &f" + Math.max(1, remaining / 1000) + "s remaining"
                : "&aYou're out of combat.");
    }

    private void handleOrder(Player player, String[] args) {
        try {
            if (args.length == 5 && args[0].equalsIgnoreCase("create")) {
                double price = Double.parseDouble(args[4]);
                int amount = Integer.parseInt(args[3]);
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "INSERT INTO orders(owner,owner_name,type,item,amount,price,state) VALUES(?,?,?,?,?,?,?)")) {
                    ps.setString(1, player.getUniqueId().toString());
                    ps.setString(2, player.getName());
                    ps.setString(3, args[1].equalsIgnoreCase("buy") ? "buy" : "sell");
                    ps.setString(4, args[2]);
                    ps.setInt(5, amount);
                    ps.setDouble(6, price);
                    ps.setString(7, "open");
                    ps.executeUpdate();
                }
                msg(player, "&aOrder created.");
                return;
            }
            openNamedGui(player, "&eOrders", 54);
            Inventory inventory = player.getOpenInventory().getTopInventory();
            try (PreparedStatement ps = database.connection().prepareStatement(
                    "SELECT id,owner_name,type,item,amount,price FROM orders WHERE state='open' ORDER BY id DESC LIMIT 45");
                 ResultSet rs = ps.executeQuery()) {
                int slot = 0;
                while (rs.next()) {
                    inventory.setItem(slot++, namedItem(Material.WRITABLE_BOOK,
                            "&e#" + rs.getInt("id") + " " + rs.getString("type"),
                            "&7" + rs.getString("owner_name"),
                            "&f" + rs.getInt("amount") + "x " + rs.getString("item"),
                            "&7Price: &a" + format(rs.getDouble("price"))));
                }
            }
        } catch (Exception exception) {
            msg(player, "&cUsage: /order create <buy|sell> <item> <amount> <price>");
        }
    }

    private void handleRtp(Player player) {
        openNamedGui(player, "&8RadonMC | Random Teleport", 27);
        player.getOpenInventory().getTopInventory().setItem(13,
                namedItem(Material.ENDER_PEARL, "&aFind a Safe Location", "&7Click to begin random teleport"));
    }

    private void performRtp(Player player) {
        long cooldown = getConfig().getLong("rtp.cooldown-seconds", 300) * 1000L;
        Long last = rtpCooldown.get(player.getUniqueId());
        if (last != null && System.currentTimeMillis() - last < cooldown) {
            long seconds = (cooldown - (System.currentTimeMillis() - last)) / 1000;
            msg(player, "&cRandom teleport is on cooldown for " + seconds + "s.");
            return;
        }
        World world = Bukkit.getWorld(getConfig().getString("rtp.world", "world"));
        if (world == null) world = player.getWorld();
        int min = getConfig().getInt("rtp.min-radius", 100);
        int max = getConfig().getInt("rtp.max-radius", 5000);
        int attempts = getConfig().getInt("rtp.attempts", 30);
        for (int i = 0; i < attempts; i++) {
            double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
            double radius = ThreadLocalRandom.current().nextDouble(min, max);
            int x = (int) Math.round(Math.cos(angle) * radius);
            int z = (int) Math.round(Math.sin(angle) * radius);
            int y = world.getHighestBlockYAt(x, z);
            if (world.getBlockAt(x, y - 1, z).isPassable()) continue;
            Location location = new Location(world, x + 0.5, y + 1, z + 0.5);
            player.teleport(location);
            rtpCooldown.put(player.getUniqueId(), System.currentTimeMillis());
            msg(player, "&aTeleported to a safe location.");
            return;
        }
        msg(player, "&cCouldn't find a safe location. Please try again.");
    }

    private void handleSell(Player player) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            msg(player, "&cHold an item to sell.");
            return;
        }
        double price = calculateSellPrice(hand);
        if (price <= 0) {
            msg(player, "&cThat item can't be sold.");
            return;
        }
        player.getInventory().setItemInMainHand(null);
        deposit(player, price);
        msg(player, "&aSold your items for &e" + format(price) + "&a.");
    }

    private double calculateSellPrice(ItemStack item) {
        if (item.getType() == Material.DIAMOND) return 800.0 * item.getAmount();
        if (item.getType() == Material.EMERALD) return 120.0 * item.getAmount();
        if (item.getType() == Material.STONE) return 0.25 * item.getAmount();
        if (item.getType() == Material.NETHERITE_INGOT) return 6000.0 * item.getAmount();
        if (item.getType().name().endsWith("_ORE") || item.getType().name().endsWith("_INGOT")) {
            return 20.0 * item.getAmount();
        }
        return 0.0;
    }

    private void openWarps(Player player) {
        openNamedGui(player, "&9Warps", 54);
        Inventory inventory = player.getOpenInventory().getTopInventory();
        try {
            int slot = 0;
            for (String warp : database.getWarps()) {
                inventory.setItem(slot++, namedItem(Material.ENDER_PEARL, "&b" + warp, "&7Click to teleport"));
                if (slot >= 54) break;
            }
        } catch (SQLException exception) {
            msg(player, "&cCouldn't load warps.");
        }
    }

    private void openTpaGui(Player player) {
        openNamedGui(player, "&8RadonMC | Teleport", 54);
        Inventory inventory = player.getOpenInventory().getTopInventory();
        int slot = 0;
        for (Player target : Bukkit.getOnlinePlayers()) {
            if (target.equals(player)) continue;
            inventory.setItem(slot++, namedItem(Material.PLAYER_HEAD, "&b" + target.getName(),
                    "&7Click to request a teleport"));
            if (slot >= inventory.getSize()) break;
        }
        if (slot == 0) inventory.setItem(22, namedItem(Material.PAPER, "&7No other players online"));
    }

    private void openBountyGui(Player player) {
        openNamedGui(player, "&8RadonMC | Bounties", 54);
        Inventory inventory = player.getOpenInventory().getTopInventory();
        try (PreparedStatement ps = database.connection().prepareStatement(
                "SELECT target_name,amount FROM bounties ORDER BY amount DESC LIMIT 45");
             ResultSet rs = ps.executeQuery()) {
            int slot = 0;
            while (rs.next()) {
                inventory.setItem(slot++, namedItem(Material.DIAMOND_SWORD,
                        "&c" + rs.getString("target_name"),
                        "&7Bounty: &e" + format(rs.getDouble("amount"))));
            }
            if (slot == 0) inventory.setItem(22, namedItem(Material.PAPER, "&7No active bounties"));
        } catch (SQLException exception) {
            msg(player, "&cCouldn't load bounties.");
        }
    }

    private void openTeamGui(Player player) {
        openNamedGui(player, "&8RadonMC | Teams", 54);
        Inventory inventory = player.getOpenInventory().getTopInventory();
        try (PreparedStatement ps = database.connection().prepareStatement(
                "SELECT name FROM teams ORDER BY name LIMIT 45");
             ResultSet rs = ps.executeQuery()) {
            int slot = 0;
            while (rs.next()) {
                inventory.setItem(slot++, namedItem(Material.SHIELD, "&9" + rs.getString("name"),
                        "&7Click to join this team"));
            }
            if (slot == 0) inventory.setItem(22, namedItem(Material.PAPER, "&7No teams yet",
                    "&7Create one with /team create <name>"));
        } catch (SQLException exception) {
            msg(player, "&cCouldn't load teams.");
        }
    }

    private void handleTeam(Player player, String[] args) {
        try {
            if (args.length == 0) {
                openTeamGui(player);
                return;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("create")) {
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "INSERT INTO teams(name,owner) VALUES(?,?)")) {
                    ps.setString(1, args[1].toLowerCase(Locale.ROOT));
                    ps.setString(2, player.getUniqueId().toString());
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "INSERT INTO team_members(team,uuid,role) VALUES(?,?,?)")) {
                    ps.setString(1, args[1].toLowerCase(Locale.ROOT));
                    ps.setString(2, player.getUniqueId().toString());
                    ps.setString(3, "owner");
                    ps.executeUpdate();
                }
                msg(player, "&aTeam created: &f" + args[1]);
                return;
            }
            if (args.length == 3 && args[0].equalsIgnoreCase("invite")) {
                Player target = Bukkit.getPlayerExact(args[2]);
                if (target == null) {
                    msg(player, "&cPlayer not found.");
                    return;
                }
                if (!isTeamOwner(player, args[1])) {
                    msg(player, "&cOnly the team owner can invite players.");
                    return;
                }
                teleportRequests.put(target.getUniqueId(), player.getUniqueId());
                msg(target, "&a" + player.getName() + " invited you to team &f" + args[1] + "&a.");
                msg(player, "&aTeam invitation sent.");
                return;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("join")) {
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "INSERT OR IGNORE INTO team_members(team,uuid,role) VALUES(?,?,?)")) {
                    ps.setString(1, args[1].toLowerCase(Locale.ROOT));
                    ps.setString(2, player.getUniqueId().toString());
                    ps.setString(3, "member");
                    ps.executeUpdate();
                }
                msg(player, "&aJoined team: &f" + args[1]);
                return;
            }
            msg(player, "&7Usage: /team create <name> | /team invite <team> <player> | /team join <team>");
        } catch (SQLException exception) {
            msg(player, "&cCouldn't process that team action.");
        }
    }

    private boolean isTeamOwner(Player player, String team) throws SQLException {
        try (PreparedStatement ps = database.connection().prepareStatement(
                "SELECT 1 FROM teams WHERE name=? AND owner=?")) {
            ps.setString(1, team.toLowerCase(Locale.ROOT));
            ps.setString(2, player.getUniqueId().toString());
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        }
    }

    private void handleTpa(Player player, String[] args) {
        if (args.length == 0) {
            openTpaGui(player);
            return;
        }
        if (args.length != 1) {
            msg(player, "&7Usage: /tpa <player>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            msg(player, "&cPlayer not found.");
            return;
        }
        if (target == player) {
            msg(player, "&cYou can't send a request to yourself.");
            return;
        }
        teleportRequests.put(target.getUniqueId(), player.getUniqueId());
        msg(player, "&aTeleport request sent to &f" + target.getName() + "&a.");
        msg(target, "&f" + player.getName() + " sent you a teleport request.");
        msg(target, "&7Use /tpaccept or /tpadeny.");
    }

    private void acceptTpa(Player player) {
        UUID requesterId = teleportRequests.remove(player.getUniqueId());
        if (requesterId == null) {
            msg(player, "&cYou don't have a pending request.");
            return;
        }
        Player requester = Bukkit.getPlayer(requesterId);
        if (requester == null) {
            msg(player, "&cThat player is no longer online.");
            return;
        }
        requester.teleport(player.getLocation());
        msg(requester, "&aYour teleport request was accepted.");
        msg(player, "&aTeleport request accepted.");
    }

    private void denyTpa(Player player) {
        UUID requesterId = teleportRequests.remove(player.getUniqueId());
        if (requesterId == null) {
            msg(player, "&cYou don't have a pending request.");
            return;
        }
        Player requester = Bukkit.getPlayer(requesterId);
        if (requester != null) msg(requester, "&cYour teleport request was declined.");
        msg(player, "&cTeleport request declined.");
    }

    private void openNamedGui(Player player, String title, int size) {
        Inventory inventory = Bukkit.createInventory(null, size, color(title));
        player.openInventory(inventory);
    }

    private ItemStack namedItem(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(color(name));
        List<String> lines = new ArrayList<>();
        for (String line : lore) lines.add(color(line));
        meta.setLore(lines);
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String title = plainTitle(event.getView().getTitle());
        if (!title.startsWith("RadonMC | ") && !title.contains("Radon Shop")
                && !title.equals("Warps") && !title.equals("Homes") && !title.equals("Auctions")
                && !title.equals("Tools") && !title.equals("Amethyst") && !title.contains("Bounty")
                && !title.equals("Orders")) return;
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= event.getView().getTopInventory().getSize()) return;

        if (title.equals("RadonMC | Menu")) {
            switch (slot) {
                case 10 -> openShop(player);
                case 11 -> openAuction(player);
                case 12 -> handleHome(player, new String[0]);
                case 13 -> openWarps(player);
                case 14 -> openTools(player);
                case 19 -> handleAmethyst(player, new String[0]);
                case 20 -> openBountyGui(player);
                case 21 -> handleOrder(player, new String[0]);
                case 22 -> openTeamGui(player);
                case 23 -> openTpaGui(player);
                case 24 -> handleRtp(player);
                case 30 -> toggleAfk(player);
                case 31 -> handleSell(player);
                case 32 -> handleCombat(player);
                case 33 -> handleBillford(player, new String[0]);
            }
        } else if (title.contains("Radon Shop")) {
            if (slot == 10) buyShop(player, Material.STONE, 64, 64.0);
            if (slot == 12) buyShop(player, Material.DIAMOND, 1, 2500.0);
            if (slot == 14) buyShop(player, Material.EMERALD, 1, 300.0);
            if (slot == 16) buyShop(player, Material.NETHERITE_INGOT, 1, 15000.0);
        } else if (title.startsWith("RadonMC | Random Teleport")) {
            if (slot == 13) {
                player.closeInventory();
                performRtp(player);
            }
        } else if (title.startsWith("RadonMC | Teleport")) {
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getItemMeta() == null) return;
            String targetName = plainTitle(item.getItemMeta().getDisplayName());
            if (Bukkit.getPlayerExact(targetName) != null) {
                player.closeInventory();
                handleTpa(player, new String[]{targetName});
            }
        } else if (title.equals("Warps")) {
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getItemMeta() == null) return;
            String warpName = plainTitle(item.getItemMeta().getDisplayName());
            try {
                Location location = database.getWarp(warpName);
                if (location != null) {
                    player.closeInventory();
                    player.teleport(location);
                    msg(player, "&aWarped to &f" + warpName + "&a.");
                }
            } catch (SQLException exception) {
                msg(player, "&cCouldn't teleport to that warp.");
            }
        } else if (title.equals("Homes")) {
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getItemMeta() == null) return;
            String homeName = plainTitle(item.getItemMeta().getDisplayName()).toLowerCase(Locale.ROOT);
            try {
                Location location = database.getHome(player.getUniqueId(), homeName);
                if (location != null) {
                    player.closeInventory();
                    player.teleport(location);
                    msg(player, "&aTeleported to home &f" + homeName + "&a.");
                }
            } catch (SQLException exception) {
                msg(player, "&cCouldn't teleport to that home.");
            }
        } else if (title.equals("Auctions")) {
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getItemMeta() == null) return;
            String display = plainTitle(item.getItemMeta().getDisplayName());
            try {
                int id = Integer.parseInt(display.substring(1, display.indexOf(' ')));
                buyAuction(player, id);
            } catch (Exception ignored) {}
        } else if (title.startsWith("RadonMC | Teams")) {
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getItemMeta() == null) return;
            String teamName = plainTitle(item.getItemMeta().getDisplayName());
            if (teamName.startsWith("No teams")) return;
            try {
                player.closeInventory();
                handleTeam(player, new String[]{"join", teamName});
            } catch (Exception ignored) {
                msg(player, "&cCouldn't join that team.");
            }
        }
    }

    private void buyShop(Player player, Material material, int amount, double price) {
        if (!withdraw(player, price)) {
            msg(player, "&cInsufficient balance.");
            return;
        }
        HashMap<Integer, ItemStack> overflow = player.getInventory().addItem(new ItemStack(material, amount));
        if (!overflow.isEmpty()) {
            deposit(player, price);
            msg(player, "&cYour inventory is full.");
        }
    }

    private void buyAuction(Player player, int id) {
        try (PreparedStatement ps = database.connection().prepareStatement(
                "SELECT owner,owner_name,item,item_amount,price FROM auctions WHERE id=? AND claimed=0 AND ends_at>?")) {
            ps.setInt(1, id);
            ps.setLong(2, System.currentTimeMillis());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    msg(player, "&cThat auction has ended or is no longer available.");
                    return;
                }
                String ownerId = rs.getString("owner");
                if (ownerId.equals(player.getUniqueId().toString())) {
                    msg(player, "&cYou can't buy your own listing.");
                    return;
                }
                double price = rs.getDouble("price");
                if (!withdraw(player, price)) {
                    msg(player, "&cInsufficient balance.");
                    return;
                }
                Material material = Material.matchMaterial(rs.getString("item"));
                if (material == null) material = Material.PAPER;
                HashMap<Integer, ItemStack> overflow = player.getInventory().addItem(
                        new ItemStack(material, rs.getInt("item_amount")));
                if (!overflow.isEmpty()) {
                    deposit(player, price);
                    msg(player, "&cYour inventory is full.");
                    return;
                }
                try (PreparedStatement claim = database.connection().prepareStatement(
                        "UPDATE auctions SET claimed=1 WHERE id=?")) {
                    claim.setInt(1, id);
                    claim.executeUpdate();
                }
                Player owner = Bukkit.getPlayer(UUID.fromString(ownerId));
                if (owner != null) {
                    double fee = getConfig().getDouble("auction.fee-percent", 5.0);
                    deposit(owner, price * (1.0 - fee / 100.0));
                }
                msg(player, "&aPurchased the listing for &e" + format(price) + "&a.");
            }
        } catch (Exception exception) {
            msg(player, "&cPurchase failed. Please try again.");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();
        if (args.length == 1) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getName().toLowerCase(Locale.ROOT).startsWith(args[0].toLowerCase(Locale.ROOT)))
                    completions.add(player.getName());
            }
        }
        return completions;
    }

    private record BillRequest(UUID sender, String senderName, double amount) {}
}
