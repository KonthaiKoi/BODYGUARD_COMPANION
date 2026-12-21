package com.konthaikoi.bodyguard.data;

/** Persistent work orders that a Companion can execute near its current position. */
public enum CompanionWorkOrder {
    NONE,
    WOODCUTTING,
    STONE_MINING,
    ORE_MINING,
    FARMING,
    PLANTING,
    COLLECT_ITEMS,
    BUILD_PLATFORM,
    BUILD_WALL;

    public static CompanionWorkOrder fromId(String value) {
        if (value == null) return NONE;
        try { return valueOf(value.toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException ignored) { return NONE; }
    }
}
