package com.konthaikoi.bodyguard.data;

/** Controls whether the Companion may consume food from its own inventory. */
public enum CompanionFoodPolicy {
    AUTOMATIC,
    OWNER_ONLY;

    public static CompanionFoodPolicy fromId(String value) {
        if (value == null) return AUTOMATIC;
        try { return valueOf(value.toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException ignored) { return AUTOMATIC; }
    }

    public CompanionFoodPolicy next() {
        return this == AUTOMATIC ? OWNER_ONLY : AUTOMATIC;
    }
}
