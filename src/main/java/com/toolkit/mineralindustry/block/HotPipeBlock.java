package com.toolkit.mineralindustry.block;

import com.mojang.serialization.MapCodec;
import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralBlocks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.redstone.Orientation;

/**
 * 高温管道（hot_pipe）。
 *
 * <p>blockstate 只有 6 个连接布尔属性：north, east, south, west, up, down（顺序固定，全部默认 false）。
 * 相邻方块为同类管道、{@code arc_furnace_output}、{@code press_launder} 时对应面连上。
 * 不持久化任何 lit 属性：发光由方块实体里的临时计时器驱动（见
 * {@link #hasDynamicLightEmission(BlockState)} / {@link #getLightEmission(BlockState, BlockGetter, BlockPos)}）。</p>
 */
public class HotPipeBlock extends Block implements EntityBlock {
    public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    public static final BooleanProperty EAST = BlockStateProperties.EAST;
    public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    public static final BooleanProperty WEST = BlockStateProperties.WEST;
    public static final BooleanProperty UP = BlockStateProperties.UP;
    public static final BooleanProperty DOWN = BlockStateProperties.DOWN;

    public HotPipeBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState()
                .setValue(NORTH, false)
                .setValue(EAST, false)
                .setValue(SOUTH, false)
                .setValue(WEST, false)
                .setValue(UP, false)
                .setValue(DOWN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST, UP, DOWN);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return simpleCodec(HotPipeBlock::new);
    }

    public static BooleanProperty propertyFor(Direction direction) {
        return switch (direction) {
            case NORTH -> NORTH;
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case EAST -> EAST;
            case UP -> UP;
            case DOWN -> DOWN;
        };
    }

    /** 该相邻状态是否允许管道伸出连接臂：同类高温管道、电弧炉出料口、冲压机导流槽。 */
    public static boolean canConnectTo(BlockState neighborState) {
        if (neighborState == null) {
            return false;
        }
        Block block = neighborState.getBlock();
        return block instanceof HotPipeBlock
                || block == MineralBlocks.ARC_FURNACE_OUTPUT.get()
                || block == MineralBlocks.PRESS_LAUNDER.get();
    }

    /** 按周围方块重新计算六面连接状态（不查询世界，纯函数，供放置/更新复用）。 */
    public static BlockState withConnections(BlockState state, BlockGetter level, BlockPos pos) {
        BlockState result = state;
        for (Direction direction : Direction.values()) {
            result = result.setValue(propertyFor(direction), canConnectTo(level.getBlockState(pos.relative(direction))));
        }
        return result;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return withConnections(this.defaultBlockState(), context.getLevel(), context.getClickedPos());
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
            Direction direction, BlockPos neighborPos, BlockState neighborState, RandomSource random) {
        return state.setValue(propertyFor(direction), canConnectTo(neighborState));
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
            Orientation orientation, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, orientation, movedByPiston);
        BlockState updated = withConnections(state, level, pos);
        if (updated != state) {
            level.setBlock(pos, updated, Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HotPipeBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide() || type != MineralBlockEntities.HOT_PIPE.get()) {
            return null;
        }
        return (lvl, pos, st, be) -> {
            if (be instanceof HotPipeBlockEntity pipe) {
                HotPipeBlockEntity.serverTick(lvl, pos, st, pipe);
            }
        };
    }

    // ------------------------------------------------------------------
    // 动态发光（NeoForge 1.21.11：Block 实现 IBlockExtension）
    // 1.21.11 原版把光照值烘焙进 BlockState（Properties.lightLevel），
    // 无法按位置变化；NeoForge 的 IBlockExtension 允许按 BE 状态返回动态光照，
    // BlockLightEngine 会调用 BlockState#getLightEmission(BlockGetter, BlockPos) → Block#getLightEmission。
    // 光照由服务端光照引擎计算并同步给客户端，因此不需要额外同步 lit。
    // ------------------------------------------------------------------

    @Override
    public boolean hasDynamicLightEmission(BlockState state) {
        return true;
    }

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        if (level == null || pos == null) {
            return 0;
        }
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof HotPipeBlockEntity pipe && pipe.isLit()) {
            return HotPipeBlockEntity.LIGHT_LEVEL;
        }
        return 0;
    }
}
