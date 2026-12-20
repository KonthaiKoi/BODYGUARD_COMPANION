package com.konthaikoi.bodyguard.registry;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.item.HiringContractItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, BodyguardCompanion.MOD_ID);

    public static final RegistryObject<Item> HIRING_CONTRACT = ITEMS.register("hiring_contract",
            () -> new HiringContractItem(new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> BODYGUARD_REMAINS = ITEMS.register("bodyguard_remains",
            () -> new Item(new Item.Properties().stacksTo(1)));

    private ModItems() {}
}
