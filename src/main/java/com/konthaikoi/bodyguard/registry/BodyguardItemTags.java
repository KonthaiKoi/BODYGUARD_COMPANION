package com.konthaikoi.bodyguard.registry;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/** Datapack-extensible allowlists for modded weapons and offhand equipment. */
public final class BodyguardItemTags {
    public static final TagKey<Item> MAIN_HAND_EQUIPMENT = TagKey.create(
            Registries.ITEM, new ResourceLocation(BodyguardCompanion.MOD_ID, "equipment/main_hand"));
    public static final TagKey<Item> OFF_HAND_EQUIPMENT = TagKey.create(
            Registries.ITEM, new ResourceLocation(BodyguardCompanion.MOD_ID, "equipment/off_hand"));

    private BodyguardItemTags() {}
}
