package com.toolkit.mineralindustry.block;

import com.toolkit.mineralindustry.MineralBlocks;
import com.toolkit.mineralindustry.MineralItems;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * 掘进采矿机整机（3 宽 × 3 高 × 2 深 = 18 格）的单物品放置 / 有效性校验 / 任意格拆除。
 *
 * <p>与 industry 的 {@code MachineStructures}（精密制造台 / 数字采矿机）同一套「单个物品 = 一整台大机器」规则：</p>
 * <ul>
 *   <li>锚点 {@code base} = 后层底部正中（整机最下面一层的中心格，也就是放在地面/铁轨上的那一格）；
 *       核心 {@code C = base.above()}（后层中心）。</li>
 *   <li>水平朝向 {@code facing}：整机往 {@code facing} 方向前进；
 *       后层 = {@code base + r*i + up*h}（i∈{-1,0,1}, h∈{0,1,2}，中心为 borer_core）；
 *       前层 = {@code base + facing + r*i + up*h}（9 格外壳），{@code r = facing.getClockWise()}。</li>
 *   <li>放置：右键地面一次性摆出 18 格，18 格必须全为可替换方块。</li>
 *   <li>拆除：挖任意一格（核心或外壳）→ 整机 18 格一起消失，在挖掉的那一格掉出 1 个
 *       {@code mineralindustry:borer_core} 物品（创造模式不掉），4 个消耗品槽 + 27 格产物仓的东西全部掉落。</li>
 *   <li>交互：右键任意一格都打开主控界面（核心在后层中心，正面 3×3 全是外壳，必须支持从外壳打开）。</li>
 * </ul>
 */
public final class BorerStructure {
    /** 整机宽（侧向）3 格、高 3 格、纵深 2 格。 */
    public static final int WIDTH = 3;
    public static final int HEIGHT = 3;
    public static final int DEPTH = 2;

    private BorerStructure() {
    }

    /** 后层底部正中（接地格）。 */
    public static BlockPos baseOfCore(BlockPos corePos) {
        return corePos.below();
    }

    /** 从锚点 base 取相对格：forward 0=后层/1=前层，side -1..1（沿 facing.getClockWise() 为正），height 0..2。 */
    public static BlockPos cell(BlockPos base, Direction facing, int forward, int side, int height) {
        Direction right = facing.getClockWise();
        return base.offset(
                facing.getStepX() * forward + right.getStepX() * side,
                height,
                facing.getStepZ() * forward + right.getStepZ() * side);
    }

    /** 该格是否为后层中心的核心位（forward=0, side=0, height=1）。 */
    public static boolean isCoreCell(int forward, int side, int height) {
        return forward == 0 && side == 0 && height == 1;
    }

    /**
     * 格子对应的美术拼装 part 编号（0..16）。核心位返回 -1。
     *
     * <p>美术约定（facing=north 局部坐标）：w=0 前层（钻头面，z 0..16）= 本类 forward=1；
     * w=1 后层（含核心，z 16..32）= forward=0。行列：r = 2-height（0 顶排..2 底排），
     * c = side+1（0 西/正视右..2 东/正视左，与模型 x 由西到东一致）。</p>
     * <ul>
     *   <li>前层：part = r*3 + c → 0..8</li>
     *   <li>后层：idx = r*3 + c；idx=4 是核心位（跳过），其余 part = 9 + idx - (idx>4 ? 1 : 0) → 9..16</li>
     * </ul>
     */
    public static int partFor(int forward, int side, int height) {
        int r = 2 - height;
        int c = side + 1;
        int idx = r * 3 + c;
        if (forward == 1) {
            return idx; // 前层 w=0：0..8
        }
        if (idx == 4) {
            return -1; // 后层中心：核心
        }
        return 9 + idx - (idx > 4 ? 1 : 0); // 后层 w=1：9..16
    }

    /** 生成带 facing + part 的外壳状态（moving=false，正常显示）。 */
    public static BlockState casingState(Direction facing, int forward, int side, int height) {
        return casingState(facing, forward, side, height, false);
    }

