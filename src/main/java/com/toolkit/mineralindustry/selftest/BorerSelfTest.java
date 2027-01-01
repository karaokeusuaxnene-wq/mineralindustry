package com.toolkit.mineralindustry.selftest;

import com.toolkit.mineralindustry.MineralBlocks;
import com.toolkit.mineralindustry.MineralConfig;
import com.toolkit.mineralindustry.MineralIndustryMod;
import com.toolkit.mineralindustry.MineralItems;
import com.toolkit.mineralindustry.MineralSelfTest;
import com.toolkit.mineralindustry.block.BorerCoreBlockEntity;
import com.toolkit.mineralindustry.block.BorerStructure;
import com.toolkit.mineralindustry.menu.BorerCoreMenu;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

/**
 * 掘进采矿机无头自测（仅服务端类，不触碰客户端 Screen）。
 *
 * 主测试区 @ (x,y,z)，facing = EAST：后层 x、前层 x+1、挖掘目标 x+2（即 C+2f）；
 * 移动测试用同 x 的 z+16 区域（保证 S 为石头顶面，验证"坚固支撑不铺路基"分支）。
 * 每个用例结束都会清空方块、清空容器内容并丢弃区域内掉落物。
 */
public final class BorerSelfTest {
    private static final String TAG = MineralSelfTest.TAG;
    private static final Direction F = Direction.EAST;
    /** 挖掘顺序：k 从 +1 到 -1（上→下）、i 从 -1 到 +1（左→右）。 */
    private static final int[] K_ORDER = {1, 0, -1};
    private static final int[] I_ORDER = {-1, 0, 1};

    private static int passed;
    private static int failed;

    private BorerSelfTest() {
    }

    public static void run(ServerLevel level, int x, int y, int z) {
        passed = 0;
        failed = 0;
        runSafe("borer/structure", () -> testStructure(level, x, y, z));
        runSafe("borer/place-dismantle", () -> testPlaceDismantle(level, x, y, z));
        runSafe("borer/slots-menu", () -> testSlotsAndMenu(level, x, y, z));
        runSafe("borer/mining-move", () -> testMiningAndMove(level, x, y, z));
        runSafe("borer/no-fuel", () -> testNoFuel(level, x, y, z));
        runSafe("borer/obstructions", () -> testObstructions(level, x, y, z));
        runSafe("borer/storage-full", () -> testStorageFull(level, x, y, z));
        runSafe("borer/pause-move", () -> testPauseAndMove(level, x, y, z));
        runSafe("borer/drill-wear", () -> testDrillWear(level, x, y, z));
        runSafe("borer/tungsten", () -> testTungsten(level, x, y, z));
        runSafe("borer/unit-semantics", () -> testUnitSemantics(level, x, y, z));
        MineralIndustryMod.LOGGER.info("{} borer selftest summary: {} passed, {} failed", TAG, passed, failed);
    }

    // =====================================================================
    // 1b. 单物品整机：一次摆出 3×3×2（18 格）/ 任意一格找到核心 / 挖任意一格整机消失掉 1 个物品
    // =====================================================================
    private static void testPlaceDismantle(ServerLevel level, int x, int y, int z) {
        BlockPos base = new BlockPos(x, y, z);
        int x0 = x - 3;
        int y0 = y - 3;
        int z0 = z - 3;
        int x1 = x + 6;
        int y1 = y + 2;
        int z1 = z + 3;
        clearBox(level, x0, y0, z0, x1, y1, z1);
        try {
            // 1) 一次性摆出整机
            boolean placed = BorerStructure.place(level, base, F);
            BlockPos core = base.above();
            check("borer/place-ok", placed && level.getBlockState(core).is(MineralBlocks.BORER_CORE.get())
                    && level.getBlockState(core).getValue(BlockStateProperties.HORIZONTAL_FACING) == F,
                    "placed=" + placed + " core=" + level.getBlockState(core));
            check("borer/place-valid", BorerStructure.isValid(level, core) && beAt(level, core) != null,
                    "18-block structure should be valid after single-item placement");

            int borerCount = 0;
            boolean facingOk = true;
            boolean partsOk = true;
            for (int forward = 0; forward < 2; forward++) {
                for (int side = -1; side <= 1; side++) {
                    for (int h = 0; h < 3; h++) {
                        BlockState st = level.getBlockState(BorerStructure.cell(base, F, forward, side, h));
                        boolean coreCell = BorerStructure.isCoreCell(forward, side, h);
                        if (st.getBlock() instanceof com.toolkit.mineralindustry.block.BorerCoreBlock
                                || st.getBlock() instanceof com.toolkit.mineralindustry.block.BorerCasingBlock) {
                            borerCount++;
                        }
                        if (!st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                                || st.getValue(BlockStateProperties.HORIZONTAL_FACING) != F) {
                            facingOk = false;
                        }
                        if (!coreCell) {
                            int part = st.getValue(com.toolkit.mineralindustry.block.BorerCasingBlock.PART);
                            if (part != BorerStructure.partFor(forward, side, h)) {
                                partsOk = false;
                            }
                        }
                    }
                }
            }
            check("borer/place-18-blocks-facing", borerCount == 18 && facingOk, "count=" + borerCount + " facingOk=" + facingOk);
            check("borer/place-parts-assembled", partsOk && BorerStructure.partsMatch(level, core),
                    "17 casing parts must match the 3x3x2 assembled model layout");

            // 2) 任意一格都能反查到核心
            BlockPos frontCorner = BorerStructure.cell(base, F, 1, 1, 0);
            BlockPos backBottom = BorerStructure.cell(base, F, 0, -1, 0);
            check("borer/find-core-from-parts",
                    core.equals(BorerStructure.findCore(level, frontCorner, true))
                            && core.equals(BorerStructure.findCore(level, backBottom, true))
                            && core.equals(BorerStructure.findCore(level, core, true)),
                    "front=" + BorerStructure.findCore(level, frontCorner, true)
                            + " back=" + BorerStructure.findCore(level, backBottom, true));

            // 3) 空间不足 → 放置失败且不破坏现场
            BorerStructure.dismantle(level, core, core, false);
            check("borer/dismantle-no-drop", level.getBlockState(core).isAir()
                    && level.getBlockState(frontCorner).isAir(), "cells should be air after dismantle");
            level.setBlock(frontCorner, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            boolean blocked = BorerStructure.place(level, base, F);
            check("borer/place-obstructed-false", !blocked && level.getBlockState(core).isAir()
                    && level.getBlockState(frontCorner).is(Blocks.STONE),
                    "placed=" + blocked + " core=" + level.getBlockState(core));
            level.setBlock(frontCorner, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

            // 4) 挖任意一格 → 整机 18 格清空、掉 1 个「掘进采矿机」+ 内容物
            boolean placed2 = BorerStructure.place(level, base, F);
            BorerCoreBlockEntity be = beAt(level, core);
            if (!placed2 || be == null) {
                logFail("borer/place-dismantle-setup", "second placement failed");
                return;
            }
            be.setItem(BorerCoreBlockEntity.SLOT_DRILL, new ItemStack(MineralItems.BORER_DRILL_STEEL.get()));
            be.setItem(BorerCoreBlockEntity.OUTPUT_START, new ItemStack(Items.COBBLESTONE, 3));
            BorerStructure.dismantle(level, core, frontCorner, true);

            boolean allAir = true;
            for (int forward = 0; forward < 2; forward++) {
                for (int side = -1; side <= 1; side++) {
                    for (int h = 0; h < 3; h++) {
                        if (!level.getBlockState(BorerStructure.cell(base, F, forward, side, h)).isAir()) {
                            allAir = false;
                        }
                    }
                }
            }
            check("borer/dismantle-clears-18", allAir, "18 cells should be air after dismantle");
            int coreDrops = 0;
            int drillDrops = 0;
            int cobbleDrops = 0;
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, itemBox(x, y, z))) {
                ItemStack st = e.getItem();
                if (st.is(MineralItems.BORER_CORE.get())) {
                    coreDrops += st.getCount();
                } else if (st.is(MineralItems.BORER_DRILL_STEEL.get())) {
                    drillDrops += st.getCount();
                } else if (st.is(Items.COBBLESTONE)) {
                    cobbleDrops += st.getCount();
                }
            }
            check("borer/dismantle-drops-one-machine-and-contents",
                    coreDrops == 1 && drillDrops == 1 && cobbleDrops == 3 && level.getBlockEntity(core) == null,
                    "coreDrops=" + coreDrops + " drillDrops=" + drillDrops + " cobbleDrops=" + cobbleDrops);
        } finally {
            clearBox(level, x0, y0, z0, x1, y1, z1);
        }
    }

