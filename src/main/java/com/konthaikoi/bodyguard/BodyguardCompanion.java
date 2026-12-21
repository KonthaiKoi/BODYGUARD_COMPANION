package com.konthaikoi.bodyguard;

import com.konthaikoi.bodyguard.registry.ModEntityTypes;
import com.konthaikoi.bodyguard.registry.ModItems;
import com.konthaikoi.bodyguard.registry.ModMenus;
import com.konthaikoi.bodyguard.registry.ModBlocks;
import com.konthaikoi.bodyguard.registry.ModBlockEntities;
import com.konthaikoi.bodyguard.network.CompanionNetwork;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(BodyguardCompanion.MOD_ID)
public final class BodyguardCompanion {
    public static final String MOD_ID = "bodyguard_companion";

    public BodyguardCompanion() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModEntityTypes.ENTITY_TYPES.register(modEventBus);
        ModBlocks.BLOCKS.register(modEventBus);
        ModBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        ModItems.TABS.register(modEventBus);
        ModMenus.MENUS.register(modEventBus);
        CompanionNetwork.register();
    }
}
