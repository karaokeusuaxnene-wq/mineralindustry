package com.toolkit.mineralindustry;

import com.toolkit.mineralindustry.block.ArcFurnaceArcBlock;
import com.toolkit.mineralindustry.block.ArcFurnaceInputBlock;
import com.toolkit.mineralindustry.block.ArcFurnaceOutputBlock;
import com.toolkit.mineralindustry.block.ArcFurnacePowerBlock;
import com.toolkit.mineralindustry.block.BorerCasingBlock;
import com.toolkit.mineralindustry.block.BorerCoreBlock;
import com.toolkit.mineralindustry.block.HotPipeBlock;
import com.toolkit.mineralindustry.block.PressLaunderBlock;
import com.toolkit.mineralindustry.block.PressMoldBlock;
import com.toolkit.mineralindustry.block.PressPowerBlock;
import com.toolkit.mineralindustry.block.PressWaterBlock;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class MineralBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MineralIndustryMod.MODID);

    // ---------------- 17 矿脉方块 ----------------
    public static final DeferredBlock<Block> IRON_ORE_POOR = ore("iron_ore_poor", 3.0F);
    public static final DeferredBlock<Block> IRON_ORE_LIMONITE = ore("iron_ore_limonite", 3.0F);
    public static final DeferredBlock<Block> IRON_ORE_HEMATITE = ore("iron_ore_hematite", 4.5F);
    public static final DeferredBlock<Block> IRON_ORE_MAGNETITE = ore("iron_ore_magnetite", 4.5F);
    public static final DeferredBlock<Block> COPPER_ORE_MALACHITE = ore("copper_ore_malachite", 3.0F);
    public static final DeferredBlock<Block> COPPER_ORE_CHALCOPYRITE = ore("copper_ore_chalcopyrite", 3.0F);
    public static final DeferredBlock<Block> COPPER_ORE_CHALCOCITE = ore("copper_ore_chalcocite", 4.5F);
    public static final DeferredBlock<Block> COPPER_ORE_CUPRITE = ore("copper_ore_cuprite", 4.5F);
    public static final DeferredBlock<Block> GOLD_ORE_PLACER = ore("gold_ore_placer", 4.5F);
    public static final DeferredBlock<Block> GOLD_ORE_ELECTRUM = ore("gold_ore_electrum", 4.5F);
    public static final DeferredBlock<Block> GOLD_ORE_CALAVERITE = ore("gold_ore_calaverite", 4.5F);
    public static final DeferredBlock<Block> GOLD_ORE_NATIVE = ore("gold_ore_native", 4.5F);
    public static final DeferredBlock<Block> COAL_ORE_LIGNITE = ore("coal_ore_lignite", 3.0F);
    public static final DeferredBlock<Block> COAL_ORE_BITUMINOUS = ore("coal_ore_bituminous", 3.0F);
    public static final DeferredBlock<Block> COAL_ORE_ANTHRACITE = ore("coal_ore_anthracite", 4.5F);
    public static final DeferredBlock<Block> COAL_ORE_COKING = ore("coal_ore_coking", 4.5F);
    public static final DeferredBlock<Block> PYRITE_ORE = ore("pyrite_ore", 3.0F);

    // ---------------- 电弧冶炼炉 6 ----------------
    public static final DeferredBlock<Block> ARC_FURNACE_BASE = BLOCKS.registerBlock("arc_furnace_base",
            Block::new, props -> machine(props.sound(SoundType.METAL)));
    public static final DeferredBlock<Block> ARC_FURNACE_WALL = BLOCKS.registerBlock("arc_furnace_wall",
            Block::new, props -> machine(props.sound(SoundType.GLASS)).noOcclusion());
    public static final DeferredBlock<ArcFurnaceArcBlock> ARC_FURNACE_ARC = BLOCKS.registerBlock("arc_furnace_arc",
            ArcFurnaceArcBlock::new, props -> machine(props.sound(SoundType.METAL)));
    public static final DeferredBlock<ArcFurnaceInputBlock> ARC_FURNACE_INPUT = BLOCKS.registerBlock("arc_furnace_input",
            ArcFurnaceInputBlock::new, props -> machine(props.sound(SoundType.METAL)));
    public static final DeferredBlock<ArcFurnaceOutputBlock> ARC_FURNACE_OUTPUT = BLOCKS.registerBlock("arc_furnace_output",
            ArcFurnaceOutputBlock::new, props -> machine(props.sound(SoundType.METAL)));
    public static final DeferredBlock<ArcFurnacePowerBlock> ARC_FURNACE_POWER = BLOCKS.registerBlock("arc_furnace_power",
            ArcFurnacePowerBlock::new, props -> machine(props.sound(SoundType.METAL)));

    // ---------------- 冲压机 5 ----------------
    public static final DeferredBlock<Block> PRESS_CASING = BLOCKS.registerBlock("press_casing",
            Block::new, props -> machine(props.sound(SoundType.METAL)));
    public static final DeferredBlock<PressPowerBlock> PRESS_POWER = BLOCKS.registerBlock("press_power",
            PressPowerBlock::new, props -> machine(props.sound(SoundType.METAL)));
    public static final DeferredBlock<PressLaunderBlock> PRESS_LAUNDER = BLOCKS.registerBlock("press_launder",
            PressLaunderBlock::new, props -> machine(props.sound(SoundType.METAL)));
    public static final DeferredBlock<PressWaterBlock> PRESS_WATER = BLOCKS.registerBlock("press_water",
            PressWaterBlock::new, props -> machine(props.sound(SoundType.METAL)));
    public static final DeferredBlock<PressMoldBlock> PRESS_MOLD = BLOCKS.registerBlock("press_mold",
            PressMoldBlock::new, props -> machine(props.sound(SoundType.METAL)));

    // ---------------- 高温管道 1 ----------------
    public static final DeferredBlock<HotPipeBlock> HOT_PIPE = BLOCKS.registerBlock("hot_pipe",
            HotPipeBlock::new, props -> machine(props.sound(SoundType.METAL)).noOcclusion());

    // ---------------- 掘进采矿机 3 ----------------
    // noOcclusion 必须加：模型不是完整立方体（四角切角、正面钻头外凸），
    // 不加的话相邻方块朝机器的那一面会被剔除，从切角/缺口看过去就是透视（直接看到方块内部/背后）。
    public static final DeferredBlock<BorerCasingBlock> BORER_CASING = BLOCKS.registerBlock("borer_casing",
            BorerCasingBlock::new, props -> machine(props.sound(SoundType.METAL)).noOcclusion().noLootTable());
    public static final DeferredBlock<BorerCoreBlock> BORER_CORE = BLOCKS.registerBlock("borer_core",
            BorerCoreBlock::new, props -> machine(props.sound(SoundType.METAL)).noOcclusion().noLootTable());
    public static final DeferredBlock<Block> ROADBED = BLOCKS.registerBlock("roadbed",
            Block::new, props -> props.mapColor(MapColor.STONE).instrument(NoteBlockInstrument.BASEDRUM).strength(1.5F, 1.5F)
                    .requiresCorrectToolForDrops().sound(SoundType.STONE));

    private static DeferredBlock<Block> ore(String name, float hardness) {
        return BLOCKS.registerBlock(name, Block::new, props -> props.mapColor(MapColor.STONE).instrument(NoteBlockInstrument.BASEDRUM)
                .strength(hardness, 3.0F).requiresCorrectToolForDrops().sound(SoundType.STONE));
    }

    private static BlockBehaviour.Properties machine(BlockBehaviour.Properties props) {
        return props.mapColor(MapColor.METAL).strength(3.5F, 3.5F).requiresCorrectToolForDrops();
    }

    private MineralBlocks() {
    }
}
