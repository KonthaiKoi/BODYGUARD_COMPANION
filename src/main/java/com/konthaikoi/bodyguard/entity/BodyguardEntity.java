package com.konthaikoi.bodyguard.entity;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.Level;

/** Initial entity shell; gameplay behaviour is added in later verified phases. */
public class BodyguardEntity extends PathfinderMob {
    public BodyguardEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
    }
}
