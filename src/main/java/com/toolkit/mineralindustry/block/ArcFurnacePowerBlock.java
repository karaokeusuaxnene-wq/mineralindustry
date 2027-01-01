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
 * 电力接口：供相邻（或同网络）电线接入为电弧炉供能；右键提示用电线连接电源口。
 * 该端口的方块实体实现 EnergyEndpointProxy，resolveEndpoint() 返回主控。
 */
public class ArcFurnacePowerBlock extends HorizontalFacingBlock implements EntityBlock {
    public ArcFurnacePowerBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends HorizontalFacingBlock> codec() {
        return simpleCodec(ArcFurnacePowerBlock::new);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ArcFurnacePartBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hit) {
        return this.useWithoutItem(state, level, pos, player, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel sl)) {
            return InteractionResult.PASS;
        }
        if (sl.getBlockEntity(pos) instanceof ArcFurnacePartBlockEntity part) {
            ArcFurnaceBlockEntity core = part.resolveCore();
            if (core == null) {
                player.displayClientMessage(Component.translatable("mineralindustry.message.arc.structure_invalid"), true);
                return InteractionResult.CONSUME;
            }
            Component energy = Component.translatable("mineralindustry.arc.tooltip.energy", core.getEnergy(), core.getMaxEnergyStored());
            Component hint = Component.translatable("mineralindustry.message.arc.power_hint");
            player.displayClientMessage(energy.copy().append("  ").append(hint), true);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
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
