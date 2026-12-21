package com.konthaikoi.bodyguard.registry;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.menu.CompanionMenu;
import com.konthaikoi.bodyguard.menu.CorpseMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModMenus {
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(ForgeRegistries.MENU_TYPES, BodyguardCompanion.MOD_ID);
    public static final RegistryObject<MenuType<CompanionMenu>> COMPANION =
            MENUS.register("companion", () -> IForgeMenuType.create(CompanionMenu::new));
    public static final RegistryObject<MenuType<CorpseMenu>> CORPSE =
            MENUS.register("corpse", () -> IForgeMenuType.create(CorpseMenu::new));
    private ModMenus() {}
}