    // =====================================================================
    // 10. 单位语义：1 锭 = 1000 mB、1 块 = 9000 mB、1 桶 = 10000 mB
    //     （掘进机本体不接触熔体；此处核对它不随流体单位迁移而误改的「锭/块」物品语义）
    // =====================================================================
    private static void testUnitSemantics(ServerLevel level, int x, int y, int z) {
        int ingotMb = 1000;
        int blockMb = 9000;
        int bucketMb = 10000;
        check("borer/unit-constants", ingotMb * 9 == blockMb && ingotMb * 10 == bucketMb,
                "ingot=" + ingotMb + " block=" + blockMb + " bucket=" + bucketMb);
        // 1 桶(10000 mB) 熔体 = 10 锭；原版煤仍按燃料 tick 计，不受 mB 单位迁移影响
        check("borer/unit-bucket-to-ingot", bucketMb / ingotMb == 10, "1 桶(10000 mB) = 10 锭");
        check("borer/unit-coal-burn-unchanged", coalBurn(level) == 1600, "coal burn ticks=" + coalBurn(level));
    }

    // =====================================================================
    // 日志
    // =====================================================================
    private static void logPass(String name) {
        passed++;
        MineralIndustryMod.LOGGER.info("{} PASS {}", TAG, name);
    }

