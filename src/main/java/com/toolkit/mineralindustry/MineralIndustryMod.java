package com.toolkit.mineralindustry;

import com.mojang.logging.LogUtils;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(MineralIndustryMod.MODID)
public class MineralIndustryMod {
    public static final String MODID = "mineralindustry";
    public static final Logger LOGGER = LogUtils.getLogger();

    public MineralIndustryMod(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.COMMON, MineralConfig.SPEC);
        MineralBlocks.BLOCKS.register(modEventBus);
        MineralFluids.FLUID_TYPES.register(modEventBus);
        MineralFluids.FLUIDS.register(modEventBus);
        MineralFluids.BLOCKS.register(modEventBus);
        MineralFluids.ITEMS.register(modEventBus);
        MineralItems.ITEMS.register(modEventBus);
        MineralBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        MineralMenus.MENUS.register(modEventBus);
        MineralRecipes.TYPES.register(modEventBus);
        MineralRecipes.SERIALIZERS.register(modEventBus);
        MineralFeatures.FEATURES.register(modEventBus);
        MineralTabs.TABS.register(modEventBus);

        String selftest = System.getProperty("mineralindustry.selftest");
        if ("1".equals(selftest) || "true".equalsIgnoreCase(selftest)) {
            NeoForge.EVENT_BUS.register(MineralSelfTest.class);
            LOGGER.info("[mineralindustry] selftest enabled");
        }
    }
}
