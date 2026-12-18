package com.radonmc.core;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.sql.*;
import java.util.*;

final class SQLiteDatabase implements AutoCloseable {
    private Connection connection;

    synchronized void connect(java.io.File file) throws SQLException {
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("PRAGMA foreign_keys = ON");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS amethyst (uuid TEXT PRIMARY KEY, amount INTEGER NOT NULL DEFAULT 0)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS homes (uuid TEXT, name TEXT, world TEXT, x REAL, y REAL, z REAL, yaw REAL, pitch REAL, PRIMARY KEY(uuid, name))");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS warps (name TEXT PRIMARY KEY, world TEXT, x REAL, y REAL, z REAL, yaw REAL, pitch REAL)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS auctions (id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT, owner_name TEXT, item TEXT, item_amount INTEGER, price REAL, ends_at INTEGER, claimed BOOLEAN DEFAULT 0)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS bounties (target TEXT PRIMARY KEY, target_name TEXT, amount REAL NOT NULL)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS teams (name TEXT PRIMARY KEY, owner TEXT)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS team_members (team TEXT, uuid TEXT, role TEXT, PRIMARY KEY(team, uuid))");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS orders (id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT, owner_name TEXT, type TEXT, item TEXT, amount INTEGER, price REAL, state TEXT)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS key_history (id INTEGER PRIMARY KEY AUTOINCREMENT, giver TEXT, key_name TEXT, recipients INTEGER, created_at INTEGER)");
        }
    }

    synchronized Connection connection() {
        return connection;
    }

    synchronized int getAmethyst(UUID uuid) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT amount FROM amethyst WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt("amount") : 0;
            }
        }
    }

    synchronized void addAmethyst(UUID uuid, int amount) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO amethyst(uuid, amount) VALUES(?, ?) ON CONFLICT(uuid) DO UPDATE SET amount=amount+excluded.amount")) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, amount);
            ps.executeUpdate();
        }
    }

    synchronized boolean setAmethyst(UUID uuid, int amount) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO amethyst(uuid, amount) VALUES(?, ?) ON CONFLICT(uuid) DO UPDATE SET amount=excluded.amount")) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, amount);
            ps.executeUpdate();
            return true;
        }
    }

    synchronized void setHome(UUID uuid, String name, Location location) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO homes(uuid,name,world,x,y,z,yaw,pitch) VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(uuid,name) DO UPDATE SET world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z,yaw=excluded.yaw,pitch=excluded.pitch")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name);
            ps.setString(3, location.getWorld().getName());
            ps.setDouble(4, location.getX());
            ps.setDouble(5, location.getY());
            ps.setDouble(6, location.getZ());
            ps.setFloat(7, location.getYaw());
            ps.setFloat(8, location.getPitch());
            ps.executeUpdate();
        }
    }

    synchronized boolean deleteHome(UUID uuid, String name) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("DELETE FROM homes WHERE uuid=? AND name=?")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name);
            return ps.executeUpdate() > 0;
        }
    }

    synchronized Location getHome(UUID uuid, String name) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM homes WHERE uuid=? AND name=?")) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? locationFromResult(rs) : null;
            }
        }
    }

    synchronized List<String> getHomes(UUID uuid) throws SQLException {
        List<String> homes = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT name FROM homes WHERE uuid=? ORDER BY name")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) homes.add(rs.getString("name"));
            }
        }
        return homes;
    }

    synchronized void setWarp(String name, Location location) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO warps(name,world,x,y,z,yaw,pitch) VALUES(?,?,?,?,?,?,?) ON CONFLICT(name) DO UPDATE SET world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z,yaw=excluded.yaw,pitch=excluded.pitch")) {
            ps.setString(1, name);
            ps.setString(2, location.getWorld().getName());
            ps.setDouble(3, location.getX());
            ps.setDouble(4, location.getY());
            ps.setDouble(5, location.getZ());
            ps.setFloat(6, location.getYaw());
            ps.setFloat(7, location.getPitch());
            ps.executeUpdate();
        }
    }

    synchronized Location getWarp(String name) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM warps WHERE name=?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? locationFromResult(rs) : null;
            }
        }
    }

    synchronized List<String> getWarps() throws SQLException {
        List<String> warps = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT name FROM warps ORDER BY name")) {
            while (rs.next()) warps.add(rs.getString("name"));
        }
        return warps;
    }

    private Location locationFromResult(ResultSet rs) throws SQLException {
        World world = Bukkit.getWorld(rs.getString("world"));
        if (world == null) return null;
        return new Location(world, rs.getDouble("x"), rs.getDouble("y"), rs.getDouble("z"), rs.getFloat("yaw"), rs.getFloat("pitch"));
    }

    @Override
    public synchronized void close() throws Exception {
        if (connection != null) connection.close();
    }
}