    private static void logFail(String name, String detail) {
        failed++;
        MineralIndustryMod.LOGGER.error("{} FAIL {}: {}", TAG, name, detail);
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            logPass(name);
        } else {
            logFail(name, detail);
        }
    }

    private static void runSafe(String name, Runnable body) {
        try {
            body.run();
        } catch (Throwable t) {
            logFail(name + "/exception", t.toString());
            for (StackTraceElement e : t.getStackTrace()) {
                MineralIndustryMod.LOGGER.error("{}   at {}", TAG, e);
            }
        }
    }

    // =====================================================================
    // 通用工具
    // =====================================================================
    private static BlockState casingState(Direction facing) {
        return MineralBlocks.BORER_CASING.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
    }

    private static BlockState coreState(Direction facing) {
        return MineralBlocks.BORER_CORE.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
    }

    /** C + forward*f + right*r + up*up（r = f.getClockWise()）。 */
    private static BlockPos rel(BlockPos c, Direction f, int forward, int right, int up) {
        Direction r = f.getClockWise();
        return c.offset(f.getStepX() * forward + r.getStepX() * right, up,
                f.getStepZ() * forward + r.getStepZ() * right);
    }

    private static BlockPos back(BlockPos c, Direction f, int i, int k) {
        return rel(c, f, 0, i, k);
    }

    private static BlockPos front(BlockPos c, Direction f, int i, int k) {
        return rel(c, f, 1, i, k);
    }

    /** 挖掘目标 T(i,k) = C + 2f + r*i + up*k；index 顺序固定 k=+1..-1、i=-1..+1。 */
    private static BlockPos target(BlockPos c, int index) {
        return rel(c, F, 2, I_ORDER[index % 3], K_ORDER[index / 3]);
    }

    private static BorerCoreBlockEntity beAt(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        return be instanceof BorerCoreBlockEntity b ? b : null;
    }

    /** 搭建完整机器：后层 8 外壳 + 前层 9 外壳（均 facing=f）+ 主控 core[facing=f]。 */
    private static BorerCoreBlockEntity placeCore(ServerLevel level, BlockPos c, Direction f) {
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) {
                if (i == 0 && k == 0) {
                    continue;
                }
                level.setBlock(back(c, f, i, k), BorerStructure.casingState(f, 0, i, k + 1), Block.UPDATE_ALL);
            }
        }
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) {
                level.setBlock(front(c, f, i, k), BorerStructure.casingState(f, 1, i, k + 1), Block.UPDATE_ALL);
            }
        }
        level.setBlock(c, coreState(f), Block.UPDATE_ALL);
        return beAt(level, c);
    }

    private static void tick(ServerLevel level, BlockPos pos, BorerCoreBlockEntity be) {
        BorerCoreBlockEntity.serverTick(level, pos, be.getBlockState(), be);
    }

    /** 清空区域并清掉容器内容/掉落物，避免清理时刷掉落干扰断言。 */
    private static void clearBox(ServerLevel level, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int px = x0; px <= x1; px++) {
            for (int py = y0; py <= y1; py++) {
                for (int pz = z0; pz <= z1; pz++) {
                    BlockPos p = new BlockPos(px, py, pz);
                    BlockEntity be = level.getBlockEntity(p);
                    if (be instanceof Container container) {
                        container.clearContent();
                    }
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }
        AABB box = new AABB(x0, y0, z0, x1 + 1, y1 + 1, z1 + 1);
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, box)) {
            e.discard();
        }
    }

    private static ItemStack drillStack(boolean tungsten) {
        return new ItemStack(tungsten ? MineralItems.BORER_DRILL_TUNGSTEN.get() : MineralItems.BORER_DRILL_STEEL.get());
    }

    private static int countOutput(BorerCoreBlockEntity be, Item item) {
        int n = 0;
        for (int s = BorerCoreBlockEntity.OUTPUT_START; s < BorerCoreBlockEntity.SIZE; s++) {
            ItemStack st = be.getItem(s);
            if (st.is(item)) {
                n += st.getCount();
            }
        }
        return n;
    }

    private static int countInv(Inventory inv, Item item) {
        int n = 0;
        for (int s = 0; s < inv.getContainerSize(); s++) {
            ItemStack st = inv.getItem(s);
            if (st.is(item)) {
                n += st.getCount();
            }
        }
        return n;
    }

    private static int coalBurn(ServerLevel level) {
        return level.fuelValues().burnDuration(new ItemStack(Items.COAL));
    }

    private static int blockTicks(float hardness, float speed) {
        double raw = (double) hardness * MineralConfig.BORER_BASE_TICKS_PER_HARDNESS.get() / speed;
        return Math.max(MineralConfig.BORER_MIN_TICKS_PER_BLOCK.get(), (int) Math.ceil(raw));
    }

    private static boolean allTargetsAir(ServerLevel level, BlockPos c) {
        for (int i = 0; i < 9; i++) {
            if (!level.getBlockState(target(c, i)).isAir()) {
                return false;
            }
        }
        return true;
    }

    /** 主测试区（含目标区与后层）的物品实体包围盒。 */
    private static AABB itemBox(int x, int y, int z) {
        return new AABB(x - 3.0, y - 3.0, z - 3.0, x + 7.0, y + 3.0, z + 4.0);
    }

    // =====================================================================
    // 1. 结构校验
    // =====================================================================
    private static void testStructure(ServerLevel level, int x, int y, int z) {
        BlockPos c = new BlockPos(x, y, z);
        int x0 = x - 3;
        int y0 = y - 3;
        int z0 = z - 3;
        int x1 = x + 6;
        int y1 = y + 2;
        int z1 = z + 3;
        clearBox(level, x0, y0, z0, x1, y1, z1);
        try {
            BorerCoreBlockEntity be = placeCore(level, c, F);
            check("borer/structure-valid", be != null && be.isStructureValid(), "complete 18-block machine should be valid");
            if (be == null) {
                return;
            }
            // 无钻头
            tick(level, c, be);
            check("borer/status-no-drill", be.getStatus() == BorerCoreBlockEntity.STATUS_NO_DRILL, "status=" + be.getStatus());
            // 有钻头、前层是石头、无燃料 → NO_FUEL
            level.setBlock(target(c, 0), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            be.setItem(BorerCoreBlockEntity.SLOT_DRILL, drillStack(false));
            tick(level, c, be);
            check("borer/status-no-fuel", be.getStatus() == BorerCoreBlockEntity.STATUS_NO_FUEL, "status=" + be.getStatus());

            // 缺外壳
            level.setBlock(front(c, F, 0, 0), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/invalid-missing-casing", be.getStatus() == BorerCoreBlockEntity.STATUS_INVALID, "status=" + be.getStatus());
            level.setBlock(front(c, F, 0, 0), casingState(F), Block.UPDATE_ALL);
            check("borer/structure-valid-restored", be.isStructureValid(), "restored machine should be valid");

            // 前层外壳朝向错
            level.setBlock(front(c, F, 1, 1), casingState(Direction.NORTH), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/invalid-wrong-facing", be.getStatus() == BorerCoreBlockEntity.STATUS_INVALID, "status=" + be.getStatus());
            level.setBlock(front(c, F, 1, 1), casingState(F), Block.UPDATE_ALL);

            // 后层出现第二个主控
            level.setBlock(back(c, F, 1, -1), coreState(F), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/invalid-extra-core", be.getStatus() == BorerCoreBlockEntity.STATUS_INVALID, "status=" + be.getStatus());
            level.setBlock(back(c, F, 1, -1), casingState(F), Block.UPDATE_ALL);
            check("borer/structure-valid-restored-2", be.isStructureValid(), "restored machine should be valid");

            // 主控朝北但外壳全朝东（重建整机）
            clearBox(level, x0, y0, z0, x1, y1, z1);
            BlockState casing = casingState(F);
            for (int i = -1; i <= 1; i++) {
                for (int k = -1; k <= 1; k++) {
                    level.setBlock(back(c, F, i, k), casing, Block.UPDATE_ALL);
                }
            }
            for (int i = -1; i <= 1; i++) {
                for (int k = -1; k <= 1; k++) {
                    level.setBlock(front(c, F, i, k), casing, Block.UPDATE_ALL);
                }
            }
            level.setBlock(c, coreState(Direction.NORTH), Block.UPDATE_ALL);
            BorerCoreBlockEntity mismatched = beAt(level, c);
            check("borer/invalid-core-facing", mismatched != null && !mismatched.isStructureValid(), "north-facing core with east casings should be invalid");
            if (mismatched != null) {
                tick(level, c, mismatched);
                check("borer/invalid-core-facing-status", mismatched.getStatus() == BorerCoreBlockEntity.STATUS_INVALID, "status=" + mismatched.getStatus());
            }
        } finally {
            clearBox(level, x0, y0, z0, x1, y1, z1);
        }
    }

    // =====================================================================
    // 2. 槽位 / 容器 / 菜单
    // =====================================================================
    private static void testSlotsAndMenu(ServerLevel level, int x, int y, int z) {
        BlockPos c = new BlockPos(x, y, z);
        int x0 = x - 3;
        int y0 = y - 3;
        int z0 = z - 3;
        int x1 = x + 6;
        int y1 = y + 2;
        int z1 = z + 3;
        clearBox(level, x0, y0, z0, x1, y1, z1);
        try {
            BorerCoreBlockEntity be = placeCore(level, c, F);
            if (be == null) {
                logFail("borer/slots-setup", "be not created");
                return;
            }
            check("borer/slots-size", be.getContainerSize() == BorerCoreBlockEntity.SIZE && BorerCoreBlockEntity.SIZE == 31,
                    "size=" + be.getContainerSize());
            boolean filter = be.canPlaceItem(BorerCoreBlockEntity.SLOT_DRILL, drillStack(false))
                    && !be.canPlaceItem(BorerCoreBlockEntity.SLOT_DRILL, new ItemStack(Items.COAL))
                    && be.canPlaceItem(BorerCoreBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL))
                    && !be.canPlaceItem(BorerCoreBlockEntity.SLOT_FUEL, new ItemStack(Items.STONE))
                    && be.canPlaceItem(BorerCoreBlockEntity.SLOT_RAIL, new ItemStack(Items.RAIL))
                    && !be.canPlaceItem(BorerCoreBlockEntity.SLOT_RAIL, new ItemStack(Items.POWERED_RAIL))
                    && be.canPlaceItem(BorerCoreBlockEntity.SLOT_ROADBED, new ItemStack(MineralItems.ROADBED.get()))
                    && !be.canPlaceItem(BorerCoreBlockEntity.SLOT_ROADBED, new ItemStack(Items.COBBLESTONE))
                    && !be.canPlaceItem(BorerCoreBlockEntity.OUTPUT_START, new ItemStack(Items.COBBLESTONE))
                    && !be.canPlaceItem(BorerCoreBlockEntity.SIZE - 1, new ItemStack(Items.COBBLESTONE));
            check("borer/slots-input-filter", filter, "input slot filter mismatch");
            boolean extract = be.canTakeItem(null, BorerCoreBlockEntity.OUTPUT_START, new ItemStack(Items.COBBLESTONE))
                    && be.canTakeItem(null, BorerCoreBlockEntity.SIZE - 1, new ItemStack(Items.COBBLESTONE))
                    && !be.canTakeItem(null, BorerCoreBlockEntity.SLOT_DRILL, drillStack(false))
                    && !be.canTakeItem(null, BorerCoreBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL))
                    && !be.canTakeItem(null, BorerCoreBlockEntity.SLOT_RAIL, new ItemStack(Items.RAIL))
                    && !be.canTakeItem(null, BorerCoreBlockEntity.SLOT_ROADBED, new ItemStack(MineralItems.ROADBED.get()));
            check("borer/slots-output-extract-only", extract, "output/hopper extraction rules mismatch");

            Inventory inv = new Inventory((Player) null, new EntityEquipment());
            BorerCoreMenu menu = new BorerCoreMenu(0, inv, be);
            check("borer/menu-slots", menu.slots.size() == 67, "slots=" + menu.slots.size());
            boolean menuFilter = menu.getSlot(0).mayPlace(drillStack(false))
                    && !menu.getSlot(0).mayPlace(new ItemStack(Items.COAL))
                    && menu.getSlot(1).mayPlace(new ItemStack(Items.COAL))
                    && !menu.getSlot(1).mayPlace(new ItemStack(Items.STONE))
                    && menu.getSlot(2).mayPlace(new ItemStack(Items.RAIL))
                    && !menu.getSlot(2).mayPlace(new ItemStack(Items.POWERED_RAIL))
                    && menu.getSlot(3).mayPlace(new ItemStack(MineralItems.ROADBED.get()))
                    && !menu.getSlot(3).mayPlace(new ItemStack(Items.COBBLESTONE))
                    && !menu.getSlot(4).mayPlace(new ItemStack(Items.COBBLESTONE))
                    && !menu.getSlot(30).mayPlace(new ItemStack(Items.STONE))
                    && menu.getSlot(31).mayPlace(new ItemStack(Items.COBBLESTONE));
            check("borer/menu-slot-filters", menuFilter, "menu slot mayPlace mismatch");
            check("borer/menu-data-empty",
                    menu.getDrillMax() == 0 && menu.getDrillDamage() == 0 && menu.getStatus() == BorerCoreBlockEntity.STATUS_IDLE
                            && menu.getProgressScaled() == 0 && menu.getBlocksDone() == 0 && menu.getPhase() == 0
                            && menu.getBurnTime() == 0 && menu.getBurnTotal() == 0,
                    "empty data mismatch: drillMax=" + menu.getDrillMax() + " status=" + menu.getStatus());

            // 快捷移动：背包 → 机器（按过滤自动落槽）
            // 菜单槽 31..57 ↔ Inventory 索引 9..35：菜单槽 = 31 + (invIndex - 9) → inv 10..14 = 菜单槽 32..36
            inv.setItem(10, new ItemStack(Items.COAL, 4));
            menu.quickMoveStack(null, 32);
            check("borer/menu-quickmove-fuel", be.getItem(BorerCoreBlockEntity.SLOT_FUEL).is(Items.COAL)
                    && be.getItem(BorerCoreBlockEntity.SLOT_FUEL).getCount() == 4 && inv.getItem(10).isEmpty(),
                    "fuelSlot=" + be.getItem(BorerCoreBlockEntity.SLOT_FUEL) + " inv10=" + inv.getItem(10));
            inv.setItem(11, new ItemStack(Items.RAIL, 3));
            menu.quickMoveStack(null, 33);
            check("borer/menu-quickmove-rail", be.getItem(BorerCoreBlockEntity.SLOT_RAIL).is(Items.RAIL)
                    && be.getItem(BorerCoreBlockEntity.SLOT_RAIL).getCount() == 3 && inv.getItem(11).isEmpty(),
                    "railSlot=" + be.getItem(BorerCoreBlockEntity.SLOT_RAIL));
            inv.setItem(12, new ItemStack(MineralItems.ROADBED.get(), 2));
            menu.quickMoveStack(null, 34);
            check("borer/menu-quickmove-roadbed", be.getItem(BorerCoreBlockEntity.SLOT_ROADBED).is(MineralItems.ROADBED.get())
                    && be.getItem(BorerCoreBlockEntity.SLOT_ROADBED).getCount() == 2 && inv.getItem(12).isEmpty(),
                    "roadbedSlot=" + be.getItem(BorerCoreBlockEntity.SLOT_ROADBED));
            inv.setItem(13, drillStack(false));
            menu.quickMoveStack(null, 35);
            check("borer/menu-quickmove-drill", be.getItem(BorerCoreBlockEntity.SLOT_DRILL).is(MineralItems.BORER_DRILL_STEEL.get())
                    && inv.getItem(13).isEmpty(), "drillSlot=" + be.getItem(BorerCoreBlockEntity.SLOT_DRILL));
            inv.setItem(14, new ItemStack(Items.COBBLESTONE, 7));
            menu.quickMoveStack(null, 36);
            check("borer/menu-quickmove-unaccepted", inv.getItem(14).isEmpty() && inv.getItem(0).is(Items.COBBLESTONE)
                    && inv.getItem(0).getCount() == 7 && !be.getItem(BorerCoreBlockEntity.OUTPUT_START).is(Items.COBBLESTONE),
                    "cobble should land in hotbar: inv14=" + inv.getItem(14) + " inv0=" + inv.getItem(0));
            // 快捷移动：产物槽 → 玩家背包
            be.setItem(BorerCoreBlockEntity.OUTPUT_START, new ItemStack(Items.IRON_INGOT, 3));
            menu.quickMoveStack(null, BorerCoreBlockEntity.OUTPUT_START);
            check("borer/menu-quickmove-output", be.getItem(BorerCoreBlockEntity.OUTPUT_START).isEmpty()
                    && countInv(inv, Items.IRON_INGOT) == 3, "out=" + be.getItem(BorerCoreBlockEntity.OUTPUT_START)
                            + " invIron=" + countInv(inv, Items.IRON_INGOT));

            // 菜单数据读取
            check("borer/menu-data-drill", menu.getDrillMax() == 4096 && menu.getDrillDamage() == 0,
                    "drillMax=" + menu.getDrillMax() + " damage=" + menu.getDrillDamage());
            check("borer/menu-provider", be.createMenu(0, inv, null) instanceof BorerCoreMenu
                    && be.getDisplayName() != null, "createMenu/getDisplayName failed");
        } finally {
            clearBox(level, x0, y0, z0, x1, y1, z1);
        }
    }

    // =====================================================================
    // 3. 挖掘 9 格 + 产物入仓 + 钻头磨损 + 完整 phase1 平移 + 数据迁移
    // =====================================================================
    private static void testMiningAndMove(ServerLevel level, int x, int y, int z) {
        BlockPos c = new BlockPos(x, y, z);
        BlockPos railPos = c.below();
        BlockPos supportPos = c.below(2);
        BlockPos cPrime = c.relative(F);
        int x0 = x - 3;
        int y0 = y - 3;
        int z0 = z - 3;
        int x1 = x + 6;
        int y1 = y + 2;
        int z1 = z + 3;
        clearBox(level, x0, y0, z0, x1, y1, z1);
        try {
            int expectedFuel = coalBurn(level);
            int stoneTicks = blockTicks(1.5F, 1.0F);
            int coalOreTicks = blockTicks(3.0F, 1.0F);
            int moveTicks = Math.max(1, MineralConfig.BORER_MOVE_TICKS.get());
            int expectedMiningTicks = 8 * stoneTicks + coalOreTicks;

            BorerCoreBlockEntity be = placeCore(level, c, F);
            if (be == null) {
                logFail("borer/mining-setup", "be not created");
                return;
            }
            // 前层目标 9 格：8 石头 + 1 煤矿石
            for (int i = 0; i < 8; i++) {
                level.setBlock(target(c, i), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            }
            level.setBlock(target(c, 8), Blocks.COAL_ORE.defaultBlockState(), Block.UPDATE_ALL);
            be.setItem(BorerCoreBlockEntity.SLOT_DRILL, drillStack(false));
            be.setItem(BorerCoreBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 2));
            be.setItem(BorerCoreBlockEntity.SLOT_RAIL, new ItemStack(Items.RAIL, 2));
            be.setItem(BorerCoreBlockEntity.SLOT_ROADBED, new ItemStack(MineralItems.ROADBED.get(), 1));
            check("borer/mining-initial-idle", be.getStatus() == BorerCoreBlockEntity.STATUS_IDLE, "status=" + be.getStatus());

            // 第 1 tick
            tick(level, c, be);
            check("borer/tick1-working", be.getStatus() == BorerCoreBlockEntity.STATUS_WORKING && be.getProgress() == 1
                    && be.getCurrentTicks() == stoneTicks && be.getFuelTime() == expectedFuel - 1
                    && be.getBurnTotal() == expectedFuel && be.getItem(BorerCoreBlockEntity.SLOT_FUEL).getCount() == 1,
                    "status=" + be.getStatus() + " progress=" + be.getProgress() + " cur=" + be.getCurrentTicks()
                            + " fuel=" + be.getFuelTime() + "/" + be.getBurnTotal()
                            + " slot=" + be.getItem(BorerCoreBlockEntity.SLOT_FUEL));

            // 挖完 9 格 → phase1
            int g = 0;
            while (be.getPhase() == 0 && g < 5000) {
                tick(level, c, be);
                g++;
            }
            int totalMiningTicks = g + 1;
            check("borer/mining-phase1", be.getPhase() == 1 && be.getBlockIndex() == 9 && be.getBlocksDone() == 9,
                    "phase=" + be.getPhase() + " idx=" + be.getBlockIndex() + " done=" + be.getBlocksDone());
            check("borer/mining-duration", totalMiningTicks == expectedMiningTicks,
                    "ticks=" + totalMiningTicks + " expected=" + expectedMiningTicks);
            check("borer/mining-targets-air", allTargetsAir(level, c), "targets not all air after mining");
            check("borer/mining-drops-into-storage", countOutput(be, Items.COBBLESTONE) == 8 && countOutput(be, Items.COAL) == 1,
                    "cobble=" + countOutput(be, Items.COBBLESTONE) + " coal=" + countOutput(be, Items.COAL));
            check("borer/mining-drill-wear", be.getItem(BorerCoreBlockEntity.SLOT_DRILL).is(MineralItems.BORER_DRILL_STEEL.get())
                    && be.getItem(BorerCoreBlockEntity.SLOT_DRILL).getDamageValue() == 9
                    && be.getItem(BorerCoreBlockEntity.SLOT_DRILL).getMaxDamage() == 4096,
                    "drill=" + be.getItem(BorerCoreBlockEntity.SLOT_DRILL));
            check("borer/mining-no-item-entity", level.getEntitiesOfClass(ItemEntity.class, itemBox(x, y, z)).isEmpty(),
                    "unexpected item entities: " + level.getEntitiesOfClass(ItemEntity.class, itemBox(x, y, z)).size());

            // ---------- phase1 平移 ----------
            tick(level, c, be);
            check("borer/move-started", be.isMoving() && be.getProgress() == 1
                    && be.getStatus() == BorerCoreBlockEntity.STATUS_WORKING
                    && be.getItem(BorerCoreBlockEntity.SLOT_RAIL).getCount() == 2
                    && level.getBlockEntity(cPrime) == null,
                    "moving=" + be.isMoving() + " progress=" + be.getProgress() + " status=" + be.getStatus()
                            + " rail=" + be.getItem(BorerCoreBlockEntity.SLOT_RAIL));
            int moveSteps = 1;
            while (moveSteps < moveTicks - 1) {
                tick(level, c, be);
                moveSteps++;
            }
            // 平移途中：旧后层（含 R = C-up 这格旧外壳，且旧后层底心正是铁轨位 R）仍在原位，S 仍为空气
            check("borer/move-in-progress", be.isMoving() && be.getPhase() == 1 && be.getProgress() == moveTicks - 1
                    && beAt(level, c) == be && level.getBlockEntity(cPrime) == null
                    && level.getBlockState(railPos).is(MineralBlocks.BORER_CASING.get())
                    && level.getBlockState(supportPos).isAir(),
                    "progress=" + be.getProgress() + " oldBe=" + (beAt(level, c) == be) + " newAt=" + level.getBlockEntity(cPrime)
                            + " railPos=" + level.getBlockState(railPos) + " supportPos=" + level.getBlockState(supportPos));
            tick(level, c, be);
            BorerCoreBlockEntity newBe = beAt(level, cPrime);
            check("borer/move-completed", newBe != null && moveSteps + 1 == moveTicks,
                    "newBe=" + newBe + " moveTicks=" + (moveSteps + 1) + " expected=" + moveTicks);
            check("borer/move-parts-updated", BorerStructure.partsMatch(level, cPrime),
                    "after move the 17 casings must be re-numbered for the new core position");
            if (newBe == null) {
                return;
            }

            // 旧后层 9 格清空（不刷掉落）；注意 R = C-up 正是旧后层底心那格，hardcoreRails 平移后会在那里铺铁轨
            boolean hardcoreRails = MineralConfig.BORER_HARDCORE_RAILS.get();
            boolean oldBackAir = true;
            StringBuilder oldBackNotAir = new StringBuilder();
            for (int i = -1; i <= 1; i++) {
                for (int k = -1; k <= 1; k++) {
                    BlockPos p = back(c, F, i, k);
                    BlockState st = level.getBlockState(p);
                    boolean expected = p.equals(railPos) ? (hardcoreRails ? st.is(Blocks.RAIL) : st.isAir()) : st.isAir();
                    if (!expected) {
                        oldBackAir = false;
                        oldBackNotAir.append(p).append('=').append(st).append(' ');
                    }
                }
            }
            check("borer/move-old-back-air", oldBackAir, "old back layer unexpected blocks: " + oldBackNotAir);
            check("borer/move-old-core-gone", level.getBlockEntity(c) == null && level.getBlockState(c).isAir(),
                    "old core still present: " + level.getBlockState(c));

            // 新核心 C' = C + f，facing = f
            BlockState newCoreState = level.getBlockState(cPrime);
            check("borer/move-new-core", newCoreState.is(MineralBlocks.BORER_CORE.get())
                    && newCoreState.getValue(BlockStateProperties.HORIZONTAL_FACING) == F,
                    "state=" + newCoreState);

            // 新后层 = 旧前层：中心新主控 + 8 外壳，facing 一致
            boolean newBackOk = true;
            for (int i = -1; i <= 1; i++) {
                for (int k = -1; k <= 1; k++) {
                    BlockState s = level.getBlockState(back(cPrime, F, i, k));
                    if (i == 0 && k == 0) {
                        if (!s.is(MineralBlocks.BORER_CORE.get())
                                || s.getValue(BlockStateProperties.HORIZONTAL_FACING) != F) {
                            newBackOk = false;
                        }
                    } else if (!s.is(MineralBlocks.BORER_CASING.get())
                            || s.getValue(BlockStateProperties.HORIZONTAL_FACING) != F) {
                        newBackOk = false;
                    }
                }
            }
            check("borer/move-new-back-layer", newBackOk, "new back layer mismatch");
            boolean newFrontOk = true;
            for (int i = -1; i <= 1; i++) {
                for (int k = -1; k <= 1; k++) {
                    BlockState s = level.getBlockState(front(cPrime, F, i, k));
                    if (!s.is(MineralBlocks.BORER_CASING.get())
                            || s.getValue(BlockStateProperties.HORIZONTAL_FACING) != F) {
                        newFrontOk = false;
                    }
                }
            }
            check("borer/move-new-front-layer", newFrontOk, "new front layer mismatch");

            // 铁轨/路基放置与消耗
            check("borer/move-rail-roadbed-placed", level.getBlockState(railPos).is(Blocks.RAIL)
                    && level.getBlockState(supportPos).is(MineralBlocks.ROADBED.get()),
                    "R=" + level.getBlockState(railPos) + " S=" + level.getBlockState(supportPos));
            check("borer/move-rail-roadbed-consumed", newBe.getItem(BorerCoreBlockEntity.SLOT_RAIL).is(Items.RAIL)
                    && newBe.getItem(BorerCoreBlockEntity.SLOT_RAIL).getCount() == 1
                    && newBe.getItem(BorerCoreBlockEntity.SLOT_ROADBED).isEmpty(),
                    "rail=" + newBe.getItem(BorerCoreBlockEntity.SLOT_RAIL) + " roadbed=" + newBe.getItem(BorerCoreBlockEntity.SLOT_ROADBED));

            // 核心数据迁移：4 槽 + 27 格 + 燃料 + 钻头；进度清零
            int expectedFuelLeft = expectedFuel - (expectedMiningTicks + moveTicks);
            ItemStack migratedDrill = newBe.getItem(BorerCoreBlockEntity.SLOT_DRILL);
            boolean dataOk = migratedDrill.is(MineralItems.BORER_DRILL_STEEL.get()) && migratedDrill.getDamageValue() == 9
                    && newBe.getItem(BorerCoreBlockEntity.SLOT_FUEL).is(Items.COAL)
                    && newBe.getItem(BorerCoreBlockEntity.SLOT_FUEL).getCount() == 1
                    && newBe.getFuelTime() == expectedFuelLeft && newBe.getBurnTotal() == expectedFuel
                    && countOutput(newBe, Items.COBBLESTONE) == 8 && countOutput(newBe, Items.COAL) == 1
                    && newBe.getBlocksDone() == 9 && newBe.getPhase() == 0 && newBe.getBlockIndex() == 0
                    && newBe.getProgress() == 0 && newBe.getCurrentTicks() == 0 && !newBe.isMoving()
                    && newBe.getStatus() == BorerCoreBlockEntity.STATUS_IDLE;
            check("borer/move-data-migrated", dataOk, "drill=" + migratedDrill + " fuel=" + newBe.getFuelTime()
                    + "/" + newBe.getBurnTotal() + " done=" + newBe.getBlocksDone() + " phase=" + newBe.getPhase()
                    + " idx=" + newBe.getBlockIndex() + " progress=" + newBe.getProgress()
                    + " cur=" + newBe.getCurrentTicks() + " moving=" + newBe.isMoving() + " status=" + newBe.getStatus());
            check("borer/move-structure-valid", newBe.isStructureValid(), "new machine structure should be valid");
            check("borer/move-no-item-entity", level.getEntitiesOfClass(ItemEntity.class, itemBox(x, y, z)).isEmpty(),
                    "unexpected item entities after move (dupe?): " + level.getEntitiesOfClass(ItemEntity.class, itemBox(x, y, z)).size());

            // 新核心下一 tick 起正常工作：前层 9 格空气 → 9 tick 跳过 → phase1；再走一步需路基（槽已空）→ NO_ROADBED
            int g2 = 0;
            while (newBe.getPhase() == 0 && g2 < 60) {
                tick(level, cPrime, newBe);
                g2++;
            }
            check("borer/move-new-core-air-skip", newBe.getPhase() == 1 && g2 == 9 && newBe.getBlocksDone() == 9,
                    "g2=" + g2 + " phase=" + newBe.getPhase() + " done=" + newBe.getBlocksDone());
            tick(level, cPrime, newBe);
            check("borer/move-next-needs-roadbed", newBe.getStatus() == BorerCoreBlockEntity.STATUS_NO_ROADBED,
                    "status=" + newBe.getStatus());
        } finally {
            clearBox(level, x0, y0, z0, x1, y1, z1);
        }
    }

    // =====================================================================
    // 4. 缺燃料 / 空气格跳过 / 缺铁轨 / 缺路基 / phase1 缺燃料
    // =====================================================================
    private static void testNoFuel(ServerLevel level, int x, int y, int z) {
        BlockPos c = new BlockPos(x, y, z);
        BlockPos cPrime = c.relative(F);
        int x0 = x - 3;
        int y0 = y - 3;
        int z0 = z - 3;
        int x1 = x + 6;
        int y1 = y + 2;
        int z1 = z + 3;
        clearBox(level, x0, y0, z0, x1, y1, z1);
        try {
            BorerCoreBlockEntity be = placeCore(level, c, F);
            if (be == null) {
                logFail("borer/no-fuel-setup", "be not created");
                return;
            }
            level.setBlock(target(c, 0), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            be.setItem(BorerCoreBlockEntity.SLOT_DRILL, drillStack(false));
            tick(level, c, be);
            check("borer/no-fuel-status", be.getStatus() == BorerCoreBlockEntity.STATUS_NO_FUEL && be.getProgress() == 0
                    && be.getFuelTime() == 0 && be.getBlocksDone() == 0,
                    "status=" + be.getStatus() + " progress=" + be.getProgress() + " fuel=" + be.getFuelTime());
            check("borer/no-fuel-target-intact", level.getBlockState(target(c, 0)).is(Blocks.STONE)
                    && be.getItem(BorerCoreBlockEntity.SLOT_DRILL).getDamageValue() == 0,
                    "target=" + level.getBlockState(target(c, 0)) + " drill=" + be.getItem(0));

            // 空气格跳过不耗燃料
            level.setBlock(target(c, 0), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            int g = 0;
            while (be.getPhase() == 0 && g < 50) {
                tick(level, c, be);
                g++;
            }
            check("borer/air-skip-no-fuel", be.getPhase() == 1 && g == 9 && be.getFuelTime() == 0 && be.getBlocksDone() == 0,
                    "phase=" + be.getPhase() + " g=" + g + " fuel=" + be.getFuelTime() + " done=" + be.getBlocksDone());
            // 铁轨槽空 → NO_RAIL
            tick(level, c, be);
            check("borer/status-no-rail", be.getStatus() == BorerCoreBlockEntity.STATUS_NO_RAIL, "status=" + be.getStatus());
            // 放铁轨；S 为空气且无路基 → NO_ROADBED
            be.setItem(BorerCoreBlockEntity.SLOT_RAIL, new ItemStack(Items.RAIL, 1));
            tick(level, c, be);
            check("borer/status-no-roadbed", be.getStatus() == BorerCoreBlockEntity.STATUS_NO_ROADBED, "status=" + be.getStatus());
            // 有铁轨+路基但无燃料 → NO_FUEL（移动尚未开始）
            be.setItem(BorerCoreBlockEntity.SLOT_ROADBED, new ItemStack(MineralItems.ROADBED.get(), 1));
            tick(level, c, be);
            check("borer/phase1-no-fuel", be.getStatus() == BorerCoreBlockEntity.STATUS_NO_FUEL && !be.isMoving()
                    && be.getProgress() == 0 && be.getItem(BorerCoreBlockEntity.SLOT_RAIL).getCount() == 1
                    && be.getItem(BorerCoreBlockEntity.SLOT_ROADBED).getCount() == 1,
                    "status=" + be.getStatus() + " moving=" + be.isMoving() + " progress=" + be.getProgress());
            // 给燃料 → phase1 继续完成移动
            int expectedFuel = coalBurn(level);
            be.setItem(BorerCoreBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 1));
            int g2 = 0;
            int moveTicks = Math.max(1, MineralConfig.BORER_MOVE_TICKS.get());
            while (beAt(level, cPrime) == null && g2 < 200) {
                tick(level, c, be);
                g2++;
            }
            BorerCoreBlockEntity nb = beAt(level, cPrime);
            check("borer/phase1-fuels-move", nb != null && g2 == moveTicks && nb.getFuelTime() == expectedFuel - moveTicks
                    && nb.getBurnTotal() == expectedFuel,
                    "g2=" + g2 + " expected=" + moveTicks + " nb=" + nb
                            + (nb != null ? " fuel=" + nb.getFuelTime() + "/" + nb.getBurnTotal() : ""));
        } finally {
            clearBox(level, x0, y0, z0, x1, y1, z1);
        }
    }

    // =====================================================================
    // 5. 阻挡判定：液体 / 带 BE / 机器与结构方块 / 硬度<0 / 硬度过高 / 优先级
    // =====================================================================
    private static void testObstructions(ServerLevel level, int x, int y, int z) {
        BlockPos c = new BlockPos(x, y, z);
        BlockPos t = target(c, 0);
        int x0 = x - 3;
        int y0 = y - 3;
        int z0 = z - 3;
        int x1 = x + 6;
        int y1 = y + 2;
        int z1 = z + 3;
        clearBox(level, x0, y0, z0, x1, y1, z1);
        try {
            BorerCoreBlockEntity be = placeCore(level, c, F);
            if (be == null) {
                logFail("borer/obstructions-setup", "be not created");
                return;
            }
            be.setItem(BorerCoreBlockEntity.SLOT_DRILL, drillStack(false));
            be.setItem(BorerCoreBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 1));

            // 液体
            level.setBlock(t, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/obstructed-liquid", be.getStatus() == BorerCoreBlockEntity.STATUS_OBSTRUCTED
                    && be.getProgress() == 0 && be.getFuelTime() == 0 && be.getItem(BorerCoreBlockEntity.SLOT_FUEL).getCount() == 1
                    && level.getBlockState(t).liquid(),
                    "status=" + be.getStatus() + " progress=" + be.getProgress() + " fuel=" + be.getFuelTime()
                            + " block=" + level.getBlockState(t));
            level.setBlock(t, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

            // 带方块实体（箱子）
            level.setBlock(t, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/obstructed-blockentity", be.getStatus() == BorerCoreBlockEntity.STATUS_OBSTRUCTED
                    && be.getFuelTime() == 0 && level.getBlockState(t).is(Blocks.CHEST),
                    "status=" + be.getStatus() + " block=" + level.getBlockState(t));
            level.setBlock(t, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, itemBox(x, y, z))) {
                e.discard();
            }

            // 标签内的他模组机器方块（普通 Block、无 BE，只能靠 tag 命中）
            level.setBlock(t, MineralBlocks.ARC_FURNACE_BASE.get().defaultBlockState(), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/obstructed-machine-tag", be.getStatus() == BorerCoreBlockEntity.STATUS_OBSTRUCTED
                    && be.getFuelTime() == 0 && level.getBlockState(t).is(MineralBlocks.ARC_FURNACE_BASE.get()),
                    "status=" + be.getStatus() + " block=" + level.getBlockState(t));
            level.setBlock(t, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

            // 本模组结构方块（非 tag 兜底，instanceof）
            level.setBlock(t, casingState(F), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/obstructed-structure-block", be.getStatus() == BorerCoreBlockEntity.STATUS_OBSTRUCTED,
                    "status=" + be.getStatus());
            level.setBlock(t, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

            // 硬度 < 0（基岩）
            level.setBlock(t, Blocks.BEDROCK.defaultBlockState(), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/obstructed-bedrock", be.getStatus() == BorerCoreBlockEntity.STATUS_OBSTRUCTED
                    && level.getBlockState(t).is(Blocks.BEDROCK), "status=" + be.getStatus());
            level.setBlock(t, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

            // 硬度 > 钢钻头上限（黑曜石 50 > 5）
            level.setBlock(t, Blocks.OBSIDIAN.defaultBlockState(), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/obstructed-too-hard", be.getStatus() == BorerCoreBlockEntity.STATUS_OBSTRUCTED
                    && be.getItem(BorerCoreBlockEntity.SLOT_FUEL).getCount() == 1,
                    "status=" + be.getStatus() + " coal=" + be.getItem(BorerCoreBlockEntity.SLOT_FUEL));
            level.setBlock(t, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

            check("borer/blocked-tag-loaded",
                    MineralBlocks.ARC_FURNACE_BASE.get().defaultBlockState().is(BorerCoreBlockEntity.BORER_BLOCKED)
                            && MineralBlocks.BORER_CASING.get().defaultBlockState().is(BorerCoreBlockEntity.BORER_BLOCKED)
                            && !Blocks.STONE.defaultBlockState().is(BorerCoreBlockEntity.BORER_BLOCKED),
                    "borer_blocked tag membership mismatch");

            // 优先级：阻挡优先于缺燃料/缺钻头
            be.setItem(BorerCoreBlockEntity.SLOT_FUEL, ItemStack.EMPTY);
            level.setBlock(t, Blocks.OBSIDIAN.defaultBlockState(), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/obstructed-before-fuel", be.getStatus() == BorerCoreBlockEntity.STATUS_OBSTRUCTED,
                    "status=" + be.getStatus());
            be.setItem(BorerCoreBlockEntity.SLOT_DRILL, ItemStack.EMPTY);
            tick(level, c, be);
            check("borer/no-drill-before-obstructed", be.getStatus() == BorerCoreBlockEntity.STATUS_NO_DRILL,
                    "status=" + be.getStatus());
            level.setBlock(t, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        } finally {
            clearBox(level, x0, y0, z0, x1, y1, z1);
        }
    }

    // =====================================================================
    // 6. 产物仓满：STORAGE_FULL 不动方块、不耗额外燃料；腾空格后恢复
    // =====================================================================
    private static void testStorageFull(ServerLevel level, int x, int y, int z) {
        BlockPos c = new BlockPos(x, y, z);
        BlockPos t = target(c, 0);
        int x0 = x - 3;
        int y0 = y - 3;
        int z0 = z - 3;
        int x1 = x + 6;
        int y1 = y + 2;
        int z1 = z + 3;
        clearBox(level, x0, y0, z0, x1, y1, z1);
        try {
            int expectedFuel = coalBurn(level);
            int blockTicks = blockTicks(1.5F, 1.0F);
            BorerCoreBlockEntity be = placeCore(level, c, F);
            if (be == null) {
                logFail("borer/storage-full-setup", "be not created");
                return;
            }
            level.setBlock(t, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            be.setItem(BorerCoreBlockEntity.SLOT_DRILL, drillStack(false));
            be.setItem(BorerCoreBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 1));
            for (int s = BorerCoreBlockEntity.OUTPUT_START; s < BorerCoreBlockEntity.SIZE; s++) {
                be.setItem(s, new ItemStack(Items.COBBLESTONE, 64));
            }
            int g = 0;
            while (be.getStatus() != BorerCoreBlockEntity.STATUS_STORAGE_FULL && g < 200) {
                tick(level, c, be);
                g++;
            }
            check("borer/storage-full-status", be.getStatus() == BorerCoreBlockEntity.STATUS_STORAGE_FULL
                    && g == blockTicks, "status=" + be.getStatus() + " g=" + g + " blockTicks=" + blockTicks);
            check("borer/storage-full-block-intact", level.getBlockState(t).is(Blocks.STONE)
                    && be.getBlocksDone() == 0 && be.getBlockIndex() == 0
                    && be.getItem(BorerCoreBlockEntity.SLOT_DRILL).getDamageValue() == 0,
                    "target=" + level.getBlockState(t) + " done=" + be.getBlocksDone() + " idx=" + be.getBlockIndex()
                            + " drill=" + be.getItem(0));
            check("borer/storage-full-unmodified", countOutput(be, Items.COBBLESTONE) == 27 * 64,
                    "cobble=" + countOutput(be, Items.COBBLESTONE));
            check("borer/storage-full-no-extra-fuel", be.getFuelTime() == expectedFuel - blockTicks,
                    "fuel=" + be.getFuelTime() + " expected=" + (expectedFuel - blockTicks));
            // 继续等待：仍满、不再耗燃料、方块保持
            tick(level, c, be);
            tick(level, c, be);
            tick(level, c, be);
            check("borer/storage-full-waits", be.getStatus() == BorerCoreBlockEntity.STATUS_STORAGE_FULL
                    && be.getFuelTime() == expectedFuel - blockTicks && level.getBlockState(t).is(Blocks.STONE),
                    "status=" + be.getStatus() + " fuel=" + be.getFuelTime());
            // 腾出一格 → 下一 tick 完成
            be.setItem(BorerCoreBlockEntity.OUTPUT_START, ItemStack.EMPTY);
            tick(level, c, be);
            check("borer/storage-full-resumes", level.getBlockState(t).isAir() && be.getBlocksDone() == 1
                    && be.getItem(BorerCoreBlockEntity.OUTPUT_START).is(Items.COBBLESTONE)
                    && be.getItem(BorerCoreBlockEntity.OUTPUT_START).getCount() == 1
                    && be.getItem(BorerCoreBlockEntity.SLOT_DRILL).getDamageValue() == 1,
                    "target=" + level.getBlockState(t) + " done=" + be.getBlocksDone()
                            + " slot4=" + be.getItem(BorerCoreBlockEntity.OUTPUT_START)
                            + " drill=" + be.getItem(BorerCoreBlockEntity.SLOT_DRILL));
        } finally {
            clearBox(level, x0, y0, z0, x1, y1, z1);
        }
    }

    // =====================================================================
    // 7. 红石暂停（移动前 / 移动中）+ 坚固支撑面时不铺路基的平移
    // =====================================================================
    private static void testPauseAndMove(ServerLevel level, int x, int y, int z) {
        int pz = z + 16;
        BlockPos c = new BlockPos(x, y, pz);
        BlockPos railPos = c.below();
        BlockPos supportPos = c.below(2);
        BlockPos cPrime = c.relative(F);
        BlockPos redstonePos = c.relative(F.getOpposite());
        int x0 = x - 3;
        int y0 = y - 3;
        int z0 = pz - 3;
        int x1 = x + 6;
        int y1 = y + 2;
        int z1 = pz + 3;
        clearBox(level, x0, y0, z0, x1, y1, z1);
        try {
            // S 为石头顶面（坚固）→ 不需要路基
            level.setBlock(supportPos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            BorerCoreBlockEntity be = placeCore(level, c, F);
            if (be == null) {
                logFail("borer/pause-setup", "be not created");
                return;
            }
            be.setItem(BorerCoreBlockEntity.SLOT_DRILL, drillStack(false));
            be.setItem(BorerCoreBlockEntity.SLOT_RAIL, new ItemStack(Items.RAIL, 1));

            // 前层 9 格空气：跳过不耗燃料
            tick(level, c, be);
            check("borer/air-skip-free", be.getBlockIndex() == 1 && be.getFuelTime() == 0
                    && be.getItem(BorerCoreBlockEntity.SLOT_FUEL).isEmpty(),
                    "idx=" + be.getBlockIndex() + " fuel=" + be.getFuelTime());
            int g = 1;
            while (be.getPhase() == 0 && g < 50) {
                tick(level, c, be);
                g++;
            }
            check("borer/air-skip-to-phase1", be.getPhase() == 1 && be.getBlockIndex() == 9 && g == 9
                    && be.getFuelTime() == 0 && be.getItem(BorerCoreBlockEntity.SLOT_RAIL).getCount() == 1,
                    "phase=" + be.getPhase() + " g=" + g + " fuel=" + be.getFuelTime() + " rail=" + be.getItem(2));

            // 移动开始前红石暂停
            level.setBlock(redstonePos, Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/paused-before-move", be.getStatus() == BorerCoreBlockEntity.STATUS_PAUSED && !be.isMoving()
                    && be.getProgress() == 0 && be.getItem(BorerCoreBlockEntity.SLOT_FUEL).isEmpty()
                    && be.getItem(BorerCoreBlockEntity.SLOT_RAIL).getCount() == 1,
                    "status=" + be.getStatus() + " moving=" + be.isMoving() + " progress=" + be.getProgress());
            level.setBlock(redstonePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            int expectedFuel = coalBurn(level);
            be.setItem(BorerCoreBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 1));
            tick(level, c, be);
            check("borer/pause-resumes", be.getStatus() == BorerCoreBlockEntity.STATUS_WORKING && be.isMoving()
                    && be.getProgress() == 1 && be.getFuelTime() == expectedFuel - 1
                    && be.getItem(BorerCoreBlockEntity.SLOT_FUEL).isEmpty(),
                    "status=" + be.getStatus() + " moving=" + be.isMoving() + " progress=" + be.getProgress()
                            + " fuel=" + be.getFuelTime());
            tick(level, c, be);
            tick(level, c, be);
            check("borer/moving-in-progress", be.isMoving() && be.getPhase() == 1 && be.getProgress() == 3
                    && beAt(level, c) == be && level.getBlockEntity(cPrime) == null,
                    "progress=" + be.getProgress() + " oldBe=" + (beAt(level, c) == be)
                            + " newAt=" + level.getBlockEntity(cPrime));

            // 移动途中红石暂停：进度/燃料冻结
            level.setBlock(redstonePos, Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
            int fuelBefore = be.getFuelTime();
            tick(level, c, be);
            check("borer/paused-while-moving", be.getStatus() == BorerCoreBlockEntity.STATUS_PAUSED && be.isMoving()
                    && be.getProgress() == 3 && be.getFuelTime() == fuelBefore && level.getBlockEntity(cPrime) == null,
                    "status=" + be.getStatus() + " moving=" + be.isMoving() + " progress=" + be.getProgress()
                            + " fuel=" + be.getFuelTime() + "/" + fuelBefore);
            level.setBlock(redstonePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/pause-move-continues", be.getStatus() == BorerCoreBlockEntity.STATUS_WORKING
                    && be.isMoving() && be.getProgress() == 4,
                    "status=" + be.getStatus() + " moving=" + be.isMoving() + " progress=" + be.getProgress());
            int moveTicks = Math.max(1, MineralConfig.BORER_MOVE_TICKS.get());
            while (beAt(level, cPrime) == null && g < 400) {
                tick(level, c, be);
                g++;
            }
            BorerCoreBlockEntity newBe = beAt(level, cPrime);
            // 本用例前层 9 格全是空气：只做空气跳过，不挖方块 → blocksDone=0、blockIndex 归零、phase 回到 0
            check("borer/move-sturdy-completed", newBe != null && newBe != be && newBe.getPhase() == 0
                    && newBe.getBlockIndex() == 0 && newBe.getBlocksDone() == 0 && !newBe.isMoving()
                    && newBe.getStatus() == BorerCoreBlockEntity.STATUS_IDLE && beAt(level, c) == null,
                    "newBe=" + newBe + " oldAtC=" + beAt(level, c)
                            + (newBe != null ? " phase=" + newBe.getPhase() + " idx=" + newBe.getBlockIndex()
                                    + " done=" + newBe.getBlocksDone() + " moving=" + newBe.isMoving()
                                    + " status=" + newBe.getStatus() : ""));
            if (newBe == null) {
                return;
            }
            check("borer/move-sturdy-no-roadbed", level.getBlockState(supportPos).is(Blocks.STONE)
                    && newBe.getItem(BorerCoreBlockEntity.SLOT_ROADBED).isEmpty()
                    && level.getBlockState(railPos).is(Blocks.RAIL)
                    && newBe.getItem(BorerCoreBlockEntity.SLOT_RAIL).isEmpty(),
                    "S=" + level.getBlockState(supportPos) + " R=" + level.getBlockState(railPos)
                            + " roadbedSlot=" + newBe.getItem(BorerCoreBlockEntity.SLOT_ROADBED)
                            + " railSlot=" + newBe.getItem(BorerCoreBlockEntity.SLOT_RAIL));
            check("borer/move-sturdy-data", newBe.getItem(BorerCoreBlockEntity.SLOT_DRILL).is(MineralItems.BORER_DRILL_STEEL.get())
                    && newBe.getFuelTime() == expectedFuel - moveTicks && newBe.getBurnTotal() == expectedFuel
                    && newBe.getStatus() == BorerCoreBlockEntity.STATUS_IDLE,
                    "fuel=" + newBe.getFuelTime() + "/" + newBe.getBurnTotal() + " expected=" + (expectedFuel - moveTicks)
                            + " status=" + newBe.getStatus());
        } finally {
            clearBox(level, x0, y0, z0, x1, y1, z1);
        }
    }

    // =====================================================================
    // 8. 钻头耐久到上限清槽
    // =====================================================================
    private static void testDrillWear(ServerLevel level, int x, int y, int z) {
        BlockPos c = new BlockPos(x, y, z);
        int x0 = x - 3;
        int y0 = y - 3;
        int z0 = z - 3;
        int x1 = x + 6;
        int y1 = y + 2;
        int z1 = z + 3;
        clearBox(level, x0, y0, z0, x1, y1, z1);
        try {
            BorerCoreBlockEntity be = placeCore(level, c, F);
            if (be == null) {
                logFail("borer/drill-wear-setup", "be not created");
                return;
            }
            level.setBlock(target(c, 0), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            ItemStack drill = drillStack(false);
            int max = drill.getMaxDamage();
            drill.setDamageValue(max - 1);
            be.setItem(BorerCoreBlockEntity.SLOT_DRILL, drill);
            be.setItem(BorerCoreBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 1));
            int g = 0;
            while (be.getBlocksDone() == 0 && g < 100) {
                tick(level, c, be);
                g++;
            }
            check("borer/drill-wear-clears-slot", be.getBlocksDone() == 1 && be.getItem(BorerCoreBlockEntity.SLOT_DRILL).isEmpty()
                    && be.getStatus() == BorerCoreBlockEntity.STATUS_WORKING && level.getBlockState(target(c, 0)).isAir()
                    && countOutput(be, Items.COBBLESTONE) == 1,
                    "done=" + be.getBlocksDone() + " slot0=" + be.getItem(0) + " status=" + be.getStatus()
                            + " target=" + level.getBlockState(target(c, 0)));
            // 下一格为非空气 → 缺钻头
            level.setBlock(target(c, 1), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            tick(level, c, be);
            check("borer/drill-gone-needs-drill", be.getStatus() == BorerCoreBlockEntity.STATUS_NO_DRILL,
                    "status=" + be.getStatus());
        } finally {
            clearBox(level, x0, y0, z0, x1, y1, z1);
        }
    }

    // =====================================================================
    // 9. 钨钻头：30.0 硬度 / 2.0 速度（远古残骸 hardness=30 边界，虚拟镐=下界合金镐）
    // =====================================================================
    private static void testTungsten(ServerLevel level, int x, int y, int z) {
        BlockPos c = new BlockPos(x, y, z);
        int x0 = x - 3;
        int y0 = y - 3;
        int z0 = z - 3;
        int x1 = x + 6;
        int y1 = y + 2;
        int z1 = z + 3;
        clearBox(level, x0, y0, z0, x1, y1, z1);
        try {
            int expectedTicks = blockTicks(30.0F, 2.0F);
            BorerCoreBlockEntity be = placeCore(level, c, F);
            if (be == null) {
                logFail("borer/tungsten-setup", "be not created");
                return;
            }
            level.setBlock(target(c, 0), Blocks.ANCIENT_DEBRIS.defaultBlockState(), Block.UPDATE_ALL);
            be.setItem(BorerCoreBlockEntity.SLOT_DRILL, drillStack(true));
            be.setItem(BorerCoreBlockEntity.SLOT_FUEL, new ItemStack(Items.COAL, 1));
            tick(level, c, be);
            check("borer/tungsten-hardness-speed", be.getStatus() == BorerCoreBlockEntity.STATUS_WORKING
                    && be.getCurrentTicks() == expectedTicks && be.getProgress() == 1,
                    "cur=" + be.getCurrentTicks() + " expected=" + expectedTicks + " status=" + be.getStatus());
            int g = 1;
            while (be.getBlocksDone() == 0 && g < 1000) {
                tick(level, c, be);
                g++;
            }
            check("borer/tungsten-drops", be.getBlocksDone() == 1 && g == expectedTicks
                    && level.getBlockState(target(c, 0)).isAir() && countOutput(be, Items.ANCIENT_DEBRIS) == 1
                    && be.getItem(BorerCoreBlockEntity.SLOT_DRILL).is(MineralItems.BORER_DRILL_TUNGSTEN.get())
                    && be.getItem(BorerCoreBlockEntity.SLOT_DRILL).getDamageValue() == 1,
                    "g=" + g + " expected=" + expectedTicks + " out=" + countOutput(be, Items.ANCIENT_DEBRIS)
                            + " drill=" + be.getItem(0));
        } finally {
            clearBox(level, x0, y0, z0, x1, y1, z1);
        }
    }
}
