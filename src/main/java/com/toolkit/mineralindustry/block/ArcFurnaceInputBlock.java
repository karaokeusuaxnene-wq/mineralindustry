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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 加料口：手持可熔炼物品右键，把整组物品塞入主控的 9 格熔炼队列（按配方消耗，队列已满则拒绝）。
 */
public class ArcFurnaceInputBlock extends HorizontalFacingBlock implements EntityBlock {
    public ArcFurnaceInputBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends HorizontalFacingBlock> codec() {
        return simpleCodec(ArcFurnaceInputBlock::new);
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
        // 主手优先，其次副手
        ItemStack target = stack;
        if (target.isEmpty() || !core.isSmeltable(sl, target)) {
            ItemStack off = player.getItemInHand(hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
            if (!off.isEmpty() && core.isSmeltable(sl, off)) {
                target = off;
            }
        }
        if (target.isEmpty()) {
            player.displayClientMessage(Component.translatable("mineralindustry.message.arc.not_smeltable"), true);
            return InteractionResult.CONSUME;
        }
        if (!core.isSmeltable(sl, target)) {
            player.displayClientMessage(Component.translatable("mineralindustry.message.arc.not_smeltable"), true);
            return InteractionResult.CONSUME;
        }
        int inserted = core.insertQueue(sl, target);
        if (inserted > 0) {
            player.displayClientMessage(Component.translatable("mineralindustry.message.arc.queued"), true);
        } else {
            player.displayClientMessage(Component.translatable("mineralindustry.message.arc.queue_full"), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        player.displayClientMessage(Component.translatable("mineralindustry.message.arc.not_smeltable"), true);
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
