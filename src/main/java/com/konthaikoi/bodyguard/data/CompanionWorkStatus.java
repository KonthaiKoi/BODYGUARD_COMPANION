package com.konthaikoi.bodyguard.data;

import java.util.Locale;

/** Runtime status for the currently assigned Companion task. This is synchronized, not persisted. */
public enum CompanionWorkStatus {
    IDLE,
    SEARCHING,
    MOVING,
    WORKING,
    WAITING_FOR_SUPPLIES,
    NO_TARGET,
    BLOCKED_BY_RULES,
    UNREACHABLE,
    INVENTORY_FULL;

    public String translationKey() {
        return "bodyguard_companion.work_status."
                + name().toLowerCase(Locale.ROOT);
    }

    public static CompanionWorkStatus fromId(String value) {
        if (value == null) return IDLE;
        try {
            return valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return IDLE;
        }
    }
}
