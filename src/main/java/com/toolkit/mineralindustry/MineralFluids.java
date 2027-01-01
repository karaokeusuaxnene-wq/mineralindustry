package com.toolkit.mineralindustry;

import com.toolkit.mineralindustry.block.MoltenMetalBlock;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class MineralFluids {
    public static final DeferredRegister<FluidType> FLUID_TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, MineralIndustryMod.MODID);
    public static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, MineralIndustryMod.MODID);
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MineralIndustryMod.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MineralIndustryMod.MODID);

    public static final DeferredHolder<FluidType, FluidType> MOLTEN_IRON_TYPE = FLUID_TYPES.register("molten_iron", () -> new FluidType(FluidType.Properties.create()
            .descriptionId("fluid_type.mineralindustry.molten_iron").density(7800).viscosity(6000).temperature(1800).lightLevel(12)
            .canConvertToSource(false).canDrown(false).supportsBoating(false)));
    public static final DeferredHolder<FluidType, FluidType> MOLTEN_COPPER_TYPE = FLUID_TYPES.register("molten_copper", () -> new FluidType(FluidType.Properties.create()
            .descriptionId("fluid_type.mineralindustry.molten_copper").density(8000).viscosity(5000).temperature(1500).lightLevel(10)
            .canConvertToSource(false).canDrown(false).supportsBoating(false)));
    public static final DeferredHolder<FluidType, FluidType> MOLTEN_GOLD_TYPE = FLUID_TYPES.register("molten_gold", () -> new FluidType(FluidType.Properties.create()
            .descriptionId("fluid_type.mineralindustry.molten_gold").density(17000).viscosity(4000).temperature(1400).lightLevel(12)
            .canConvertToSource(false).canDrown(false).supportsBoating(false)));

    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> MOLTEN_IRON = FLUIDS.register("molten_iron", () -> new BaseFlowingFluid.Source(ironProps()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> MOLTEN_IRON_FLOWING = FLUIDS.register("molten_iron_flowing", () -> new BaseFlowingFluid.Flowing(ironProps()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> MOLTEN_COPPER = FLUIDS.register("molten_copper", () -> new BaseFlowingFluid.Source(copperProps()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> MOLTEN_COPPER_FLOWING = FLUIDS.register("molten_copper_flowing", () -> new BaseFlowingFluid.Flowing(copperProps()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> MOLTEN_GOLD = FLUIDS.register("molten_gold", () -> new BaseFlowingFluid.Source(goldProps()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> MOLTEN_GOLD_FLOWING = FLUIDS.register("molten_gold_flowing", () -> new BaseFlowingFluid.Flowing(goldProps()));

    public static final DeferredBlock<MoltenMetalBlock> MOLTEN_IRON_BLOCK = BLOCKS.registerBlock("molten_iron", props -> new MoltenMetalBlock(MOLTEN_IRON.get(), props),
            props -> fluidBlock(props, MapColor.COLOR_RED));
    public static final DeferredBlock<MoltenMetalBlock> MOLTEN_COPPER_BLOCK = BLOCKS.registerBlock("molten_copper", props -> new MoltenMetalBlock(MOLTEN_COPPER.get(), props),
            props -> fluidBlock(props, MapColor.COLOR_ORANGE));
    public static final DeferredBlock<MoltenMetalBlock> MOLTEN_GOLD_BLOCK = BLOCKS.registerBlock("molten_gold", props -> new MoltenMetalBlock(MOLTEN_GOLD.get(), props),
            props -> fluidBlock(props, MapColor.GOLD));

    public static final DeferredItem<BucketItem> MOLTEN_IRON_BUCKET = bucket("molten_iron_bucket", MOLTEN_IRON);
    public static final DeferredItem<BucketItem> MOLTEN_COPPER_BUCKET = bucket("molten_copper_bucket", MOLTEN_COPPER);
    public static final DeferredItem<BucketItem> MOLTEN_GOLD_BUCKET = bucket("molten_gold_bucket", MOLTEN_GOLD);

    private static DeferredItem<BucketItem> bucket(String name, DeferredHolder<Fluid, BaseFlowingFluid.Source> fluid) {
        return ITEMS.registerItem(name, props -> new BucketItem(fluid.get(), props), props -> props.craftRemainder(Items.BUCKET).stacksTo(1));
    }

    private static BlockBehaviour.Properties fluidBlock(BlockBehaviour.Properties props, MapColor color) {
        return props.mapColor(color).replaceable().noCollision().strength(100.0F).pushReaction(PushReaction.DESTROY).noLootTable().liquid().sound(SoundType.EMPTY);
    }

    private static BaseFlowingFluid.Properties ironProps() {
        return new BaseFlowingFluid.Properties(MOLTEN_IRON_TYPE, MOLTEN_IRON, MOLTEN_IRON_FLOWING)
                .bucket(MOLTEN_IRON_BUCKET).block(MOLTEN_IRON_BLOCK).slopeFindDistance(2).levelDecreasePerBlock(4).explosionResistance(100.0F).tickRate(20);
    }

    private static BaseFlowingFluid.Properties copperProps() {
        return new BaseFlowingFluid.Properties(MOLTEN_COPPER_TYPE, MOLTEN_COPPER, MOLTEN_COPPER_FLOWING)
                .bucket(MOLTEN_COPPER_BUCKET).block(MOLTEN_COPPER_BLOCK).slopeFindDistance(2).levelDecreasePerBlock(4).explosionResistance(100.0F).tickRate(20);
    }

    private static BaseFlowingFluid.Properties goldProps() {
        return new BaseFlowingFluid.Properties(MOLTEN_GOLD_TYPE, MOLTEN_GOLD, MOLTEN_GOLD_FLOWING)
                .bucket(MOLTEN_GOLD_BUCKET).block(MOLTEN_GOLD_BLOCK).slopeFindDistance(2).levelDecreasePerBlock(4).explosionResistance(100.0F).tickRate(20);
    }

    private MineralFluids() {
    }
}
