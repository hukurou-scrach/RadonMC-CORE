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
        for (String command : Arrays.asList("afk","afkzone","amethyst","tools","auction","billford","bounty","setthings","shop","home","keyall","combat","order","rtp","sell","warpgui","team","tpa","tpaccept","tpadeny")) {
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
        sender.sendMessage(color(text));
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
            msg(sender, "&cPlayers only.");
            return true;
        }
        switch (command.getName().toLowerCase(Locale.ROOT)) {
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
            default -> msg(player, "&cUnknown RadonMC command.");
        }
        return true;
    }

    private void toggleAfk(Player player) {
        boolean next = !afk.getOrDefault(player.getUniqueId(), false);
        afk.put(player.getUniqueId(), next);
        msg(player, next ? "&e&lAFKモードを開始しました。" : "&a&lAFKモードを終了しました。");
        player.setInvulnerable(next);
    }

    private void handleAfkZone(Player player, String[] args) {
        if (!player.hasPermission("radonmc.afkzone")) {
            msg(player, "&cPermission denied.");
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("set")) {
            getConfig().set("afkzone.world", player.getWorld().getName());
            getConfig().set("afkzone.x", player.getLocation().getBlockX());
            getConfig().set("afkzone.y", player.getLocation().getBlockY());
            getConfig().set("afkzone.z", player.getLocation().getBlockZ());
            saveConfig();
            msg(player, "&aAFKゾーンの中心を設定しました。");
            return;
        }
        msg(player, "&7Usage: /afkzone set");
    }

    private void handleAmethyst(Player player, String[] args) {
        try {
            if (args.length == 3 && args[0].equalsIgnoreCase("give") && player.hasPermission("radonmc.admin")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    msg(player, "&cPlayer not found.");
                    return;
                }
                database.addAmethyst(target.getUniqueId(), Integer.parseInt(args[2]));
                msg(player, "&aAmethystを付与しました: &b" + args[2]);
                return;
            }
            if (args.length == 3 && args[0].equalsIgnoreCase("set") && player.hasPermission("radonmc.admin")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    msg(player, "&cPlayer not found.");
                    return;
                }
                database.setAmethyst(target.getUniqueId(), Integer.parseInt(args[2]));
                msg(player, "&aAmethystを設定しました。");
                return;
            }
            int amount = database.getAmethyst(player.getUniqueId());
            openNamedGui(player, "&5Amethyst", 27);
            Inventory inventory = player.getOpenInventory().getTopInventory();
            ItemStack gem = namedItem(Material.AMETHYST_SHARD, "&dAmethyst Balance", "&7残高: &b" + amount);
            inventory.setItem(13, gem);
            msg(player, "&dAmethyst残高: &b" + amount);
        } catch (Exception exception) {
            msg(player, "&cUsage: /amethyst [give|set <player> <amount>]");
        }
    }

    private void openTools(Player player) {
        openNamedGui(player, "&bTools", 27);
        Inventory inventory = player.getOpenInventory().getTopInventory();
        inventory.setItem(10, namedItem(Material.DIAMOND_PICKAXE, "&bMining Tools", "&7採掘ツールメニュー"));
        inventory.setItem(12, namedItem(Material.DIAMOND_AXE, "&bWoodcutting Tools", "&7伐採ツールメニュー"));
        inventory.setItem(14, namedItem(Material.DIAMOND_SHOVEL, "&bDigging Tools", "&7採掘ツールメニュー"));
        inventory.setItem(16, namedItem(Material.COMPASS, "&bTool Settings", "&7カスタマイズ設定"));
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
                    msg(player, "&cオークションに出すアイテムを持ってください。");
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
                    msg(player, "&aオークションに出品しました: &e" + format(price));
                }
                return;
            }
            if (args[0].equalsIgnoreCase("cancel") && args.length == 2) {
                int id = Integer.parseInt(args[1]);
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "DELETE FROM auctions WHERE id=? AND owner=? AND claimed=0")) {
                    ps.setInt(1, id);
                    ps.setString(2, player.getUniqueId().toString());
                    if (ps.executeUpdate() > 0) msg(player, "&a出品を取り消しました。");
                    else msg(player, "&c取り消せません。");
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
                            "&7価格: &a" + format(rs.getDouble("price")),
                            "&7個数: " + rs.getInt("item_amount"),
                            "&e左クリックで購入");
                    inventory.setItem(slot++, item);
                }
            }
        } catch (SQLException exception) {
            msg(player, "&cオークションを読み込めませんでした。");
        }
    }

    private void handleBillford(Player player, String[] args) {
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
                msg(target, "&6" + player.getName() + "から請求 &a" + format(amount) + " &7(/billford accept)");
                msg(player, "&a請求を送信しました。");
            } catch (NumberFormatException exception) {
                msg(player, "&cInvalid amount.");
            }
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("accept")) {
            BillRequest request = billRequests.remove(player.getUniqueId());
            if (request == null) {
                msg(player, "&c請求がありません。");
                return;
            }
            if (!withdraw(player, request.amount)) {
                msg(player, "&c残高が不足しています。");
                return;
            }
            Player sender = Bukkit.getPlayer(request.sender);
            if (sender != null) {
                deposit(sender, request.amount);
                msg(sender, "&a請求を支払い済みにしました: " + player.getName());
            }
            msg(player, "&a請求を支払いました: " + format(request.amount));
            return;
        }
        msg(player, "&7Usage: /billford send <player> <amount> | /billford accept");
    }

    private void handleBounty(Player player, String[] args) {
        try {
            if (args.length == 2 && args[0].equalsIgnoreCase("place")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    msg(player, "&cPlayer not found.");
                    return;
                }
                if (target == player) {
                    msg(player, "&c自分に懸賞は設置できません。");
                    return;
                }
                openNamedGui(player, "&4Bounty: " + target.getName(), 27);
                player.getOpenInventory().getTopInventory().setItem(13,
                        namedItem(Material.DIAMOND_SWORD, "&c懸賞額を入力", "&7例: /bounty add " + target.getName() + " 100"));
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
                    msg(player, "&c最低額または残高を確認してください。");
                    return;
                }
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "INSERT INTO bounties(target,target_name,amount) VALUES(?,?,?) ON CONFLICT(target) DO UPDATE SET amount=amount+excluded.amount")) {
                    ps.setString(1, target.getUniqueId().toString());
                    ps.setString(2, target.getName());
                    ps.setDouble(3, amount);
                    ps.executeUpdate();
                }
                Bukkit.broadcastMessage(color("&4[懸賞] &c" + target.getName() + " &7に懸賞: &e" + format(amount)));
                return;
            }
            if (args.length == 1 && args[0].equalsIgnoreCase("top")) {
                try (PreparedStatement ps = database.connection().prepareStatement(
                        "SELECT target_name,amount FROM bounties ORDER BY amount DESC LIMIT 10");
                     ResultSet rs = ps.executeQuery()) {
                    msg(player, "&4&l懸賞ランキング");
                    while (rs.next()) msg(player, "&c" + rs.getString("target_name") + " &7- &e" + format(rs.getDouble("amount")));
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
                msg(player, "&aWarpを設定しました: " + args[1]);
            } catch (SQLException exception) {
                msg(player, "&cWarpを保存できませんでした。");
            }
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("setspawn")) {
            player.getWorld().setSpawnLocation(player.getLocation());
            msg(player, "&aSpawnを設定しました。");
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
                    inventory.setItem(slot++, namedItem(Material.RED_BED, "&a" + name, "&7クリックでテレポート"));
                    if (slot >= 27) break;
                }
                return;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("set")) {
                int limit = getConfig().getInt("homes.default-limit", 3);
                if (database.getHomes(player.getUniqueId()).size() >= limit && !database.getHomes(player.getUniqueId()).contains(args[1])) {
                    msg(player, "&cホーム上限に達しています。");
                    return;
                }
                database.setHome(player.getUniqueId(), args[1].toLowerCase(Locale.ROOT), player.getLocation());
                msg(player, "&aHomeを設定しました: " + args[1]);
                return;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("delete")) {
                if (database.deleteHome(player.getUniqueId(), args[1].toLowerCase(Locale.ROOT)))
                    msg(player, "&aHomeを削除しました: " + args[1]);
                else msg(player, "&cHomeが見つかりません。");
                return;
            }
            if (args.length == 1) {
                Location location = database.getHome(player.getUniqueId(), args[0].toLowerCase(Locale.ROOT));
                if (location == null) {
                    msg(player, "&cHomeが見つかりません。");
                    return;
                }
                player.teleport(location);
                msg(player, "&aHomeへテレポートしました: " + args[0]);
                return;
            }
        } catch (SQLException exception) {
            msg(player, "&cHomeデータを保存できませんでした。");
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
                target.sendMessage(color("&6&lKEYALL! &e" + args[0] + "を受け取りました。"));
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
                ? "&cCombat中: &e" + Math.max(1, remaining / 1000) + "秒"
                : "&aCombat外です。");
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
                msg(player, "&a注文を作成しました。");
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
                            "&7価格: &a" + format(rs.getDouble("price"))));
                }
            }
        } catch (Exception exception) {
            msg(player, "&cUsage: /order create <buy|sell> <item> <amount> <price>");
        }
    }

    private void handleRtp(Player player) {
        long cooldown = getConfig().getLong("rtp.cooldown-seconds", 300) * 1000L;
        Long last = rtpCooldown.get(player.getUniqueId());
        if (last != null && System.currentTimeMillis() - last < cooldown) {
            long seconds = (cooldown - (System.currentTimeMillis() - last)) / 1000;
            msg(player, "&cRTPクールダウン: " + seconds + "秒");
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
            msg(player, "&aランダムテレポートしました: &e" + x + ", " + y + ", " + z);
            return;
        }
        msg(player, "&c安全な場所が見つかりませんでした。");
    }

    private void handleSell(Player player) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            msg(player, "&c売却するアイテムを持ってください。");
            return;
        }
        double price = calculateSellPrice(hand);
        if (price <= 0) {
            msg(player, "&cこのアイテムは売却できません。");
            return;
        }
        player.getInventory().setItemInMainHand(null);
        deposit(player, price);
        msg(player, "&a売却しました: &e" + format(price));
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
                inventory.setItem(slot++, namedItem(Material.ENDER_PEARL, "&b" + warp, "&7クリックでテレポート"));
                if (slot >= 54) break;
            }
        } catch (SQLException exception) {
            msg(player, "&cWarpを読み込めませんでした。");
        }
    }

    private void handleTeam(Player player, String[] args) {
        try {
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
                msg(player, "&aチームを作成しました: " + args[1]);
                return;
            }
            if (args.length == 3 && args[0].equalsIgnoreCase("invite")) {
                Player target = Bukkit.getPlayerExact(args[2]);
                if (target == null) {
                    msg(player, "&cPlayer not found.");
                    return;
                }
                if (!isTeamOwner(player, args[1])) {
                    msg(player, "&cチームオーナーのみ招待できます。");
                    return;
                }
                teleportRequests.put(target.getUniqueId(), player.getUniqueId());
                msg(target, "&a" + player.getName() + " がチームに招待しました: " + args[1]);
                msg(player, "&a招待を送信しました。");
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
                msg(player, "&aチームに参加しました: " + args[1]);
                return;
            }
            msg(player, "&7Usage: /team create <name> | /team invite <team> <player> | /team join <team>");
        } catch (SQLException exception) {
            msg(player, "&cチームを処理できませんでした。");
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
            msg(player, "&c自分自身には送信できません。");
            return;
        }
        teleportRequests.put(target.getUniqueId(), player.getUniqueId());
        msg(player, "&aテレポートリクエストを送信しました: " + target.getName());
        msg(target, "&a" + player.getName() + " がテレポートをリクエストしました。");
        msg(target, "&7/tpaccept または /tpadeny");
    }

    private void acceptTpa(Player player) {
        UUID requesterId = teleportRequests.remove(player.getUniqueId());
        if (requesterId == null) {
            msg(player, "&cリクエストがありません。");
            return;
        }
        Player requester = Bukkit.getPlayer(requesterId);
        if (requester == null) {
            msg(player, "&cプレイヤーがオフラインです。");
            return;
        }
        requester.teleport(player.getLocation());
        msg(requester, "&aテレポートリクエストが承認されました。");
        msg(player, "&aテレポートリクエストを承認しました。");
    }

    private void denyTpa(Player player) {
        UUID requesterId = teleportRequests.remove(player.getUniqueId());
        if (requesterId == null) {
            msg(player, "&cリクエストがありません。");
            return;
        }
        Player requester = Bukkit.getPlayer(requesterId);
        if (requester != null) msg(requester, "&cテレポートリクエストは拒否されました。");
        msg(player, "&cテレポートリクエストを拒否しました。");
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
        String title = event.getView().getTitle();
        if (!title.startsWith(ChatColor.DARK_GRAY.toString()) && title.equals(" ") ) return;
        if (title.contains("Radon Shop")) {
            event.setCancelled(true);
            int slot = event.getRawSlot();
            if (slot == 10) buyShop(player, Material.STONE, 64, 64.0);
            if (slot == 12) buyShop(player, Material.DIAMOND, 1, 2500.0);
            if (slot == 14) buyShop(player, Material.EMERALD, 1, 300.0);
            if (slot == 16) buyShop(player, Material.NETHERITE_INGOT, 1, 15000.0);
        } else if (title.contains("Warps")) {
            event.setCancelled(true);
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getItemMeta() == null) return;
            String warpName = ChatColor.stripColor(item.getItemMeta().getDisplayName());
            try {
                Location location = database.getWarp(warpName);
                if (location != null) player.teleport(location);
            } catch (SQLException exception) {
                msg(player, "&cWarpテレポートに失敗しました。");
            }
        } else if (title.contains("Homes")) {
            event.setCancelled(true);
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getItemMeta() == null) return;
            String homeName = ChatColor.stripColor(item.getItemMeta().getDisplayName()).toLowerCase(Locale.ROOT);
            try {
                Location location = database.getHome(player.getUniqueId(), homeName);
                if (location != null) player.teleport(location);
                player.closeInventory();
            } catch (SQLException exception) {
                msg(player, "&cHomeテレポートに失敗しました。");
            }
        } else if (title.contains("Auctions")) {
            event.setCancelled(true);
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getItemMeta() == null) return;
            String display = ChatColor.stripColor(item.getItemMeta().getDisplayName());
            try {
                int id = Integer.parseInt(display.substring(1, display.indexOf(' ')));
                buyAuction(player, id);
            } catch (Exception ignored) {}
        } else if (title.contains("Tools") || title.contains("Amethyst") || title.contains("Bounty")) {
            event.setCancelled(true);
        }
    }

    private void buyShop(Player player, Material material, int amount, double price) {
        if (!withdraw(player, price)) {
            msg(player, "&c残高が不足しています。");
            return;
        }
        HashMap<Integer, ItemStack> overflow = player.getInventory().addItem(new ItemStack(material, amount));
        if (!overflow.isEmpty()) {
            deposit(player, price);
            msg(player, "&cインベントリに空きがありません。");
        }
    }

    private void buyAuction(Player player, int id) {
        try (PreparedStatement ps = database.connection().prepareStatement(
                "SELECT owner,owner_name,item,item_amount,price FROM auctions WHERE id=? AND claimed=0 AND ends_at>?")) {
            ps.setInt(1, id);
            ps.setLong(2, System.currentTimeMillis());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    msg(player, "&cオークションは終了しています。");
                    return;
                }
                String ownerId = rs.getString("owner");
                if (ownerId.equals(player.getUniqueId().toString())) {
                    msg(player, "&c自分の出品は購入できません。");
                    return;
                }
                double price = rs.getDouble("price");
                if (!withdraw(player, price)) {
                    msg(player, "&c残高が不足しています。");
                    return;
                }
                Material material = Material.matchMaterial(rs.getString("item"));
                if (material == null) material = Material.PAPER;
                HashMap<Integer, ItemStack> overflow = player.getInventory().addItem(
                        new ItemStack(material, rs.getInt("item_amount")));
                if (!overflow.isEmpty()) {
                    deposit(player, price);
                    msg(player, "&cインベントリに空きがありません。");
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
                msg(player, "&aオークション商品を購入しました: &e" + format(price));
            }
        } catch (Exception exception) {
            msg(player, "&c購入処理に失敗しました。");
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
