package com.konthaikoi.bodyguard.registry;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.item.HiringContractItem;
import com.konthaikoi.bodyguard.item.RecallWhistleItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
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
    public static final RegistryObject<Item> RECALL_WHISTLE = ITEMS.register("recall_whistle",
            () -> new RecallWhistleItem(new Item.Properties().stacksTo(1)));

    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, BodyguardCompanion.MOD_ID);
    public static final RegistryObject<CreativeModeTab> BODYGUARD_TAB = TABS.register("bodyguard",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.bodyguard_companion"))
                    .icon(() -> new ItemStack(HIRING_CONTRACT.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(HIRING_CONTRACT.get());
                        output.accept(BODYGUARD_REMAINS.get());
                        output.accept(RECALL_WHISTLE.get());
                    })
                    .build());

    private ModItems() {}
}
