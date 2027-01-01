package com.toolkit.mineralindustry.block;

import com.mojang.serialization.MapCodec;
import com.toolkit.mineralindustry.MineralBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/** 掘进采矿机主控方块：水平 facing，右键开菜单，服务端 tick 驱动。 */
public class BorerCoreBlock extends HorizontalFacingBlock implements EntityBlock {
    /** 平移动画进行中：实体模型隐藏，由本方块实体 BER 画出整体滑动。 */
    public static final BooleanProperty MOVING = BooleanProperty.create("moving");

    public BorerCoreBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.defaultBlockState()
                .setValue(FACING, Direction.NORTH)
                .setValue(MOVING, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, MOVING);
    }

    @Override
    protected MapCodec<? extends HorizontalFacingBlock> codec() {
        return simpleCodec(BorerCoreBlock::new);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BorerCoreBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide()) {
            if (level.getBlockEntity(pos) instanceof BorerCoreBlockEntity be && player instanceof ServerPlayer serverPlayer) {
                serverPlayer.openMenu(be);
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level instanceof ServerLevel sl) {
            // 挖掉主控：整台 18 格一起拆掉，掉出 1 个「掘进采矿机」物品（创造不掉）
            BorerStructure.dismantle(sl, pos, pos, !player.isCreative());
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide() || type != MineralBlockEntities.BORER_CORE.get()) {
            return null;
        }
        return (BlockEntityTicker<T>) (BlockEntityTicker<BorerCoreBlockEntity>) BorerCoreBlockEntity::serverTick;
    }
}
