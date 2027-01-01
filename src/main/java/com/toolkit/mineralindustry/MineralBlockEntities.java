package com.toolkit.mineralindustry;

import com.toolkit.mineralindustry.block.ArcFurnaceBlockEntity;
import com.toolkit.mineralindustry.block.ArcFurnacePartBlockEntity;
import com.toolkit.mineralindustry.block.BorerCoreBlockEntity;
import com.toolkit.mineralindustry.block.HotPipeBlockEntity;
import com.toolkit.mineralindustry.block.PressLaunderBlockEntity;
import com.toolkit.mineralindustry.block.PressMoldBlockEntity;
import com.toolkit.mineralindustry.block.PressPowerBlockEntity;
import com.toolkit.mineralindustry.block.PressWaterBlockEntity;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class MineralBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MineralIndustryMod.MODID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ArcFurnaceBlockEntity>> ARC_FURNACE =
            BLOCK_ENTITIES.register("arc_furnace", () -> new BlockEntityType<>(ArcFurnaceBlockEntity::new,
                    MineralBlocks.ARC_FURNACE_ARC.get()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ArcFurnacePartBlockEntity>> ARC_FURNACE_PART =
            BLOCK_ENTITIES.register("arc_furnace_part", () -> new BlockEntityType<>(ArcFurnacePartBlockEntity::new,
                    MineralBlocks.ARC_FURNACE_INPUT.get(), MineralBlocks.ARC_FURNACE_OUTPUT.get(), MineralBlocks.ARC_FURNACE_POWER.get()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PressPowerBlockEntity>> PRESS_POWER =
            BLOCK_ENTITIES.register("press_power", () -> new BlockEntityType<>(PressPowerBlockEntity::new,
                    MineralBlocks.PRESS_POWER.get()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PressLaunderBlockEntity>> PRESS_LAUNDER =
            BLOCK_ENTITIES.register("press_launder", () -> new BlockEntityType<>(PressLaunderBlockEntity::new,
                    MineralBlocks.PRESS_LAUNDER.get()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PressWaterBlockEntity>> PRESS_WATER =
            BLOCK_ENTITIES.register("press_water", () -> new BlockEntityType<>(PressWaterBlockEntity::new,
                    MineralBlocks.PRESS_WATER.get()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PressMoldBlockEntity>> PRESS_MOLD =
            BLOCK_ENTITIES.register("press_mold", () -> new BlockEntityType<>(PressMoldBlockEntity::new,
                    MineralBlocks.PRESS_MOLD.get()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HotPipeBlockEntity>> HOT_PIPE =
            BLOCK_ENTITIES.register("hot_pipe", () -> new BlockEntityType<>(HotPipeBlockEntity::new,
                    MineralBlocks.HOT_PIPE.get()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BorerCoreBlockEntity>> BORER_CORE =
            BLOCK_ENTITIES.register("borer_core", () -> new BlockEntityType<>(BorerCoreBlockEntity::new,
                    MineralBlocks.BORER_CORE.get()));

    private MineralBlockEntities() {
    }
}
