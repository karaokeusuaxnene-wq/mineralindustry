package com.toolkit.mineralindustry.selftest;

import com.toolkit.industry.energy.EnergyEndpointProxy;
import com.toolkit.industry.energy.FluidHolder;
import com.toolkit.mineralindustry.MineralBlocks;
import com.toolkit.mineralindustry.MineralConfig;
import com.toolkit.mineralindustry.MineralFluids;
import com.toolkit.mineralindustry.MineralIndustryMod;
import com.toolkit.mineralindustry.block.ArcFurnaceBlockEntity;
import com.toolkit.mineralindustry.block.ArcFurnacePartBlockEntity;
import com.toolkit.mineralindustry.menu.ArcFurnaceMenu;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 电弧冶炼炉 headless 自测（由 lead 的 MineralSelfTest 在服务端调用；不触碰任何客户端类）。
 * 测试区域：以 (x,y,z) 为最小角，3x3/5x5 底座 + 向上 2 层炉壁，外加红石测试块；每阶段前后清空。
 * 覆盖：3x3/5x5 结构识别与容量、5 类非法结构、端口 resolveCore/EnergyEndpointProxy/FluidHolder、
 * 队列插入/拒绝、缺电状态、EU 供能+进度、燃料供能、混合矿分层顺序、红石暂停、满液阻塞、出液口 FluidHolder 抽取、菜单数据槽。
 */
public final class ArcSelfTest {
    private static final String TAG = "[MI_SELFTEST]";
    private static final String PREFIX = "smeltery/";

    private static int passed;
    private static int failed;

    private ArcSelfTest() {
    }

    private static final class Furnace {
        int x, y, z, n, h;
        BlockPos arc;
        BlockPos input;
        BlockPos output;
        BlockPos power;
        ArcFurnaceBlockEntity core;
    }

    public static void run(ServerLevel level, int x, int y, int z) {
        passed = 0;
        failed = 0;
        try {
            runTests(level, x, y, z);
        } catch (Throwable t) {
            failed++;
            MineralIndustryMod.LOGGER.error("{} FAIL {}exception: {}", TAG, PREFIX, t.toString());
            for (StackTraceElement e : t.getStackTrace()) {
                MineralIndustryMod.LOGGER.error("{}   at {}", TAG, e);
            }
        } finally {
            try {
                clear(level, x, y, z);
            } catch (Throwable ignored) {
                // 清理失败不覆盖测试结果
            }
        }
        MineralIndustryMod.LOGGER.info("{} smeltery summary: {} passed, {} failed", TAG, passed, failed);
    }

