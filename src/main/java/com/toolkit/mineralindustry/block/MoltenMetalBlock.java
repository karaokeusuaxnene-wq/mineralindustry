package com.toolkit.mineralindustry.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;

/** 熔融金属液体方块：接触者着火。 */
public class MoltenMetalBlock extends LiquidBlock {
    public MoltenMetalBlock(FlowingFluid fluid, Properties properties) {
        super(fluid, properties);
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity, InsideBlockEffectApplier applier, boolean isPrecise) {
        if (!level.isClientSide() && entity instanceof LivingEntity living && !living.fireImmune()) {
            living.igniteForSeconds(8.0F);
        }
        super.entityInside(state, level, pos, entity, applier, isPrecise);
    }
}
