package com.toolkit.mineralindustry.block;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 掘进采矿机外壳（结构件，无物品、无掉落表）：
 *  - 右键任意一格外壳 → 打开所属主控的界面（核心在后层中心，正面 3×3 全是外壳，必须能从外壳开界面）；
 *  - 玩家挖掉任意一格外壳 → 整台 18 格一起消失，在被挖处掉出 1 个「掘进采矿机」物品（创造不掉）。
 *
 * <p>{@code part} 0..16 对应新美术的 17 个整机拼装模型（{@code models/block/borer_casing_0..16}）：
 * 前层（钻头面）9 格 = 0..8，后层除中心核心外的 8 格 = 9..16；由 {@link BorerStructure#partFor} 计算。</p>
 */
public class BorerCasingBlock extends HorizontalFacingBlock {
    /** 整机拼装后的部位编号（0..16，不含后层中心核心位）。 */
    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 16);
    /** 平移动画进行中：实体方块模型隐藏，由核心 BER 画出整体滑动。 */
    public static final BooleanProperty MOVING = BooleanProperty.create("moving");

    public BorerCasingBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.defaultBlockState()
                .setValue(FACING, Direction.NORTH)
                .setValue(PART, 0)
                .setValue(MOVING, false));
    }

    @Override
    protected MapCodec<? extends HorizontalFacingBlock> codec() {
        return simpleCodec(BorerCasingBlock::new);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, MOVING);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
            BlockPos core = BorerStructure.findCore(sl, pos, true);
            if (core != null && sl.getBlockEntity(core) instanceof BorerCoreBlockEntity be) {
                sp.openMenu(be);
                return InteractionResult.SUCCESS;
            }
        }
        return InteractionResult.PASS;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level instanceof ServerLevel sl) {
            BlockPos core = BorerStructure.findCore(sl, pos, false);
            if (core != null) {
                BorerStructure.dismantle(sl, core, pos, !player.isCreative());
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
