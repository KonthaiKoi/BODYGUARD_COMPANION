package com.konthaikoi.bodyguard.registry;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

/** Datapack-extensible entity classification for defensive target acquisition. */
public final class BodyguardEntityTags {
    public static final TagKey<EntityType<?>> HOSTILE = TagKey.create(
            Registries.ENTITY_TYPE,
            new ResourceLocation(BodyguardCompanion.MOD_ID, "hostile"));

    private BodyguardEntityTags() {}
}
