package org.bukkit;
public enum Material {
    AIR, STONE, DIAMOND, EMERALD, NETHERITE_INGOT, AMETHYST_SHARD,
    DIAMOND_PICKAXE, DIAMOND_AXE, DIAMOND_SHOVEL, COMPASS, RED_BED,
    TRIAL_KEY, ENDER_PEARL, WRITABLE_BOOK, DIAMOND_SWORD, PAPER,
    GOLD_INGOT, SHIELD, CLOCK, HOPPER, IRON_SWORD, PLAYER_HEAD;
    public boolean isAir() { return this == AIR; }
    public static Material matchMaterial(String name) { try { return valueOf(name); } catch (Exception e) { return null; } }
}
