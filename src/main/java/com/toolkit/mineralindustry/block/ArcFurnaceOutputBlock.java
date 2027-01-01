package com.toolkit.mineralindustry.block;

import com.mojang.serialization.MapCodec;
import com.toolkit.mineralindustry.MineralBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 出料口：手持空桶右键抽取主控最底层金属液 10000 mB 并换得对应金属液桶；非空桶/空手给出提示。
 * 自动排液（向相邻 FluidHolder 推送）由主控统一处理，本端口方块实体同时实现 FluidHolder 委托主控。
 */
public class ArcFurnaceOutputBlock extends HorizontalFacingBlock implements EntityBlock {
    public ArcFurnaceOutputBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends HorizontalFacingBlock> codec() {
        return simpleCodec(ArcFurnaceOutputBlock::new);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ArcFurnacePartBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel sl)) {
            return InteractionResult.PASS;
        }
        if (!(sl.getBlockEntity(pos) instanceof ArcFurnacePartBlockEntity part)) {
            return InteractionResult.PASS;
        }
        ArcFurnaceBlockEntity core = part.resolveCore();
        if (core == null) {
            player.displayClientMessage(Component.translatable("mineralindustry.message.arc.structure_invalid"), true);
            return InteractionResult.CONSUME;
        }
        if (stack.isEmpty() || !stack.is(Items.BUCKET)) {
            player.displayClientMessage(Component.translatable("mineralindustry.message.arc.need_bucket"), true);
            return InteractionResult.CONSUME;
        }
        FluidStack bottom = core.getBottomFluid();
        if (bottom.isEmpty() || bottom.getAmount() < 10000) {
            player.displayClientMessage(Component.translatable("mineralindustry.message.arc.output_empty"), true);
            return InteractionResult.CONSUME;
        }
        FluidStack drained = core.drain(0, 10000, false);
        if (drained.isEmpty() || drained.getAmount() < 10000) {
            // 理论上不会发生；回滚保护：把抽出的量放回底层
            if (!drained.isEmpty()) {
                core.addLayer(drained.getFluid(), drained.getAmount());
            }
            player.displayClientMessage(Component.translatable("mineralindustry.message.arc.output_empty"), true);
            return InteractionResult.CONSUME;
        }
        ItemStack bucket = ArcFurnaceBlockEntity.bucketFor(drained.getFluid());
        if (bucket.isEmpty()) {
            core.addLayer(drained.getFluid(), drained.getAmount());
            player.displayClientMessage(Component.translatable("mineralindustry.message.arc.output_empty"), true);
            return InteractionResult.CONSUME;
        }
        if (player.getAbilities().instabuild) {
            if (!player.getInventory().add(bucket.copy())) {
                player.drop(bucket.copy(), false);
            }
        } else if (stack.getCount() == 1) {
            player.setItemInHand(hand, bucket.copy());
        } else {
            stack.shrink(1);
            if (!player.getInventory().add(bucket.copy())) {
                player.drop(bucket.copy(), false);
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        player.displayClientMessage(Component.translatable("mineralindustry.message.arc.need_bucket"), true);
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        ArcFurnaceBlockEntity.notifyNearby(level, pos);
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        ArcFurnaceBlockEntity.notifyNearby(level, pos);
    }

    /** 保留旧 import 使用；占位。 */
    static Class<?> beType() {
        return MineralBlockEntities.ARC_FURNACE_PART.get().getClass();
    }
}