    /** 生成带 facing + part + moving 的外壳状态；moving=true 时模型隐藏，由核心 BER 画滑动整机。 */
    public static BlockState casingState(Direction facing, int forward, int side, int height, boolean moving) {
        int part = partFor(forward, side, height);
        if (part < 0) {
            throw new IllegalArgumentException("core cell has no casing part");
        }
        return MineralBlocks.BORER_CASING.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing)
                .setValue(BorerCasingBlock.PART, part)
                .setValue(BorerCasingBlock.MOVING, moving);
    }

    /** 核心方块状态（moving=true 时模型隐藏，由 BER 绘制）。 */
    public static BlockState coreState(Direction facing, boolean moving) {
        return MineralBlocks.BORER_CORE.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing)
                .setValue(BorerCoreBlock.MOVING, moving);
    }

    /**
     * 整机进入/退出平移动画视觉：把 18 格状态设置成 moving（核心 + 17 外壳），方块与 BE 保留。
     * 19 格 blockstate 的 moving=true 变体指向空模型，此时只有核心 BER 在画整机滑动。
     */
    public static void setMoving(ServerLevel level, BlockPos corePos, boolean moving) {
        BlockState cs = level.getBlockState(corePos);
        if (!(cs.getBlock() instanceof BorerCoreBlock)) {
            return;
        }
        Direction facing = cs.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockPos base = baseOfCore(corePos);
        for (int forward = 0; forward < DEPTH; forward++) {
            for (int side = -1; side <= 1; side++) {
                for (int height = 0; height < HEIGHT; height++) {
                    BlockPos p = cell(base, facing, forward, side, height);
                    BlockState st = level.getBlockState(p);
                    if (isCoreCell(forward, side, height)) {
                        if (p.equals(corePos) && st.getBlock() instanceof BorerCoreBlock) {
                            level.setBlock(p, coreState(facing, moving), 3);
                        }
                    } else if (st.getBlock() instanceof BorerCasingBlock) {
                        level.setBlock(p, casingState(facing, forward, side, height, moving), 3);
                    }
                }
            }
        }
    }

    private static boolean isBorerBlock(Block b) {
        return b instanceof BorerCoreBlock || b instanceof BorerCasingBlock;
    }

    /**
     * 从锚点一次性摆出整台掘进采矿机（18 格）。空间不足返回 false，且不修改世界。
     */
    public static boolean place(Level level, BlockPos base, Direction facing) {
        for (int forward = 0; forward < DEPTH; forward++) {
            for (int side = -1; side <= 1; side++) {
                for (int height = 0; height < HEIGHT; height++) {
                    BlockPos p = cell(base, facing, forward, side, height);
                    if (!level.isInWorldBounds(p) || !level.getBlockState(p).canBeReplaced()) {
                        return false;
                    }
                }
            }
        }
        for (int forward = 0; forward < DEPTH; forward++) {
            for (int side = -1; side <= 1; side++) {
                for (int height = 0; height < HEIGHT; height++) {
                    if (isCoreCell(forward, side, height)) {
                        continue;
                    }
                    level.setBlock(cell(base, facing, forward, side, height),
                            casingState(facing, forward, side, height), 3);
                }
            }
        }
        BlockPos corePos = base.above();
        level.setBlock(corePos, MineralBlocks.BORER_CORE.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing), 3);
        return true;
    }

    /** 核心在 corePos 时，18 格（方块 + 朝向）是否完全匹配。 */
    public static boolean isValid(ServerLevel level, BlockPos corePos) {
        BlockState cs = level.getBlockState(corePos);
        if (!(cs.getBlock() instanceof BorerCoreBlock)) {
            return false;
        }
        Direction facing = cs.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockPos base = baseOfCore(corePos);
        Block casingBlock = MineralBlocks.BORER_CASING.get();
        for (int forward = 0; forward < DEPTH; forward++) {
            for (int side = -1; side <= 1; side++) {
                for (int height = 0; height < HEIGHT; height++) {
                    BlockState s = level.getBlockState(cell(base, facing, forward, side, height));
                    if (forward == 0 && side == 0 && height == 1) {
                        if (!(s.getBlock() instanceof BorerCoreBlock)
                                || s.getValue(BlockStateProperties.HORIZONTAL_FACING) != facing) {
                            return false;
                        }
                    } else if (s.getBlock() != casingBlock
                            || s.getValue(BlockStateProperties.HORIZONTAL_FACING) != facing) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** 18 格所有外壳的 facing + part 是否都与整机坐标匹配（视觉拼装用）。 */
    public static boolean partsMatch(ServerLevel level, BlockPos corePos) {
        BlockState cs = level.getBlockState(corePos);
        if (!(cs.getBlock() instanceof BorerCoreBlock)) {
            return false;
        }
        Direction facing = cs.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockPos base = baseOfCore(corePos);
        for (int forward = 0; forward < DEPTH; forward++) {
            for (int side = -1; side <= 1; side++) {
                for (int height = 0; height < HEIGHT; height++) {
                    if (isCoreCell(forward, side, height)) {
                        continue;
                    }
                    BlockState st = level.getBlockState(cell(base, facing, forward, side, height));
                    if (!(st.getBlock() instanceof BorerCasingBlock)
                            || st.getValue(BlockStateProperties.HORIZONTAL_FACING) != facing
                            || st.getValue(BorerCasingBlock.PART) != partFor(forward, side, height)
                            || st.getValue(BorerCasingBlock.MOVING)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * 修正整机 18 格外壳的 facing/part（旧存档/旧版手动搭建/机器平移后都可能 part 过期）。
     * 仅在结构本身有效（方块与朝向正确）时调用；返回是否改动了世界。
     */
    public static boolean syncParts(ServerLevel level, BlockPos corePos) {
        BlockState cs = level.getBlockState(corePos);
        if (!(cs.getBlock() instanceof BorerCoreBlock)) {
            return false;
        }
        Direction facing = cs.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockPos base = baseOfCore(corePos);
        boolean changed = false;
        if (cs.getValue(BorerCoreBlock.MOVING)) {
            level.setBlock(corePos, cs.setValue(BorerCoreBlock.MOVING, false), 3);
            changed = true;
        }
        for (int forward = 0; forward < DEPTH; forward++) {
            for (int side = -1; side <= 1; side++) {
                for (int height = 0; height < HEIGHT; height++) {
                    if (isCoreCell(forward, side, height)) {
                        continue;
                    }
                    BlockPos p = cell(base, facing, forward, side, height);
                    BlockState st = level.getBlockState(p);
                    if (!(st.getBlock() instanceof BorerCasingBlock)) {
                        continue;
                    }
                    int part = partFor(forward, side, height);
                    if (st.getValue(BlockStateProperties.HORIZONTAL_FACING) != facing
                            || st.getValue(BorerCasingBlock.PART) != part
                            || st.getValue(BorerCasingBlock.MOVING)) {
                        level.setBlock(p, casingState(facing, forward, side, height, false), 3);
                        changed = true;
                    }
                }
            }
        }
        return changed;
    }

    /**
     * 从结构中的任意一格（核心或外壳）反查所属核心坐标。
     * 外壳不存核心坐标：按该外壳的 facing 枚举 18 个可能偏移，找到同朝向的主控；
     * {@code requireValid=true} 时还要求 18 格完整。
     */
    public static BlockPos findCore(ServerLevel level, BlockPos partPos, boolean requireValid) {
        BlockState partState = level.getBlockState(partPos);
        if (partState.getBlock() instanceof BorerCoreBlock) {
            if (requireValid && !isValid(level, partPos)) {
                return null;
            }
            return partPos;
        }
        if (!(partState.getBlock() instanceof BorerCasingBlock)
                || !partState.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            return null;
        }
        Direction facing = partState.getValue(BlockStateProperties.HORIZONTAL_FACING);
        Direction right = facing.getClockWise();
        for (int forward = 0; forward < DEPTH; forward++) {
            for (int side = -1; side <= 1; side++) {
                for (int height = 0; height < HEIGHT; height++) {
                    // partPos = base + f*forward + r*side + up*height  →  base = partPos - ...
                    BlockPos base = partPos.offset(
                            -facing.getStepX() * forward - right.getStepX() * side,
                            -height,
                            -facing.getStepZ() * forward - right.getStepZ() * side);
                    BlockPos core = base.above();
                    BlockState cs = level.getBlockState(core);
                    if (cs.getBlock() instanceof BorerCoreBlock
                            && cs.getValue(BlockStateProperties.HORIZONTAL_FACING) == facing) {
                        if (!requireValid || isValid(level, core)) {
                            return core;
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * 拆除整台机器：内容物掉出、18 格全部变空气、按需在 dropPos 掉 1 个「掘进采矿机」物品。
     */
    public static void dismantle(ServerLevel level, BlockPos corePos, BlockPos dropPos, boolean dropItem) {
        if (!(level.getBlockState(corePos).getBlock() instanceof BorerCoreBlock)) {
            return;
        }
        BlockState coreState = level.getBlockState(corePos);
        Direction facing = coreState.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockPos base = baseOfCore(corePos);

        if (level.getBlockEntity(corePos) instanceof BorerCoreBlockEntity be) {
            Containers.dropContents(level, corePos, be);
            be.clearContent();
            // 防止随后移除主控时 preRemoveSideEffects 再掉一次内容物
            be.suppressRemovalDrops();
        }
        for (int forward = 0; forward < DEPTH; forward++) {
            for (int side = -1; side <= 1; side++) {
                for (int height = 0; height < HEIGHT; height++) {
                    BlockPos p = cell(base, facing, forward, side, height);
                    if (isBorerBlock(level.getBlockState(p).getBlock())) {
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
        }
        if (dropItem) {
            Block.popResource(level, dropPos, new ItemStack(MineralItems.BORER_CORE.get()));
        }
    }
}
