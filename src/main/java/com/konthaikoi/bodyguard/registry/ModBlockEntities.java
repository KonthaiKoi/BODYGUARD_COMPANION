package com.konthaikoi.bodyguard.registry;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.block.CorpseBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, BodyguardCompanion.MOD_ID);

    public static final RegistryObject<BlockEntityType<CorpseBlockEntity>> BODYGUARD_CORPSE =
            BLOCK_ENTITIES.register("bodyguard_corpse", () ->
                    BlockEntityType.Builder.of(CorpseBlockEntity::new,
                            ModBlocks.BODYGUARD_CORPSE.get()).build(null));

    private ModBlockEntities() {}
}
