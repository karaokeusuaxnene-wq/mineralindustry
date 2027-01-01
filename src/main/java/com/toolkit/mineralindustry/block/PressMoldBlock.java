package com.toolkit.mineralindustry.block;

import javax.annotation.Nullable;

import com.mojang.serialization.MapCodec;
import com.toolkit.mineralindustry.MineralBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 冲压机模板槽：只收 5 种模具（mold_ingot/block/plate/rod/gear）。
 * 右键手持模具：空槽则放入 1 个；同种则再叠 1 个；异种则交换（旧模具还给玩家）。
 * 空手右键：取出全部模具。被拆时掉出模具。
 */
public class PressMoldBlock extends HorizontalFacingBlock implements EntityBlock {
    public PressMoldBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends HorizontalFacingBlock> codec() {
        return simpleCodec(PressMoldBlock::new);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PressMoldBlockEntity(pos, state);
    }

    private static void giveToPlayer(Player player, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide() || !(level.getBlockEntity(pos) instanceof PressMoldBlockEntity mold)) {
            return InteractionResult.PASS;
        }
        if (!PressMoldBlockEntity.isMoldItem(stack)) {
            return InteractionResult.PASS;
        }
        ItemStack in = mold.getItem(PressMoldBlockEntity.SLOT_MOLD);
        if (in.isEmpty()) {
            // 装
            mold.setItem(PressMoldBlockEntity.SLOT_MOLD, stack.copyWithCount(1));
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }
            level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.8F, 1.0F);
            return InteractionResult.SUCCESS_SERVER;
        }
        if (in.getItem() == stack.getItem() && in.getCount() < mold.getMaxStackSize()) {
            // 同种叠放
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
                in.grow(1);
                mold.setChanged();
            }
            level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.8F, 1.1F);
            return InteractionResult.SUCCESS_SERVER;
        }
        // 换：旧模具还给玩家，手里换 1 个新模具
        ItemStack old = mold.removeItemNoUpdate(PressMoldBlockEntity.SLOT_MOLD);
        mold.setItem(PressMoldBlockEntity.SLOT_MOLD, stack.copyWithCount(1));
        if (!player.getAbilities().instabuild) {
            stack.shrink(1);
        }
        giveToPlayer(player, old);
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.8F, 1.0F);
        return InteractionResult.SUCCESS_SERVER;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(level.getBlockEntity(pos) instanceof PressMoldBlockEntity mold)) {
            return InteractionResult.PASS;
        }
        ItemStack out = mold.removeItemNoUpdate(PressMoldBlockEntity.SLOT_MOLD);
        if (out.isEmpty()) {
            return InteractionResult.PASS;
        }
        giveToPlayer(player, out);
        mold.setChanged();
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.8F, 1.0F);
        return InteractionResult.SUCCESS_SERVER;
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
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof PressMoldBlockEntity mold) {
            Containers.dropContents(level, pos, mold);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
