package com.konthaikoi.bodyguard.data;

/** Persistent lifecycle status of one Companion entity projection. */
public enum CompanionLifecycleState {
    CREATING,
    ACTIVE,
    PARKING,
    PARKED,
    DEAD,
    ERROR
}
