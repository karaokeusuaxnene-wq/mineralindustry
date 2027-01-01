package com.toolkit.mineralindustry;

import com.toolkit.mineralindustry.menu.ArcFurnaceMenu;
import com.toolkit.mineralindustry.menu.BorerCoreMenu;
import com.toolkit.mineralindustry.menu.PressPowerMenu;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class MineralMenus {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, MineralIndustryMod.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<ArcFurnaceMenu>> ARC_FURNACE =
            MENUS.register("arc_furnace", () -> new MenuType<>(ArcFurnaceMenu::new, FeatureFlags.VANILLA_SET));
    public static final DeferredHolder<MenuType<?>, MenuType<PressPowerMenu>> PRESS_POWER =
            MENUS.register("press_power", () -> new MenuType<>(PressPowerMenu::new, FeatureFlags.VANILLA_SET));
    public static final DeferredHolder<MenuType<?>, MenuType<BorerCoreMenu>> BORER_CORE =
            MENUS.register("borer_core", () -> new MenuType<>(BorerCoreMenu::new, FeatureFlags.VANILLA_SET));

    private MineralMenus() {
    }
}