    private static void runTests(ServerLevel level, int x, int y, int z) {
        int fluidPerBlock = MineralConfig.SMELTERY_FLUID_PER_BLOCK.get();
        int ironId = BuiltInRegistries.FLUID.getId(MineralFluids.MOLTEN_IRON.get());
        int copperId = BuiltInRegistries.FLUID.getId(MineralFluids.MOLTEN_COPPER.get());

        // ================= A. 3x3 结构 + 端口解析 =================
        Furnace f = build(level, x, y, z, 3, 1, true);
        boolean ok = f.core != null && f.core.refreshStructure(level);
        ok = ok && f.core.isStructureValid() && f.core.getN() == 3 && f.core.getH() == 1
                && f.core.getX0() == x && f.core.getY0() == y && f.core.getZ0() == z
                && fluidPerBlock == 10000 && f.core.getCapacityValue() == 1 * 1 * fluidPerBlock
                && f.core.getStatus() != ArcFurnaceBlockEntity.STATUS_INVALID;
        check("struct_3x3_h1", ok, "core=" + describe(f.core));

        ArcFurnacePartBlockEntity inPart = (ArcFurnacePartBlockEntity) level.getBlockEntity(f.input);
        ArcFurnacePartBlockEntity outPart = (ArcFurnacePartBlockEntity) level.getBlockEntity(f.output);
        ArcFurnacePartBlockEntity powPart = (ArcFurnacePartBlockEntity) level.getBlockEntity(f.power);
        ok = inPart != null && outPart != null && powPart != null
                && inPart.resolveCore() == f.core && outPart.resolveCore() == f.core && powPart.resolveCore() == f.core
                && outPart.isOutputPort()
                && (outPart instanceof FluidHolder)
                && (powPart instanceof EnergyEndpointProxy ep && ep.resolveEndpoint() == f.core);
        check("part_resolve_core", ok, "input/output/power resolveCore==core; output is FluidHolder; power proxy resolveEndpoint==core");

        // ================= B. 5x5 (h=2) 结构 =================
        Furnace f5 = build(level, x, y, z, 5, 2, true);
        ok = f5.core != null && f5.core.refreshStructure(level);
        ok = ok && f5.core.isStructureValid() && f5.core.getN() == 5 && f5.core.getH() == 2
                && f5.core.getX0() == x && f5.core.getY0() == y && f5.core.getZ0() == z
                && f5.core.getCapacityValue() == 9 * 2 * fluidPerBlock; // 9*2*10000 = 180000 mB
        ArcFurnacePartBlockEntity inPart5 = (ArcFurnacePartBlockEntity) level.getBlockEntity(f5.input);
        ok = ok && inPart5 != null && inPart5.resolveCore() == f5.core;
        check("struct_5x5_h2", ok, "core=" + describe(f5.core) + ", inputPart resolves to core");

        // ================= C. 非法结构 =================
        // C1 缺 wall
        Furnace fa = build(level, x, y, z, 3, 1, true);
        place(level, new BlockPos(x + 2, y + 1, z), Blocks.AIR.defaultBlockState());
        ok = fa.core != null && !fa.core.refreshStructure(level) && !fa.core.isStructureValid();
        if (fa.core != null) {
            fa.core.tickServer(level);
            ok = ok && fa.core.getStatus() == ArcFurnaceBlockEntity.STATUS_INVALID;
        }
        check("invalid_missing_wall", ok, "wall corner removed -> " + describe(fa.core));

        // C2 两个 arc
        Furnace fb = build(level, x, y, z, 3, 1, true);
        place(level, new BlockPos(x, y + 1, z), MineralBlocks.ARC_FURNACE_ARC.get().defaultBlockState());
        ok = fb.core != null && !fb.core.refreshStructure(level) && !fb.core.isStructureValid();
        if (fb.core != null) {
            fb.core.tickServer(level);
            ok = ok && fb.core.getStatus() == ArcFurnaceBlockEntity.STATUS_INVALID;
        }
        check("invalid_two_arcs", ok, "second arc on ring -> " + describe(fb.core));

        // C3 arc 不在顶层（h=2，arc 在第 1 层）
        Furnace fc = build(level, x, y, z, 3, 2, false);
        ok = fc.core != null && !fc.core.refreshStructure(level) && !fc.core.isStructureValid();
        if (fc.core != null) {
            fc.core.tickServer(level);
            ok = ok && fc.core.getStatus() == ArcFurnaceBlockEntity.STATUS_INVALID;
        }
        check("invalid_arc_not_top", ok, "h=2 arc at layer 1 -> " + describe(fc.core));

        // C4 内部有方块
        Furnace fd = build(level, x, y, z, 3, 1, true);
        place(level, new BlockPos(x + 1, y + 1, z + 1), Blocks.STONE.defaultBlockState());
        ok = fd.core != null && !fd.core.refreshStructure(level) && !fd.core.isStructureValid();
        if (fd.core != null) {
            fd.core.tickServer(level);
            ok = ok && fd.core.getStatus() == ArcFurnaceBlockEntity.STATUS_INVALID;
        }
        check("invalid_interior_block", ok, "stone in interior -> " + describe(fd.core));

        // C5 底座缺块
        Furnace fe = build(level, x, y, z, 3, 1, true);
        place(level, new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
        ok = fe.core != null && !fe.core.refreshStructure(level) && !fe.core.isStructureValid();
        if (fe.core != null) {
            fe.core.tickServer(level);
            ok = ok && fe.core.getStatus() == ArcFurnaceBlockEntity.STATUS_INVALID;
        }
        check("invalid_base_missing", ok, "base corner removed -> " + describe(fe.core));

        // ================= D. 功能：队列 + EU + 混合分层 + 菜单 + 出液口 =================
        Furnace g = build(level, x, y, z, 3, 1, true);
        ArcFurnaceBlockEntity core = g.core;
        if (core == null || !core.refreshStructure(level)) {
            check("functional_setup", false, "core missing or structure invalid");
            return;
        }

        // D1 队列插入/合并/拒绝
        ItemStack ironStack = new ItemStack(Items.RAW_IRON, 2);
        int q1 = core.insertQueue(level, ironStack);
        ItemStack copperStack = new ItemStack(Items.RAW_COPPER, 1);
        int q2 = core.insertQueue(level, copperStack);
        ItemStack dirt = new ItemStack(Items.DIRT, 1);
        int q3 = core.insertQueue(level, dirt);
        ok = q1 == 2 && q2 == 1 && q3 == -1 && ironStack.isEmpty() && copperStack.isEmpty() && dirt.getCount() == 1
                && core.countQueue() == 2 && core.getQueueStack(0).is(Items.RAW_IRON) && core.getQueueStack(0).getCount() == 2
                && core.getQueueStack(1).is(Items.RAW_COPPER) && core.getQueueStack(1).getCount() == 1;
        check("queue_insert_reject", ok, "raw_iron x2 + raw_copper x1 queued, dirt rejected (q=" + q1 + "," + q2 + "," + q3 + ")");

        // D2 EU 供能 + 进度（1 tick）
        long accepted = core.acceptEnergy(4000);
        core.tickServer(level);
        ok = accepted == 4000 && core.getEnergy() == 3960 && core.getProgress() == 1 && core.getRecipeTicks() == 20
                && core.getStatus() == ArcFurnaceBlockEntity.STATUS_WORKING
                && core.getActiveItem().is(Items.RAW_IRON) && core.getQueueStack(0).getCount() == 1
                && core.totalFluid() == 0;
        check("recipe_progress_eu", ok, "accepted=" + accepted + " energy=" + core.getEnergy() + " progress=" + core.getProgress()
                + "/" + core.getRecipeTicks() + " status=" + core.getStatus());

        // D3 跑完 3 个配方（raw_iron x2 -> 1000 mB iron/个 = 2000 mB；raw_copper x1 -> 1000 mB copper；合计 3000 mB）
        int guard = 0;
        while ((!core.getActiveItem().isEmpty() || core.countQueue() > 0) && guard++ < 200) {
            core.tickServer(level);
        }
        ok = core.totalFluid() == 3000 && core.getLayerCount() == 2
                && core.layerAmount(0) == 2000 && core.layerFluidId(0) == ironId
                && core.layerAmount(1) == 1000 && core.layerFluidId(1) == copperId
                && core.getEnergy() == 1600 && core.getFuelStack().isEmpty();
        check("mixed_layers_order", ok, "ticks=" + guard + " total=" + core.totalFluid() + " layers=" + layers(core)
                + " energy=" + core.getEnergy() + " fuel=" + core.getFuelStack());

        // D4 菜单数据槽（17 个）与值
        core.tickServer(level); // 队列空 -> IDLE
        ArcFurnaceMenu menu = new ArcFurnaceMenu(0, null, core);
        ok = menu.getDataCount() == 17 && ArcFurnaceBlockEntity.DATA_COUNT == 17 && menu.getSlotCount() == 1
                && menu.getData() == core
                && menu.getEnergy() == 1600 && menu.getEnergyCap() == MineralConfig.SMELTERY_BUFFER.get()
                && menu.getFluidTotal() == 3000 && menu.getFluidCap() == core.getCapacityValue()
                && menu.getLayerCount() == 2
                && menu.getLayerFluidId(0) == ironId && menu.getLayerAmount(0) == 2000
                && menu.getLayerFluidId(1) == copperId && menu.getLayerAmount(1) == 1000
                && menu.getLayerFluidId(2) == -1 && menu.getLayerAmount(2) == 0
                && menu.getQueueCount() == 0 && menu.getStatus() == ArcFurnaceBlockEntity.STATUS_IDLE
                && menu.getProgress() == 0 && menu.getRecipeTicks() == 0
                && menu.getBurnTime() == 0 && menu.getBurnTotal() == 0
                && menu.getDataInt(ArcFurnaceBlockEntity.DATA_ENERGY) == 1600;
        ArcFurnaceMenu clientMenu = new ArcFurnaceMenu(0, null);
        ok = ok && clientMenu.getDataCount() == 17 && clientMenu.getEnergy() == 0 && clientMenu.getSlotCount() == 1
                && clientMenu.getFluidTotal() == 0;
        check("menu_data_slots", ok, "dataCount=" + menu.getDataCount() + " slots=" + menu.getSlotCount()
                + " energy=" + menu.getEnergy() + " fluid=" + menu.getFluidTotal() + "/" + menu.getFluidCap()
                + " status=" + menu.getStatus());

        // D5 出液口 FluidHolder：自底层按层序抽取（新单位：底层铁 2000 mB，铜 1000 mB）
        FluidHolder holder = outPart;
        FluidStack peek = holder.getFluid(0);
        ok = holder.getTankCount() == 1 && peek.getAmount() == 2000
                && BuiltInRegistries.FLUID.getId(peek.getFluid()) == ironId
                && holder.getCapacity(0) == core.getCapacityValue()
                && holder.canDrain(0) && !holder.canFill(0, new FluidStack(MineralFluids.MOLTEN_COPPER.get(), 100))
                && holder.fill(0, new FluidStack(MineralFluids.MOLTEN_COPPER.get(), 100), true) == 0;
        FluidStack sim = holder.drain(0, 1500, true);
        ok = ok && sim.getAmount() == 1500 && BuiltInRegistries.FLUID.getId(sim.getFluid()) == ironId
                && core.totalFluid() == 3000 && core.layerAmount(0) == 2000;
        FluidStack take1 = holder.drain(0, 1500, false);
        ok = ok && take1.getAmount() == 1500 && core.layerAmount(0) == 500 && core.getLayerCount() == 2;
        FluidStack take2 = holder.drain(0, 10000, false);
        ok = ok && take2.getAmount() == 500 && BuiltInRegistries.FLUID.getId(take2.getFluid()) == ironId
                && core.getLayerCount() == 1 && core.layerAmount(0) == 1000
                && core.layerFluidId(0) == copperId;
        FluidStack take3 = holder.drain(0, 10000, false);
        ok = ok && take3.getAmount() == 1000 && BuiltInRegistries.FLUID.getId(take3.getFluid()) == copperId
                && core.getLayerCount() == 0 && core.totalFluid() == 0 && !holder.canDrain(0) && holder.getFluid(0).isEmpty();
        check("output_fluid_holder_drain", ok, "peek=2000 iron; drain1500 -> iron500|copper1000; drain500 -> copper1000; drain1000 -> empty");

        // ================= E. 无能源 -> NO_POWER；燃料供能 =================
        core.setEnergyForTest(0);
        ItemStack iron1 = new ItemStack(Items.RAW_IRON, 1);
        core.insertQueue(level, iron1);
        core.tickServer(level);
        ok = core.getStatus() == ArcFurnaceBlockEntity.STATUS_NO_POWER && core.getActiveItem().is(Items.RAW_IRON)
                && core.getProgress() == 0 && core.totalFluid() == 0 && core.getEnergy() == 0 && core.getFuelStack().isEmpty();
        check("status_no_power", ok, "status=" + core.getStatus() + " active=" + core.getActiveItem().getItem()
                + " progress=" + core.getProgress());

        int burn = level.fuelValues().burnDuration(new ItemStack(Items.COAL));
        core.getFuelContainer().setItem(0, new ItemStack(Items.COAL, 1));
        guard = 0;
        while ((!core.getActiveItem().isEmpty() || core.countQueue() > 0) && guard++ < 100) {
            core.tickServer(level);
        }
        ok = burn > 0 && core.totalFluid() == 1000 && core.getLayerCount() == 1 && core.layerAmount(0) == 1000
                && core.layerFluidId(0) == ironId
                && core.getBurnTotal() == burn && core.getBurnTime() == burn - 20
                && core.getFuelStack().isEmpty() && core.getEnergy() == 0;
        check("fuel_fallback", ok, "coalBurn=" + burn + " burnTime=" + core.getBurnTime() + "/" + core.getBurnTotal()
                + " total=" + core.totalFluid() + " ticks=" + guard);

        // ================= F. 红石暂停 =================
        core.insertQueue(level, new ItemStack(Items.RAW_IRON, 2));
        core.getFuelContainer().setItem(0, new ItemStack(Items.COAL, 1));
        BlockPos redstonePos = g.arc.above();
        place(level, redstonePos, Blocks.REDSTONE_BLOCK.defaultBlockState());
        for (int i = 0; i < 5; i++) {
            core.tickServer(level);
        }
        ok = core.getStatus() == ArcFurnaceBlockEntity.STATUS_PAUSED && core.getProgress() == 0
                && core.getActiveItem().isEmpty() && core.countQueue() == 1 && core.getQueueStack(0).getCount() == 2
                && core.totalFluid() == 1000 && core.getFuelStack().getCount() == 1 && core.getBurnTime() == burn - 20;
        check("redstone_pause", ok, "paused status=" + core.getStatus() + " progress=" + core.getProgress()
                + " queue=" + core.countQueue() + " total=" + core.totalFluid() + " burnTime=" + core.getBurnTime());

        place(level, redstonePos, Blocks.AIR.defaultBlockState());
        guard = 0;
        while ((!core.getActiveItem().isEmpty() || core.countQueue() > 0) && guard++ < 100) {
            core.tickServer(level);
        }
        ok = core.totalFluid() == 3000 && core.getLayerCount() == 1 && core.layerAmount(0) == 3000
                && core.layerFluidId(0) == ironId
                && core.getBurnTime() == burn - 60 && core.getStatus() == ArcFurnaceBlockEntity.STATUS_WORKING
                && core.getFuelStack().getCount() == 1;
        check("redstone_resume", ok, "ticks=" + guard + " total=" + core.totalFluid() + " layers=" + layers(core)
                + " burnTime=" + core.getBurnTime() + " status=" + core.getStatus());

        // ================= G. 满液阻塞（容量 10000 = 1 桶） =================
        core.addLayer(MineralFluids.MOLTEN_COPPER.get(), 7000); // 3000 iron + 7000 copper = 10000 = capacity
        core.insertQueue(level, new ItemStack(Items.RAW_IRON, 1));
        for (int i = 0; i < 3; i++) {
            core.tickServer(level);
        }
        ok = core.getCapacityValue() == 10000 && core.totalFluid() == 10000
                && core.getStatus() == ArcFurnaceBlockEntity.STATUS_TANK_FULL
                && core.countQueue() == 1 && core.getQueueStack(0).getCount() == 1 && core.getActiveItem().isEmpty()
                && core.getLayerCount() == 2 && core.layerAmount(0) == 3000 && core.layerAmount(1) == 7000
                && core.layerFluidId(1) == copperId;
        check("tank_full_blocks", ok, "total=" + core.totalFluid() + "/" + core.getCapacityValue() + " status=" + core.getStatus()
                + " layers=" + layers(core) + " queue=" + core.countQueue());

        // ================= H. 满桶底物 = 10 锭等价金属：1 桶(10000 mB) ÷ 1000 mB/锭 = 10 锭 =================
        Furnace h = build(level, x, y, z, 3, 1, true);
        ArcFurnaceBlockEntity bucketCore = h.core;
        if (bucketCore == null || !bucketCore.refreshStructure(level)) {
            check("bucket_10000mb_equals_10_ingots", false, "core missing or structure invalid");
            return;
        }
        // 投 10 个粗铁：按新单位每个粗铁熔出 1000 mB → 10000 mB，正好 1 桶
        bucketCore.getFuelContainer().setItem(0, new ItemStack(Items.COAL, 2));
        bucketCore.insertQueue(level, new ItemStack(Items.RAW_IRON, 10));
        guard = 0;
        while ((!bucketCore.getActiveItem().isEmpty() || bucketCore.countQueue() > 0) && guard++ < 400) {
            bucketCore.tickServer(level);
        }
        ok = bucketCore.totalFluid() == 10000
                && bucketCore.getLayerCount() == 1 && bucketCore.layerAmount(0) == 10000
                && bucketCore.layerFluidId(0) == ironId
                && bucketCore.getCapacityValue() == 10000
                && bucketCore.totalFluid() / 1000 == 10;
        check("bucket_10000mb_equals_10_ingots", ok,
                "raw_iron×10 -> total=" + bucketCore.totalFluid() + " mB (= " + (bucketCore.totalFluid() / 1000) + " ingots)");
        // 满桶可从出液口整桶抽走（10000 mB），抽后归零
        FluidHolder bucketOut = (FluidHolder) level.getBlockEntity(h.output);
        FluidStack wholeBucket = bucketOut == null ? FluidStack.EMPTY : bucketOut.drain(0, 10000, false);
        ok = wholeBucket.getAmount() == 10000
                && BuiltInRegistries.FLUID.getId(wholeBucket.getFluid()) == ironId
                && bucketCore.totalFluid() == 0 && bucketCore.getLayerCount() == 0;
        check("bucket_drain_whole_10000mb", ok,
                "drained=" + wholeBucket.getAmount() + " mB, remaining=" + bucketCore.totalFluid());
        // 关键语义：1 熔融铁桶（10000 mB）= 10 锭（1 锭 = 1000 mB）
        ok = wholeBucket.getAmount() == 10000 && wholeBucket.getAmount() / 1000 == 10 && 10 * 1000 == 10000;
        check("bucket_equals_10_ingots", ok,
                "bucket=" + wholeBucket.getAmount() + " mB = " + (wholeBucket.getAmount() / 1000) + " ingots (1000 mB/ingot)");
    }

    // ------------------------------------------------------------------
    // 搭炉 / 清场
    // ------------------------------------------------------------------

    private static Furnace build(ServerLevel level, int x, int y, int z, int n, int h, boolean arcOnTop) {
        clear(level, x, y, z);
        Furnace f = new Furnace();
        f.x = x;
        f.y = y;
        f.z = z;
        f.n = n;
        f.h = h;
        BlockState base = MineralBlocks.ARC_FURNACE_BASE.get().defaultBlockState();
        BlockState wall = MineralBlocks.ARC_FURNACE_WALL.get().defaultBlockState();
        for (int dx = 0; dx < n; dx++) {
            for (int dz = 0; dz < n; dz++) {
                place(level, new BlockPos(x + dx, y, z + dz), base);
            }
        }
        for (int dy = 1; dy <= h; dy++) {
            for (int dx = 0; dx < n; dx++) {
                for (int dz = 0; dz < n; dz++) {
                    if (dx != 0 && dx != n - 1 && dz != 0 && dz != n - 1) continue;
                    place(level, new BlockPos(x + dx, y + dy, z + dz), wall);
                }
            }
        }
        f.input = new BlockPos(x, y + 1, z + n / 2);
        f.output = new BlockPos(x + n - 1, y + 1, z + n / 2);
        f.power = new BlockPos(x + n / 2, y + 1, z + n - 1);
        f.arc = new BlockPos(x + n / 2, arcOnTop ? y + h : y + 1, z);
        place(level, f.input, MineralBlocks.ARC_FURNACE_INPUT.get().defaultBlockState());
        place(level, f.output, MineralBlocks.ARC_FURNACE_OUTPUT.get().defaultBlockState());
        place(level, f.power, MineralBlocks.ARC_FURNACE_POWER.get().defaultBlockState());
        place(level, f.arc, MineralBlocks.ARC_FURNACE_ARC.get().defaultBlockState());
        if (level.getBlockEntity(f.arc) instanceof ArcFurnaceBlockEntity core) {
            f.core = core;
        }
        return f;
    }

    /** 清空测试区：x-1..x+7, y-1..y+8, z-1..z+7。 */
    private static void clear(ServerLevel level, int x, int y, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= 7; dx++) {
            for (int dy = -1; dy <= 8; dy++) {
                for (int dz = -1; dz <= 7; dz++) {
                    m.set(x + dx, y + dy, z + dz);
                    if (!level.getBlockState(m).isAir()) {
                        level.setBlock(m, Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
        }
    }

    private static void place(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, 3);
    }

    // ------------------------------------------------------------------
    // 日志 / 描述
    // ------------------------------------------------------------------

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            passed++;
            MineralIndustryMod.LOGGER.info("{} PASS {}{} - {}", TAG, PREFIX, name, detail);
        } else {
            failed++;
            MineralIndustryMod.LOGGER.error("{} FAIL {}{} - {}", TAG, PREFIX, name, detail);
        }
    }

    private static String describe(ArcFurnaceBlockEntity core) {
        if (core == null) return "coreBE=null";
        return "valid=" + core.isStructureValid() + " n=" + core.getN() + " h=" + core.getH()
                + " origin=(" + core.getX0() + "," + core.getY0() + "," + core.getZ0() + ") cap=" + core.getCapacityValue()
                + " status=" + core.getStatus();
    }

    private static String layers(ArcFurnaceBlockEntity core) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < core.getLayerCount(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(core.layerFluidId(i)).append(':').append(core.layerAmount(i));
        }
        return sb.append(']').toString();
    }
}
