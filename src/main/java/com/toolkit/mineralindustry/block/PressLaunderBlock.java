package com.toolkit.mineralindustry.block;

import javax.annotation.Nullable;

import com.mojang.serialization.MapCodec;
import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralFluids;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 冲压机导流槽（唯一进液口）：有液时 lit=true 并发光。
 * 右键熔融金属桶 → +10000 mB 并还空桶；右键空桶 → 取 10000 mB 熔融金属（不足 10,000 不放行）。
 * 被拆时按 10,000 mB/桶尽量掉出对应熔融金属桶（余数丢失）。
 */
public class PressLaunderBlock extends Block implements EntityBlock {
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    public PressLaunderBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(LIT, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return simpleCodec(PressLaunderBlock::new);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PressLaunderBlockEntity(pos, state);
    }

    @Override
    public boolean hasDynamicLightEmission(BlockState state) {
        return true;
    }

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(LIT) ? 7 : 0;
    }

    public static Item moltenBucketFor(Fluid fluid) {
        if (fluid == MineralFluids.MOLTEN_IRON.get()) {
            return MineralFluids.MOLTEN_IRON_BUCKET.get();
        }
        if (fluid == MineralFluids.MOLTEN_COPPER.get()) {
            return MineralFluids.MOLTEN_COPPER_BUCKET.get();
        }
        if (fluid == MineralFluids.MOLTEN_GOLD.get()) {
            return MineralFluids.MOLTEN_GOLD_BUCKET.get();
        }
        return Items.AIR;
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide() || !(level.getBlockEntity(pos) instanceof PressLaunderBlockEntity launder)) {
            return InteractionResult.PASS;
        }
        // 熔融金属桶 → 倒入
        if (stack.getItem() instanceof BucketItem bucket && PressLaunderBlockEntity.isMoltenMetal(bucket.content)) {
            FluidStack offer = new FluidStack(bucket.content, 10000);
            if (launder.fill(PressLaunderBlockEntity.TANK, offer, true) == 10000) {
                launder.fill(PressLaunderBlockEntity.TANK, offer, false);
                if (!player.getAbilities().instabuild) {
                    player.setItemInHand(hand, new ItemStack(Items.BUCKET));
                }
                level.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1.0F, 1.0F);
                return InteractionResult.SUCCESS_SERVER;
            }
            return InteractionResult.FAIL;
        }
        // 空桶 → 舀出 10000 mB
        if (stack.is(Items.BUCKET)) {
            FluidStack inTank = launder.getFluid(PressLaunderBlockEntity.TANK);
            if (!inTank.isEmpty() && inTank.getAmount() >= 10000) {
                Item bucketItem = moltenBucketFor(inTank.getFluid());
                if (bucketItem != Items.AIR && launder.consumeMolten(10000) == 10000) {
                    ItemStack filled = new ItemStack(bucketItem);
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
            }
            return InteractionResult.FAIL;
        }
        return InteractionResult.PASS;
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, @Nullable Orientation orientation,
            boolean movedByPiston) {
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
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof PressLaunderBlockEntity launder) {
            // 按 10,000 mB/桶尽量掉出对应熔融金属桶，余数丢失
            Fluid fluid = launder.fluid.getFluid();
            Item bucket = moltenBucketFor(fluid);
            int buckets = launder.fluid.getAmount() / 10000;
            if (bucket != Items.AIR && buckets > 0) {
                for (int i = 0; i < buckets; i++) {
                    Block.popResource(level, pos, new ItemStack(bucket));
                }
                launder.fluid = FluidStack.EMPTY;
                launder.setChanged();
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
