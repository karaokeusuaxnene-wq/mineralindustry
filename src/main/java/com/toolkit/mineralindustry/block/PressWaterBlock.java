package com.toolkit.mineralindustry.block;

import javax.annotation.Nullable;

import com.mojang.serialization.MapCodec;
import com.toolkit.mineralindustry.MineralBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 冲压机储水槽：右键水桶 +10,000 mB 并还空桶；右键空桶取回水桶（不足 10,000 mB 不放行）。
 * 罐内只存水（40,000 mB）；拆块时按 10,000 mB/桶掉出水桶，余数丢失。
 */
public class PressWaterBlock extends HorizontalFacingBlock implements EntityBlock {
    public PressWaterBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends HorizontalFacingBlock> codec() {
        return simpleCodec(PressWaterBlock::new);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PressWaterBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide() || !(level.getBlockEntity(pos) instanceof PressWaterBlockEntity tank)) {
            return InteractionResult.PASS;
        }
        if (stack.is(Items.WATER_BUCKET)) {
            FluidStack offer = new FluidStack(Fluids.WATER, 10000);
            if (tank.fill(PressWaterBlockEntity.TANK, offer, true) == 10000) {
                tank.fill(PressWaterBlockEntity.TANK, offer, false);
                if (!player.getAbilities().instabuild) {
                    player.setItemInHand(hand, new ItemStack(Items.BUCKET));
                }
                level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1.0F, 1.0F);
                return InteractionResult.SUCCESS_SERVER;
            }
            return InteractionResult.FAIL;
        }
        if (stack.is(Items.BUCKET)) {
            FluidStack inTank = tank.getFluid(PressWaterBlockEntity.TANK);
            if (!inTank.isEmpty() && inTank.getAmount() >= 10000 && tank.consumeWater(10000) == 10000) {
                ItemStack filled = new ItemStack(Items.WATER_BUCKET);
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                    if (stack.isEmpty()) {
                        player.setItemInHand(hand, filled);
                    } else if (!player.getInventory().add(filled)) {
                        player.drop(filled, false);
                    }
                }
                level.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 1.0F, 1.0F);
                return InteractionResult.SUCCESS_SERVER;
            }
            return InteractionResult.FAIL;
        }
        return InteractionResult.PASS;
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, net.minecraft.world.level.block.Block block,
            @Nullable Orientation orientation, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, block, orientation, movedByPiston);
        PressPowerBlockEntity.invalidateAround(level, pos);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        PressPowerBlockEntity.invalidateAround(level, pos);
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos,
            boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        PressPowerBlockEntity.invalidateAround(level, pos);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof PressWaterBlockEntity tank) {
            // 拆带内容的水槽：按 10,000 mB/桶掉出水桶，余数丢失
            int buckets = tank.fluid.getAmount() / 10000;
            if (buckets > 0) {
                for (int i = 0; i < buckets; i++) {
                    Block.popResource(level, pos, new ItemStack(Items.WATER_BUCKET));
                }
                tank.fluid = FluidStack.EMPTY;
                tank.setChanged();
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
