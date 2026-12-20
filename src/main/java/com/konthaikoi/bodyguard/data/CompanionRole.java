package com.konthaikoi.bodyguard.data;

/** Server-authoritative access roles for a shared Companion. */
public enum CompanionRole {
    OWNER,
    MANAGER,
    MEMBER,
    VIEWER;

    public boolean canManage() {
        return this == OWNER || this == MANAGER;
    }

    public boolean canUseEverydayCommands() {
        return this == OWNER || this == MANAGER || this == MEMBER;
    }

    public static CompanionRole fromId(String value) {
        if (value == null) return null;
        try { return valueOf(value.toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException ignored) { return null; }
    }
}
