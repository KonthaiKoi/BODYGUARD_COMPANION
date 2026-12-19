package com.konthaikoi.bodyguard.registry;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModEntityTypes {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, BodyguardCompanion.MOD_ID);

    public static final RegistryObject<EntityType<BodyguardEntity>> BODYGUARD =
            ENTITY_TYPES.register("bodyguard", () ->
                    EntityType.Builder.of(BodyguardEntity::new, MobCategory.MISC)
                            .sized(0.6F, 1.8F)
                            .clientTrackingRange(8)
                            .build(BodyguardCompanion.MOD_ID + ":bodyguard"));

    private ModEntityTypes() {}
}
