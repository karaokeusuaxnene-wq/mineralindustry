package com.toolkit.mineralindustry.selftest;

import com.toolkit.mineralindustry.MineralBlocks;
import com.toolkit.mineralindustry.MineralConfig;
import com.toolkit.mineralindustry.MineralFluids;
import com.toolkit.mineralindustry.MineralIndustryMod;
import com.toolkit.mineralindustry.MineralItems;
import com.toolkit.mineralindustry.block.HotPipeBlock;
import com.toolkit.mineralindustry.block.HotPipeBlockEntity;
import com.toolkit.mineralindustry.block.PressLaunderBlock;
import com.toolkit.mineralindustry.block.PressLaunderBlockEntity;
import com.toolkit.mineralindustry.block.PressMoldBlockEntity;
import com.toolkit.mineralindustry.block.PressPowerBlock;
import com.toolkit.mineralindustry.block.PressPowerBlockEntity;
import com.toolkit.mineralindustry.block.PressWaterBlockEntity;
import com.toolkit.mineralindustry.menu.PressPowerMenu;
import com.toolkit.mineralindustry.recipe.PressingRecipe;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 冲压机（2×2×2 多方块）世界内无头自测。
 *
 * <p>日志格式：{@code [MI_SELFTEST] PASS press/<name>} / {@code [MI_SELFTEST] FAIL press/<name>: detail}。
 * 直接手动调用 {@code PressPowerBlockEntity.serverTick} 驱动 tick，不依赖世界 tick 次数，结果确定。</p>
 *
 * <p>默认布局（主控在最小角）：power=(x,y,z)、launder=(x+1,y,z)、water=(x,y,z+1)、mold=(x+1,y,z+1)，
 * 顶层 4 格为 press_casing。结构校验本身不依赖方向/位置，主控可在 2×2×2 的任意角（见 structure_any_corner）。</p>
 */
public final class PressSelfTest {
    private static final String TAG = "[MI_SELFTEST]";

    private static int passed;
    private static int failed;

    private PressSelfTest() {
    }

    // ============================================================ 公共辅助（也给 lead / pipe 复用）

    /** 搭一台完整冲压机（主控在最小角），返回主控坐标。调用方负责先清场。 */
    public static BlockPos buildPress(ServerLevel level, int x, int y, int z) {
        BlockPos powerPos = new BlockPos(x, y, z);
        level.setBlock(powerPos, MineralBlocks.PRESS_POWER.get().defaultBlockState(), 3);
        level.setBlock(launderPos(powerPos), MineralBlocks.PRESS_LAUNDER.get().defaultBlockState(), 3);
        level.setBlock(waterPos(powerPos), MineralBlocks.PRESS_WATER.get().defaultBlockState(), 3);
        level.setBlock(moldPos(powerPos), MineralBlocks.PRESS_MOLD.get().defaultBlockState(), 3);
        level.setBlock(casingPos(powerPos, 0), MineralBlocks.PRESS_CASING.get().defaultBlockState(), 3);
        level.setBlock(casingPos(powerPos, 1), MineralBlocks.PRESS_CASING.get().defaultBlockState(), 3);
        level.setBlock(casingPos(powerPos, 2), MineralBlocks.PRESS_CASING.get().defaultBlockState(), 3);
        level.setBlock(casingPos(powerPos, 3), MineralBlocks.PRESS_CASING.get().defaultBlockState(), 3);
        return powerPos;
    }

    /** 默认布局：导流槽在主控东侧（+X）。 */
    public static BlockPos launderPos(BlockPos powerPos) {
        return powerPos.offset(1, 0, 0);
    }

    /** 默认布局：水槽在主控南侧（+Z）。 */
    public static BlockPos waterPos(BlockPos powerPos) {
        return powerPos.offset(0, 0, 1);
    }

    /** 默认布局：模板槽在 (x+1, y, z+1)。 */
    public static BlockPos moldPos(BlockPos powerPos) {
        return powerPos.offset(1, 0, 1);
    }

    /** 顶层 4 格外壳：0=(x,y+1,z) 1=(x+1,y+1,z) 2=(x,y+1,z+1) 3=(x+1,y+1,z+1)。 */
    public static BlockPos casingPos(BlockPos powerPos, int index) {
        return switch (index & 3) {
            case 0 -> powerPos.offset(0, 1, 0);
            case 1 -> powerPos.offset(1, 1, 0);
            case 2 -> powerPos.offset(0, 1, 1);
            default -> powerPos.offset(1, 1, 1);
        };
    }

    // ============================================================ 自测入口

    /** 冲压机模块自测（结构 / 液体 / 模具 / 桶交互 / 15 条配方 / 工况 / 比较器 / 菜单）。 */
    public static void run(ServerLevel level, int x, int y, int z) {
        passed = 0;
        failed = 0;
        try {
            runStructureTests(level, x, y, z);
            runPartRuleTests(level, x, y, z);
            runMachineTests(level, x, y, z);
        } catch (Throwable t) {
            failed++;
            MineralIndustryMod.LOGGER.error("{} FAIL press/exception: {}", TAG, t.toString(), t);
        } finally {
            try {
                clearArea(level, x - 1, y - 1, z - 1, x + 5, y + 2, z + 3);
            } catch (Throwable ignored) {
                // 清场失败不影响自测结论
            }
            MineralIndustryMod.LOGGER.info("{} press summary: {} passed, {} failed", TAG, passed, failed);
        }
    }

    /**
     * 管道模块的「冲压侧」集成自测：在 (x,y,z) 东侧搭一台真冲压机，紧贴导流槽东侧放 1 根真高温管道，
     * 用注入的 TestFluidHolder 作熔融铁源，验证管道把金属液送进真导流槽（launder 接收管道来液），
     * 再用管道送来的金属液跑完一次冲压循环。管道本体规则由 pipe 的 selfTest / pipe-core 覆盖，这里不重复调用。
     * 不向调用方抛异常。
     */
    public static void runPipe(ServerLevel level, int x, int y, int z) {
        passed = 0;
        failed = 0;
        int px = x + 6;
        int py = y;
        int pz = z;
        try {
            HotPipeBlockEntity.clearTestHolders();
            clearArea(level, px - 1, py - 1, pz - 1, px + 4, py + 2, pz + 3);

            BlockPos powerPos = buildPress(level, px, py, pz);
            BlockPos launderPos = launderPos(powerPos);
            BlockPos waterPos = waterPos(powerPos);
            BlockPos moldPos = moldPos(powerPos);
            BlockPos pipePos = powerPos.offset(2, 0, 0); // 紧贴 launder(offset(1,0,0)) 东侧，正交相邻
            BlockPos srcPos = pipePos.offset(1, 0, 0);   // 管道东侧，注入源

            level.setBlock(pipePos, HotPipeBlock.withConnections(MineralBlocks.HOT_PIPE.get().defaultBlockState(), level, pipePos), 3);
            // 放完后再刷新一次连接（相邻方块已就位）
            level.setBlock(pipePos, HotPipeBlock.withConnections(level.getBlockState(pipePos), level, pipePos), 2);

            PressPowerBlockEntity be = powerAt(level, powerPos);
            PressLaunderBlockEntity launder = launderAt(level, launderPos);
            PressWaterBlockEntity water = waterAt(level, waterPos);
            PressMoldBlockEntity mold = moldAt(level, moldPos);
            if (be == null || launder == null || water == null || mold == null) {
                check("press/pipe_setup", false, "press part BE missing");
                return;
            }
            tickN(level, powerPos, 1);
            check("press/pipe_press_valid", be.isStructureValid(), "press structure not valid after build");

            // 源：10000 mB（1 桶）熔融铁注入在管道东侧；launder 是真实 FluidHolder 汇
            int rate = MineralConfig.HOT_PIPE_RATE.get();
            HotPipeBlockEntity.TestFluidHolder src = new HotPipeBlockEntity.TestFluidHolder(
                    new FluidStack(MineralFluids.MOLTEN_IRON.get(), 10000), true, 40000);
            HotPipeBlockEntity.injectTestSource(srcPos, src);

            int first = HotPipeBlockEntity.tickAt(level, pipePos);
            int expectFirst = Math.min(rate, 10000);
            check("press/pipe_rate_first_tick", first == expectFirst && launder.getFluid(0).getAmount() == expectFirst
                            && launder.getFluid(0).getFluid() == MineralFluids.MOLTEN_IRON.get(),
                    "first=" + first + " expect=" + expectFirst + " launder=" + launder.getFluid(0).getAmount());

            int moved = first;
            for (int i = 0; i < 64 && !src.getFluid(0).isEmpty(); i++) {
                moved += HotPipeBlockEntity.tickAt(level, pipePos);
            }
            check("press/pipe_feed_launder", moved == 10000 && src.getFluid(0).isEmpty()
                            && launder.getFluid(0).getAmount() == 10000
                            && launder.getFluid(0).getFluid() == MineralFluids.MOLTEN_IRON.get()
                            && !launder.canDrain(0) && launder.drain(0, 10000, false).isEmpty(),
                    "moved=" + moved + " src=" + src.getFluid(0).getAmount() + " launder=" + launder.getFluid(0).getAmount());

            // 用管道送来的金属液跑一轮冲压
            PressingRecipe recipe = findPressing(level, MineralItems.MOLD_INGOT.get(), MineralFluids.MOLTEN_IRON.get());
            if (recipe == null) {
                check("press/pipe_press_cycle", false, "iron ingot pressing recipe missing");
                return;
            }
            water.fill(0, new FluidStack(Fluids.WATER, 40000), false);
            mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
            be.energy = 0L;
            be.acceptEnergy(be.getMaxEnergyStored());
            long e0 = be.energy;

            tickN(level, powerPos, 1);
            boolean started = be.hasActiveRecipe() && be.status == PressPowerBlockEntity.STATUS_RUNNING
                    && launder.getFluid(0).getAmount() == 10000 - recipe.metal()
                    && water.getFluid(0).getAmount() == 40000 - recipe.water();
            check("press/pipe_press_start", started,
                    "status=" + be.status + " active=" + be.hasActiveRecipe()
                            + " launder=" + launder.getFluid(0).getAmount() + " water=" + water.getFluid(0).getAmount());

            tickN(level, powerPos, Math.max(1, recipe.ticks()));
            ItemStack out = be.getItem(PressPowerBlockEntity.SLOT_OUTPUT);
            long expectEnergy = e0 - (long) Math.max(1, recipe.ticks()) * recipe.euPerTick();
            check("press/pipe_press_cycle",
                    !be.hasActiveRecipe() && ItemStack.isSameItemSameComponents(out, recipe.result())
                            && out.getCount() == recipe.result().getCount()
                            && be.energy == expectEnergy
                            && launder.getFluid(0).getAmount() == 10000 - recipe.metal()
                            && water.getFluid(0).getAmount() == 40000 - recipe.water(),
                    "out=" + out + " active=" + be.hasActiveRecipe() + " energy=" + be.energy + " expectEnergy="
                            + expectEnergy + " launder=" + launder.getFluid(0).getAmount() + " water=" + water.getFluid(0).getAmount());
        } catch (Throwable t) {
            failed++;
            MineralIndustryMod.LOGGER.error("{} FAIL press/pipe_exception: {}", TAG, t.toString(), t);
        } finally {
            try {
                HotPipeBlockEntity.clearTestHolders();
            } catch (Throwable ignored) {
                // ignore
            }
            try {
                clearArea(level, px - 1, py - 1, pz - 1, px + 4, py + 2, pz + 3);
            } catch (Throwable ignored) {
                // ignore
            }
            MineralIndustryMod.LOGGER.info("{} press-pipe summary: {} passed, {} failed", TAG, passed, failed);
        }
    }

    // ============================================================ A. 结构校验

    private static void runStructureTests(ServerLevel level, int x, int y, int z) {
        BlockPos powerPos = new BlockPos(x, y, z);
        BlockPos launderPos = launderPos(powerPos);
        BlockPos waterPos = waterPos(powerPos);

        clearArea(level, x - 1, y - 1, z - 1, x + 5, y + 2, z + 3);
        buildPress(level, x, y, z);
        PressPowerBlockEntity be = powerAt(level, powerPos);
        if (be == null) {
            check("press/structure_valid", false, "press_power BE missing after build");
            return;
        }
        tickN(level, powerPos, 1);
        check("press/structure_valid", be.isStructureValid() && be.status == PressPowerBlockEntity.STATUS_NO_MOLD,
                "valid=" + be.isStructureValid() + " status=" + be.status);

        // 缺一块外壳 → INVALID，且不再请求 EU；补回 → 恢复
        BlockPos casingTop = new BlockPos(x, y + 1, z);
        level.setBlock(casingTop, Blocks.AIR.defaultBlockState(), 3);
        tickN(level, powerPos, 1);
        check("press/structure_missing_part",
                !be.isStructureValid() && be.status == PressPowerBlockEntity.STATUS_INVALID && be.getPullRequest() == 0L,
                "valid=" + be.isStructureValid() + " status=" + be.status + " req=" + be.getPullRequest());
        level.setBlock(casingTop, MineralBlocks.PRESS_CASING.get().defaultBlockState(), 3);
        tickN(level, powerPos, 1);
        check("press/structure_restored", be.isStructureValid() && be.status == PressPowerBlockEntity.STATUS_NO_MOLD,
                "valid=" + be.isStructureValid() + " status=" + be.status);

        // 异物（石头）替代外壳 → INVALID
        level.setBlock(casingTop, Blocks.STONE.defaultBlockState(), 3);
        tickN(level, powerPos, 1);
        check("press/structure_wrong_block", !be.isStructureValid() && be.status == PressPowerBlockEntity.STATUS_INVALID,
                "valid=" + be.isStructureValid() + " status=" + be.status);
        level.setBlock(casingTop, MineralBlocks.PRESS_CASING.get().defaultBlockState(), 3);
        tickN(level, powerPos, 1);
        check("press/structure_wrong_block_restored", be.isStructureValid(), "valid=" + be.isStructureValid());

        // 数量不对：水槽位置换成外壳（外壳 5、水 0）→ INVALID
        level.setBlock(waterPos, MineralBlocks.PRESS_CASING.get().defaultBlockState(), 3);
        tickN(level, powerPos, 1);
        check("press/structure_wrong_counts", !be.isStructureValid() && be.status == PressPowerBlockEntity.STATUS_INVALID,
                "valid=" + be.isStructureValid() + " status=" + be.status);
        level.setBlock(waterPos, MineralBlocks.PRESS_WATER.get().defaultBlockState(), 3);
        tickN(level, powerPos, 1);
        check("press/structure_wrong_counts_restored", be.isStructureValid(), "valid=" + be.isStructureValid());

        // 两个主控 → 双方都 INVALID
        BlockPos extraPowerPos = new BlockPos(x + 1, y + 1, z + 1);
        level.setBlock(extraPowerPos, MineralBlocks.PRESS_POWER.get().defaultBlockState(), 3);
        tickN(level, powerPos, 1);
        PressPowerBlockEntity be2 = powerAt(level, extraPowerPos);
        boolean be2Invalid = be2 != null;
        if (be2 != null) {
            tickN(level, extraPowerPos, 1);
            be2Invalid = !be2.isStructureValid() && be2.status == PressPowerBlockEntity.STATUS_INVALID;
        }
        check("press/structure_two_powers",
                !be.isStructureValid() && be.status == PressPowerBlockEntity.STATUS_INVALID && be2Invalid,
                "be1valid=" + be.isStructureValid() + " be1status=" + be.status + " be2invalid=" + be2Invalid);
        level.setBlock(extraPowerPos, MineralBlocks.PRESS_CASING.get().defaultBlockState(), 3);
        tickN(level, powerPos, 1);
        check("press/structure_two_powers_restored", be.isStructureValid(), "valid=" + be.isStructureValid());

        // 主控可在任意角：第二台把主控放在 (bx+1, by, bz+1) 角
        int bx = x + 3;
        int by = y;
        int bz = z;
        BlockPos bPower = new BlockPos(bx + 1, by, bz + 1);
        BlockPos bLaunder = new BlockPos(bx, by, bz + 1);
        BlockPos bWater = new BlockPos(bx + 1, by, bz);
        BlockPos bMold = new BlockPos(bx, by, bz);
        level.setBlock(bPower, MineralBlocks.PRESS_POWER.get().defaultBlockState(), 3);
        level.setBlock(bLaunder, MineralBlocks.PRESS_LAUNDER.get().defaultBlockState(), 3);
        level.setBlock(bWater, MineralBlocks.PRESS_WATER.get().defaultBlockState(), 3);
        level.setBlock(bMold, MineralBlocks.PRESS_MOLD.get().defaultBlockState(), 3);
        for (int dx = 0; dx < 2; dx++) {
            for (int dz = 0; dz < 2; dz++) {
                level.setBlock(new BlockPos(bx + dx, by + 1, bz + dz), MineralBlocks.PRESS_CASING.get().defaultBlockState(), 3);
            }
        }
        PressPowerBlockEntity beB = powerAt(level, bPower);
        tickN(level, bPower, 1);
        boolean validB = beB != null && beB.isStructureValid() && beB.status == PressPowerBlockEntity.STATUS_NO_MOLD;
        boolean runningB = false;
        if (beB != null) {
            PressLaunderBlockEntity lB = launderAt(level, bLaunder);
            PressWaterBlockEntity wB = waterAt(level, bWater);
            PressMoldBlockEntity mB = moldAt(level, bMold);
            if (lB != null && wB != null && mB != null) {
                lB.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 10000), false);
                wB.fill(0, new FluidStack(Fluids.WATER, 10000), false);
                mB.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
                tickN(level, bPower, 1);
                runningB = beB.status == PressPowerBlockEntity.STATUS_RUNNING && beB.hasActiveRecipe();
            }
        }
        check("press/structure_any_corner", validB && runningB, "valid=" + validB + " running=" + runningB
                + " status=" + (beB == null ? "null" : String.valueOf(beB.status)));

        // A 机不受 B 机影响（间隔 1 格 x=30）
        tickN(level, powerPos, 1);
        check("press/structure_independent", be.isStructureValid(), "A invalid while B present");
    }

    // ============================================================ B. 部件规则（独立摆放，不搭结构）

    private static void runPartRuleTests(ServerLevel level, int x, int y, int z) {
        clearArea(level, x - 1, y - 1, z - 1, x + 5, y + 2, z + 3);
        int capM = MineralConfig.PRESS_MOLTEN_CAPACITY.get();
        int capW = MineralConfig.PRESS_WATER_CAPACITY.get();

        // ---- 导流槽 ----
        BlockPos lPos = new BlockPos(x, y, z);
        level.setBlock(lPos, MineralBlocks.PRESS_LAUNDER.get().defaultBlockState(), 3);
        PressLaunderBlockEntity launder = launderAt(level, lPos);
        if (launder == null) {
            check("press/launder_be", false, "launder BE missing");
            return;
        }
        check("press/launder_config",
                capM == 40000 && launder.capacity() == capM && launder.getTankCount() == 1 && launder.getCapacity(0) == capM,
                "capM=" + capM + " capacity=" + launder.capacity() + " tanks=" + launder.getTankCount());

        int f1 = launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 10000), false);
        check("press/launder_fill_iron",
                f1 == 10000 && launder.getFluid(0).getAmount() == 10000
                        && launder.getFluid(0).getFluid() == MineralFluids.MOLTEN_IRON.get(),
                "filled=" + f1 + " fluid=" + launder.getFluid(0));
        check("press/launder_lit_on_fill", level.getBlockState(lPos).getValue(PressLaunderBlock.LIT),
                "lit=" + level.getBlockState(lPos).getValue(PressLaunderBlock.LIT));

        // 异种金属拒收（空或同种才收）
        int f2 = launder.fill(0, new FluidStack(MineralFluids.MOLTEN_COPPER.get(), 5000), false);
        check("press/launder_reject_other_metal",
                f2 == 0 && launder.getFluid(0).getAmount() == 10000
                        && launder.getFluid(0).getFluid() == MineralFluids.MOLTEN_IRON.get(),
                "filled=" + f2 + " fluid=" + launder.getFluid(0));

        // 同种可继续加
        int f3 = launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 5000), false);
        check("press/launder_fill_same_metal", f3 == 5000 && launder.getFluid(0).getAmount() == 15000,
                "filled=" + f3 + " amount=" + launder.getFluid(0).getAmount());

        // 水 / 其它流体拒收
        int f4 = launder.fill(0, new FluidStack(Fluids.WATER, 10000), false);
        check("press/launder_reject_water", f4 == 0 && launder.getFluid(0).getAmount() == 15000,
                "filled=" + f4 + " amount=" + launder.getFluid(0).getAmount());

        // 只进不出
        boolean cd = launder.canDrain(0);
        FluidStack dr = launder.drain(0, 10000, false);
        check("press/launder_can_drain_false",
                !cd && dr.isEmpty() && launder.getFluid(0).getAmount() == 15000,
                "canDrain=" + cd + " drained=" + dr + " amount=" + launder.getFluid(0).getAmount());

        // 容量上限
        int f5 = launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 100000), false);
        check("press/launder_capacity_cap",
                f5 == capM - 15000 && launder.getFluid(0).getAmount() == capM
                        && launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 1), false) == 0,
                "filled=" + f5 + " amount=" + launder.getFluid(0).getAmount());

        // 内部消耗 + 空罐灭灯
        int c1 = launder.consumeMolten(7000);
        check("press/launder_consume", c1 == 7000 && launder.getFluid(0).getAmount() == capM - 7000,
                "consumed=" + c1 + " amount=" + launder.getFluid(0).getAmount());
        launder.consumeMolten(capM);
        check("press/launder_consume_all_empty_lit",
                launder.getFluid(0).isEmpty() && !level.getBlockState(lPos).getValue(PressLaunderBlock.LIT),
                "amount=" + launder.getFluid(0).getAmount() + " lit=" + level.getBlockState(lPos).getValue(PressLaunderBlock.LIT));

        // ---- 水槽 ----
        BlockPos wPos = new BlockPos(x + 2, y, z);
        level.setBlock(wPos, MineralBlocks.PRESS_WATER.get().defaultBlockState(), 3);
        PressWaterBlockEntity water = waterAt(level, wPos);
        if (water == null) {
            check("press/water_be", false, "water BE missing");
            return;
        }
        check("press/water_config",
                capW == 40000 && water.capacity() == capW && water.getTankCount() == 1 && water.getCapacity(0) == capW,
                "capW=" + capW + " capacity=" + water.capacity());
        int w1 = water.fill(0, new FluidStack(Fluids.WATER, 10000), false);
        check("press/water_fill",
                w1 == 10000 && water.getFluid(0).getFluid() == Fluids.WATER && water.getFluid(0).getAmount() == 10000,
                "filled=" + w1 + " fluid=" + water.getFluid(0));
        int w2 = water.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 10000), false);
        int w3 = water.fill(0, new FluidStack(Fluids.LAVA, 10000), false);
        check("press/water_reject_non_water", w2 == 0 && w3 == 0 && water.getFluid(0).getAmount() == 10000,
                "metal=" + w2 + " lava=" + w3 + " amount=" + water.getFluid(0).getAmount());
        boolean wcd = water.canDrain(0);
        FluidStack wdr = water.drain(0, 10000, false);
        check("press/water_can_drain_false",
                !wcd && wdr.isEmpty() && water.getFluid(0).getAmount() == 10000,
                "canDrain=" + wcd + " drained=" + wdr + " amount=" + water.getFluid(0).getAmount());
        int w4 = water.fill(0, new FluidStack(Fluids.WATER, 100000), false);
        check("press/water_capacity_cap",
                w4 == capW - 10000 && water.getFluid(0).getAmount() == capW
                        && water.fill(0, new FluidStack(Fluids.WATER, 1), false) == 0,
                "filled=" + w4 + " amount=" + water.getFluid(0).getAmount());
        check("press/water_consume",
                water.consumeWater(10000) == 10000 && water.getFluid(0).getAmount() == capW - 10000,
                "amount=" + water.getFluid(0).getAmount());
        water.consumeWater(Integer.MAX_VALUE);

        // ---- 模板槽 ----
        BlockPos mPos = new BlockPos(x + 4, y, z);
        level.setBlock(mPos, MineralBlocks.PRESS_MOLD.get().defaultBlockState(), 3);
        PressMoldBlockEntity mold = moldAt(level, mPos);
        if (mold == null) {
            check("press/mold_be", false, "mold BE missing");
            return;
        }
        check("press/mold_config", mold.getContainerSize() == 1 && mold.getMaxStackSize() == 64,
                "size=" + mold.getContainerSize() + " maxStack=" + mold.getMaxStackSize());

        Item[] moldItems = {
                MineralItems.MOLD_INGOT.get(), MineralItems.MOLD_BLOCK.get(), MineralItems.MOLD_PLATE.get(),
                MineralItems.MOLD_ROD.get(), MineralItems.MOLD_GEAR.get()
        };
        boolean allAccept = true;
        boolean allRoundTrip = true;
        for (Item it : moldItems) {
            allAccept &= mold.canPlaceItem(0, new ItemStack(it)) && PressMoldBlockEntity.isMoldItem(new ItemStack(it));
            mold.setItem(0, new ItemStack(it));
            allRoundTrip &= mold.getItem(0).getItem() == it;
            mold.clearContent();
        }
        check("press/mold_accept_molds",
                allAccept && allRoundTrip && mold.isEmpty()
                        && !mold.canPlaceItem(0, new ItemStack(MineralItems.MOLD_BASE.get()))
                        && !mold.canPlaceItem(0, new ItemStack(Items.STONE)),
                "accept=" + allAccept + " roundTrip=" + allRoundTrip);

        mold.setItem(0, new ItemStack(Items.STONE));
        boolean nonMoldRejected = mold.getItem(0).isEmpty();
        mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get(), 100));
        check("press/mold_reject_non_mold_and_clamp",
                nonMoldRejected && mold.getItem(0).getItem() == MineralItems.MOLD_INGOT.get() && mold.getItem(0).getCount() == 64,
                "nonMoldRejected=" + nonMoldRejected + " count=" + mold.getItem(0).getCount());

        // ---- 桶 / 右键交互（FakePlayer 走真实 BlockState.useItemOn / useWithoutItem） ----
        FakePlayer fp = FakePlayerFactory.getMinecraft(level);
        fp.getAbilities().instabuild = false;
        fp.getAbilities().mayBuild = true;
        fp.getInventory().clearContent();

        // 导流槽：熔融铁桶倒入 → 空桶（新单位：1 桶 = 10000 mB）
        InteractionResult r1 = useOn(level, lPos, fp, new ItemStack(MineralFluids.MOLTEN_IRON_BUCKET.get()));
        check("press/launder_bucket_in",
                r1 == InteractionResult.SUCCESS_SERVER && launder.getFluid(0).getAmount() == 10000
                        && fp.getItemInHand(InteractionHand.MAIN_HAND).is(Items.BUCKET),
                "res=" + r1 + " amount=" + launder.getFluid(0).getAmount() + " hand=" + fp.getItemInHand(InteractionHand.MAIN_HAND));
        // 异种金属桶 → 拒（FAIL），手不变，罐不变
        InteractionResult r1b = useOn(level, lPos, fp, new ItemStack(MineralFluids.MOLTEN_COPPER_BUCKET.get()));
        check("press/launder_bucket_reject_other",
                r1b == InteractionResult.FAIL && launder.getFluid(0).getAmount() == 10000
                        && launder.getFluid(0).getFluid() == MineralFluids.MOLTEN_IRON.get()
                        && fp.getItemInHand(InteractionHand.MAIN_HAND).is(MineralFluids.MOLTEN_COPPER_BUCKET.get()),
                "res=" + r1b + " amount=" + launder.getFluid(0).getAmount() + " hand=" + fp.getItemInHand(InteractionHand.MAIN_HAND));
        // 空桶 → 倒出熔融铁桶
        InteractionResult r2 = useOn(level, lPos, fp, new ItemStack(Items.BUCKET));
        check("press/launder_bucket_out",
                r2 == InteractionResult.SUCCESS_SERVER && launder.getFluid(0).isEmpty()
                        && fp.getItemInHand(InteractionHand.MAIN_HAND).is(MineralFluids.MOLTEN_IRON_BUCKET.get()),
                "res=" + r2 + " amount=" + launder.getFluid(0).getAmount() + " hand=" + fp.getItemInHand(InteractionHand.MAIN_HAND));
        // 空罐上用空桶 → FAIL
        InteractionResult r3 = useOn(level, lPos, fp, new ItemStack(Items.BUCKET));
        check("press/launder_bucket_out_empty", r3 == InteractionResult.FAIL
                        && fp.getItemInHand(InteractionHand.MAIN_HAND).is(Items.BUCKET),
                "res=" + r3 + " hand=" + fp.getItemInHand(InteractionHand.MAIN_HAND));

        // 水槽：水桶倒入 → 空桶（1 桶 = 10000 mB）；空桶倒出 → 水桶；<10000 不可倒；熔融桶不进水槽
        water.consumeWater(Integer.MAX_VALUE);
        InteractionResult wr1 = useOn(level, wPos, fp, new ItemStack(Items.WATER_BUCKET));
        check("press/water_bucket_in",
                wr1 == InteractionResult.SUCCESS_SERVER && water.getFluid(0).getAmount() == 10000
                        && water.getFluid(0).getFluid() == Fluids.WATER
                        && fp.getItemInHand(InteractionHand.MAIN_HAND).is(Items.BUCKET),
                "res=" + wr1 + " amount=" + water.getFluid(0).getAmount() + " hand=" + fp.getItemInHand(InteractionHand.MAIN_HAND));
        InteractionResult wr2 = useOn(level, wPos, fp, new ItemStack(Items.BUCKET));
        check("press/water_bucket_out",
                wr2 == InteractionResult.SUCCESS_SERVER && water.getFluid(0).isEmpty()
                        && fp.getItemInHand(InteractionHand.MAIN_HAND).is(Items.WATER_BUCKET),
                "res=" + wr2 + " amount=" + water.getFluid(0).getAmount() + " hand=" + fp.getItemInHand(InteractionHand.MAIN_HAND));
        water.fill(0, new FluidStack(Fluids.WATER, 5000), false);
        InteractionResult wr3 = useOn(level, wPos, fp, new ItemStack(Items.BUCKET));
        check("press/water_bucket_out_insufficient",
                wr3 == InteractionResult.FAIL && water.getFluid(0).getAmount() == 5000
                        && fp.getItemInHand(InteractionHand.MAIN_HAND).is(Items.BUCKET),
                "res=" + wr3 + " amount=" + water.getFluid(0).getAmount() + " hand=" + fp.getItemInHand(InteractionHand.MAIN_HAND));
        InteractionResult wr4 = useOn(level, wPos, fp, new ItemStack(MineralFluids.MOLTEN_IRON_BUCKET.get()));
        check("press/water_bucket_reject_metal",
                wr4 != InteractionResult.SUCCESS_SERVER && water.getFluid(0).getAmount() == 5000
                        && water.getFluid(0).getFluid() == Fluids.WATER
                        && fp.getItemInHand(InteractionHand.MAIN_HAND).is(MineralFluids.MOLTEN_IRON_BUCKET.get()),
                "res=" + wr4 + " amount=" + water.getFluid(0).getAmount());

        // 新单位关键断言：1 熔融铁桶（10000 mB）= 10 锭（每锭 1000 mB）
        // 注意：此处 launder 已被上面的 launder_bucket_out 倒空，故需重新注入一桶再计量
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 10000), false);
        int ingotMb = ingotMbFor(level);
        int metalAfterBucketIn = launder.getFluid(0).getAmount();
        check("press/bucket_10000mb_equals_10_ingots",
                metalAfterBucketIn == 10000 && ingotMb == 1000 && metalAfterBucketIn / ingotMb == 10,
                "bucketMb=" + metalAfterBucketIn + " ingotMb=" + ingotMb + " ingots=" + (metalAfterBucketIn / Math.max(1, ingotMb)));
        launder.consumeMolten(launder.getFluid(0).getAmount());

        // 模板槽：装 / 叠 / 换 / 取 / 非模具 PASS
        mold.clearContent();
        fp.getInventory().clearContent();
        InteractionResult mr1 = useOn(level, mPos, fp, new ItemStack(MineralItems.MOLD_INGOT.get(), 2));
        boolean placeOne = mr1 == InteractionResult.SUCCESS_SERVER
                && mold.getItem(0).getItem() == MineralItems.MOLD_INGOT.get() && mold.getItem(0).getCount() == 1
                && fp.getItemInHand(InteractionHand.MAIN_HAND).getCount() == 1;
        InteractionResult mr2 = useOn(level, mPos, fp, fp.getItemInHand(InteractionHand.MAIN_HAND));
        boolean stackOne = mr2 == InteractionResult.SUCCESS_SERVER
                && mold.getItem(0).getCount() == 2 && fp.getItemInHand(InteractionHand.MAIN_HAND).isEmpty();
        check("press/mold_place_and_stack", placeOne && stackOne,
                "placeOne=" + placeOne + " stackOne=" + stackOne + " slot=" + mold.getItem(0) + " hand=" + fp.getItemInHand(InteractionHand.MAIN_HAND));

        InteractionResult mr3 = useOn(level, mPos, fp, new ItemStack(MineralItems.MOLD_PLATE.get()));
        // 换模：旧模具（2 个 MOLD_INGOT）由 giveToPlayer 还回玩家，Inventory.add 会放进空的手牌槽 0，
        // 所以手牌允许为 "空" 或 "2 个 MOLD_INGOT"；关键断言是模具槽变成 1 个 plate、玩家背包里共有 2 个旧 ingot。
        ItemStack handAfterSwap = fp.getItemInHand(InteractionHand.MAIN_HAND);
        boolean handOkAfterSwap = handAfterSwap.isEmpty()
                || (handAfterSwap.getItem() == MineralItems.MOLD_INGOT.get() && handAfterSwap.getCount() == 2);
        boolean swapped = mr3 == InteractionResult.SUCCESS_SERVER
                && mold.getItem(0).getItem() == MineralItems.MOLD_PLATE.get() && mold.getItem(0).getCount() == 1
                && handOkAfterSwap
                && countInInventory(fp, MineralItems.MOLD_INGOT.get()) == 2;
        check("press/mold_swap", swapped,
                "res=" + mr3 + " slot=" + mold.getItem(0) + " hand=" + handAfterSwap
                        + " ingots=" + countInInventory(fp, MineralItems.MOLD_INGOT.get()));

        InteractionResult mr4 = useWithout(level, mPos, fp);
        boolean took = mr4 == InteractionResult.SUCCESS_SERVER && mold.isEmpty()
                && countInInventory(fp, MineralItems.MOLD_PLATE.get()) == 1;
        check("press/mold_take", took,
                "res=" + mr4 + " slot=" + mold.getItem(0) + " plates=" + countInInventory(fp, MineralItems.MOLD_PLATE.get()));

        InteractionResult mr5 = useOn(level, mPos, fp, new ItemStack(Items.STONE));
        check("press/mold_ignore_non_mold",
                mr5 == InteractionResult.PASS && mold.isEmpty()
                        && fp.getItemInHand(InteractionHand.MAIN_HAND).is(Items.STONE),
                "res=" + mr5 + " slot=" + mold.getItem(0) + " hand=" + fp.getItemInHand(InteractionHand.MAIN_HAND));
    }

    // ============================================================ C. 整机运行

    private static void runMachineTests(ServerLevel level, int x, int y, int z) {
        clearArea(level, x - 1, y - 1, z - 1, x + 5, y + 2, z + 3);
        buildPress(level, x, y, z);
        BlockPos powerPos = new BlockPos(x, y, z);
        BlockPos launderPos = launderPos(powerPos);
        BlockPos waterPos = waterPos(powerPos);
        BlockPos moldPos = moldPos(powerPos);

        PressPowerBlockEntity m = powerAt(level, powerPos);
        if (m == null) {
            check("press/machine_setup", false, "press_power BE missing");
            return;
        }
        int pu = MineralConfig.PRESS_POWER.get();
        int buf = MineralConfig.PRESS_BUFFER.get();
        tickN(level, powerPos, 1); // 结构校验（无模具 → NO_MOLD）

        // ---- 电力端点 ----
        check("press/energy_request",
                m.getPullRequest() == Math.min(pu, buf) && m.getMaxEnergyStored() == buf && m.getEnergyStored() == 0L
                        && m.status == PressPowerBlockEntity.STATUS_NO_MOLD,
                "req=" + m.getPullRequest() + " max=" + m.getMaxEnergyStored() + " stored=" + m.getEnergyStored()
                        + " status=" + m.status);
        long acc1 = m.acceptEnergy(buf + 1000L);
        check("press/energy_accept_clamp",
                acc1 == buf && m.energy == buf && m.getEnergyStored() == buf && m.getPullRequest() == 0L
                        && m.acceptEnergy(50L) == 0L,
                "accepted=" + acc1 + " energy=" + m.energy + " req=" + m.getPullRequest());
        m.energy = buf - 15L;
        check("press/energy_request_partial", m.getPullRequest() == Math.min(pu, 15),
                "req=" + m.getPullRequest() + " energy=" + m.energy);
        check("press/energy_accept_negative", m.acceptEnergy(-100L) == 0L && m.energy == buf - 15L,
                "energy=" + m.energy);

        // 配方查找
        PressingRecipe ingot = findPressing(level, MineralItems.MOLD_INGOT.get(), MineralFluids.MOLTEN_IRON.get());
        if (ingot == null) {
            check("press/recipe_lookup", false, "iron ingot pressing recipe missing");
            return;
        }
        int T = Math.max(1, ingot.ticks());
        int EU = Math.max(0, ingot.euPerTick());

        // ---- 15 条配方全循环 ----
        java.util.List<RecipeHolder<?>> all = new java.util.ArrayList<>();
        for (RecipeHolder<?> holder : level.recipeAccess().getRecipes()) {
            if (holder.value() instanceof PressingRecipe) {
                all.add(holder);
            }
        }
        java.util.Set<String> combos = new java.util.HashSet<>();
        for (RecipeHolder<?> holder : all) {
            PressingRecipe r = (PressingRecipe) holder.value();
            combos.add(r.fluid() + "|" + r.mold());
        }
        check("press/recipe_count", all.size() == 15 && combos.size() == 15,
                "recipes=" + all.size() + " uniqueCombos=" + combos.size());
        for (RecipeHolder<?> holder : all) {
            runRecipeCycle(level, powerPos, launderPos, waterPos, moldPos, holder);
        }

        // ---- 新单位：1 熔融铁桶（10000 mB）= 10 锭，可连续压出 10 个锭 ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        PressLaunderBlockEntity launder = launderAt(level, launderPos);
        PressWaterBlockEntity water = waterAt(level, waterPos);
        PressMoldBlockEntity mold = moldAt(level, moldPos);
        if (m != null && launder != null && water != null && mold != null) {
            mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
            // 1 桶熔融铁（10000 mB）+ 恰好够 10 锭的水（10 × 500 = 5000 mB）
            int ingotMb = ingotMbFor(level);
            int ingotWaterMb = ingot.water();
            int waterNeeded = 10 * ingotWaterMb;
            launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 10000), false);
            water.fill(0, new FluidStack(Fluids.WATER, waterNeeded), false);
            // 每轮重灌恰好一次用水量：验证每次只扣 water，且 10 轮后熔体正好归零
            int cycleTicks = T;
            boolean startOk = false;
            int completed = 0;
            // 连续跑 10 次：每次等产出并清空输出槽
            int guard = 0;
            while (launder.getFluid(0).getAmount() >= ingotMb && ingotMb > 0 && guard++ < 10) {
                m.setItem(PressPowerBlockEntity.SLOT_OUTPUT, ItemStack.EMPTY);
                m.energy = 0L;
                m.acceptEnergy(buf);
                water.consumeWater(Integer.MAX_VALUE);
                water.fill(0, new FluidStack(Fluids.WATER, ingotWaterMb), false);
                int beforeMetal = launder.getFluid(0).getAmount();
                tickN(level, powerPos, 1);
                if (m.status == PressPowerBlockEntity.STATUS_RUNNING && m.hasActiveRecipe()) {
                    if (completed == 0) {
                        startOk = launder.getFluid(0).getAmount() == beforeMetal - ingotMb && ingotMb == 1000;
                    }
                    tickN(level, powerPos, cycleTicks);
                    ItemStack out = m.getItem(PressPowerBlockEntity.SLOT_OUTPUT);
                    if (ItemStack.isSameItemSameComponents(out, ingot.result())
                            && out.getCount() == ingot.result().getCount()) {
                        completed++;
                    } else {
                        break;
                    }
                } else {
                    break;
                }
            }
            check("press/bucket_yields_10_ingots",
                    startOk && completed == 10 && ingotMb == 1000
                            && launder.getFluid(0).getAmount() == 10000 - 10 * ingotMb
                            && water.getFluid(0).getAmount() == 0,
                    "completed=" + completed + " metal=" + launder.getFluid(0).getAmount()
                            + " water=" + water.getFluid(0).getAmount() + " ingotMb=" + ingotMb);
        }

        // ---- 单轮：起点扣液 / 完成扣电 / 产出 ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        launder = launderAt(level, launderPos);
        water = waterAt(level, waterPos);
        mold = moldAt(level, moldPos);
        if (m == null || launder == null || water == null || mold == null) {
            check("press/cycle_setup", false, "part BE missing after reset");
            return;
        }
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 10000), false);
        water.fill(0, new FluidStack(Fluids.WATER, 10000), false);
        mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
        m.energy = 0L;
        m.acceptEnergy(buf);
        long e0 = m.energy;
        tickN(level, powerPos, 1);
        check("press/cycle_start_deducts_fluids",
                m.status == PressPowerBlockEntity.STATUS_RUNNING && m.hasActiveRecipe() && m.progress == 0
                        && m.energy == e0
                        && launder.getFluid(0).getAmount() == 10000 - ingot.metal()
                        && water.getFluid(0).getAmount() == 10000 - ingot.water()
                        && m.activeTicks() == T
                        && ItemStack.isSameItemSameComponents(m.activeResult(), ingot.result()),
                "status=" + m.status + " active=" + m.hasActiveRecipe() + " energy=" + m.energy
                        + " launder=" + launder.getFluid(0).getAmount() + " water=" + water.getFluid(0).getAmount());
        tickN(level, powerPos, T);
        ItemStack out = m.getItem(PressPowerBlockEntity.SLOT_OUTPUT);
        check("press/cycle_complete_output",
                !m.hasActiveRecipe() && m.progress == 0
                        && ItemStack.isSameItemSameComponents(out, ingot.result())
                        && out.getCount() == ingot.result().getCount(),
                "out=" + out + " expect=" + ingot.result() + " active=" + m.hasActiveRecipe() + " progress=" + m.progress);
        check("press/cycle_energy_consumed", m.energy == e0 - (long) T * EU,
                "energy=" + m.energy + " expect=" + (e0 - (long) T * EU));
        check("press/cycle_fluids_only_once",
                launder.getFluid(0).getAmount() == 10000 - ingot.metal()
                        && water.getFluid(0).getAmount() == 10000 - ingot.water(),
                "launder=" + launder.getFluid(0).getAmount() + " water=" + water.getFluid(0).getAmount());

        // ---- 断电：启动后 EU 不足 → NO_POWER 停进度，补电续跑 ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        launder = launderAt(level, launderPos);
        water = waterAt(level, waterPos);
        mold = moldAt(level, moldPos);
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 40000), false);
        water.fill(0, new FluidStack(Fluids.WATER, 40000), false);
        mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
        m.energy = 0L;
        tickN(level, powerPos, 1); // 启动
        boolean started = m.hasActiveRecipe() && m.status == PressPowerBlockEntity.STATUS_RUNNING;
        int metalAfterStart = launder.getFluid(0).getAmount();
        tickN(level, powerPos, 1); // 没电
        check("press/no_power_stops_progress",
                started && m.status == PressPowerBlockEntity.STATUS_NO_POWER && m.progress == 0 && m.energy == 0L
                        && m.hasActiveRecipe() && launder.getFluid(0).getAmount() == metalAfterStart
                        && m.getItem(0).isEmpty(),
                "started=" + started + " status=" + m.status + " progress=" + m.progress + " energy=" + m.energy
                        + " metal=" + launder.getFluid(0).getAmount() + " out=" + m.getItem(0));
        m.acceptEnergy(EU);
        tickN(level, powerPos, 1);
        check("press/no_power_resume",
                m.status == PressPowerBlockEntity.STATUS_RUNNING && m.progress == 1 && m.energy == 0L,
                "status=" + m.status + " progress=" + m.progress + " energy=" + m.energy);

        // ---- 红石暂停：暂停时不扣电不涨进度不请求 EU；撤掉后恢复并跑完 ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        launder = launderAt(level, launderPos);
        water = waterAt(level, waterPos);
        mold = moldAt(level, moldPos);
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 40000), false);
        water.fill(0, new FluidStack(Fluids.WATER, 40000), false);
        mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
        m.energy = 0L;
        m.acceptEnergy(buf);
        long eRs = m.energy;
        tickN(level, powerPos, 1); // 启动
        tickN(level, powerPos, 3); // progress=3
        int pPause = m.progress;
        long ePause = m.energy;
        BlockPos rsPos = new BlockPos(x, y - 1, z);
        level.setBlock(rsPos, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        tickN(level, powerPos, 2);
        check("press/redstone_pause",
                m.status == PressPowerBlockEntity.STATUS_PAUSED && m.isPaused() && m.progress == pPause
                        && m.energy == ePause && m.getPullRequest() == 0L && m.hasActiveRecipe()
                        && m.getItem(0).isEmpty(),
                "status=" + m.status + " paused=" + m.isPaused() + " progress=" + m.progress + " energy=" + m.energy
                        + " req=" + m.getPullRequest());
        level.setBlock(rsPos, Blocks.AIR.defaultBlockState(), 3);
        tickN(level, powerPos, 1);
        check("press/redstone_resume",
                m.status == PressPowerBlockEntity.STATUS_RUNNING && !m.isPaused() && m.progress == pPause + 1
                        && m.energy == ePause - EU && m.getPullRequest() == Math.min(pu, buf - m.energy),
                "status=" + m.status + " progress=" + m.progress + " energy=" + m.energy + " req=" + m.getPullRequest());
        tickN(level, powerPos, T - (pPause + 1));
        check("press/redstone_complete",
                !m.hasActiveRecipe() && ItemStack.isSameItemSameComponents(m.getItem(0), ingot.result())
                        && m.energy == eRs - (long) T * EU,
                "out=" + m.getItem(0) + " energy=" + m.energy + " expect=" + (eRs - (long) T * EU));

        // ---- 无模具 ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        launder = launderAt(level, launderPos);
        water = waterAt(level, waterPos);
        mold = moldAt(level, moldPos);
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 40000), false);
        water.fill(0, new FluidStack(Fluids.WATER, 40000), false);
        m.energy = 0L;
        m.acceptEnergy(buf);
        tickN(level, powerPos, 1);
        check("press/no_mold",
                m.status == PressPowerBlockEntity.STATUS_NO_MOLD && !m.hasActiveRecipe()
                        && launder.getFluid(0).getAmount() == 40000 && water.getFluid(0).getAmount() == 40000,
                "status=" + m.status + " active=" + m.hasActiveRecipe() + " metal=" + launder.getFluid(0).getAmount()
                        + " water=" + water.getFluid(0).getAmount());
        mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
        tickN(level, powerPos, 1);
        check("press/no_mold_resume",
                m.status == PressPowerBlockEntity.STATUS_RUNNING && m.hasActiveRecipe()
                        && launder.getFluid(0).getAmount() == 40000 - ingot.metal(),
                "status=" + m.status + " active=" + m.hasActiveRecipe() + " metal=" + launder.getFluid(0).getAmount());

        // ---- 缺金属液（空 / 不够 / 够了恢复） ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        launder = launderAt(level, launderPos);
        water = waterAt(level, waterPos);
        mold = moldAt(level, moldPos);
        mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
        water.fill(0, new FluidStack(Fluids.WATER, 40000), false);
        m.energy = 0L;
        m.acceptEnergy(buf);
        tickN(level, powerPos, 1);
        check("press/no_metal_empty",
                m.status == PressPowerBlockEntity.STATUS_NO_METAL && !m.hasActiveRecipe()
                        && water.getFluid(0).getAmount() == 40000,
                "status=" + m.status + " active=" + m.hasActiveRecipe() + " water=" + water.getFluid(0).getAmount());
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), Math.max(0, ingot.metal() - 1)), false);
        tickN(level, powerPos, 1);
        check("press/no_metal_short",
                m.status == PressPowerBlockEntity.STATUS_NO_METAL && !m.hasActiveRecipe()
                        && water.getFluid(0).getAmount() == 40000
                        && launder.getFluid(0).getAmount() == Math.max(0, ingot.metal() - 1),
                "status=" + m.status + " metal=" + launder.getFluid(0).getAmount() + " water=" + water.getFluid(0).getAmount());
        if (ingot.metal() > 0) {
            launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 1), false);
            tickN(level, powerPos, 1);
            check("press/no_metal_resume",
                    m.status == PressPowerBlockEntity.STATUS_RUNNING && m.hasActiveRecipe()
                            && launder.getFluid(0).isEmpty()
                            && water.getFluid(0).getAmount() == 40000 - ingot.water(),
                    "status=" + m.status + " active=" + m.hasActiveRecipe() + " metal=" + launder.getFluid(0).getAmount()
                            + " water=" + water.getFluid(0).getAmount());
        }

        // ---- 缺水（空 / 不够 / 够了恢复） ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        launder = launderAt(level, launderPos);
        water = waterAt(level, waterPos);
        mold = moldAt(level, moldPos);
        mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 40000), false);
        m.energy = 0L;
        m.acceptEnergy(buf);
        tickN(level, powerPos, 1);
        check("press/no_water_empty",
                m.status == PressPowerBlockEntity.STATUS_NO_WATER && !m.hasActiveRecipe()
                        && launder.getFluid(0).getAmount() == 40000,
                "status=" + m.status + " active=" + m.hasActiveRecipe() + " metal=" + launder.getFluid(0).getAmount());
        water.fill(0, new FluidStack(Fluids.WATER, Math.max(0, ingot.water() - 1)), false);
        tickN(level, powerPos, 1);
        check("press/no_water_short",
                m.status == PressPowerBlockEntity.STATUS_NO_WATER && !m.hasActiveRecipe()
                        && launder.getFluid(0).getAmount() == 40000
                        && water.getFluid(0).getAmount() == Math.max(0, ingot.water() - 1),
                "status=" + m.status + " metal=" + launder.getFluid(0).getAmount() + " water=" + water.getFluid(0).getAmount());
        if (ingot.water() > 0) {
            water.fill(0, new FluidStack(Fluids.WATER, 1), false);
            tickN(level, powerPos, 1);
            check("press/no_water_resume",
                    m.status == PressPowerBlockEntity.STATUS_RUNNING && m.hasActiveRecipe()
                            && launder.getFluid(0).getAmount() == 40000 - ingot.metal()
                            && water.getFluid(0).isEmpty(),
                    "status=" + m.status + " active=" + m.hasActiveRecipe() + " metal=" + launder.getFluid(0).getAmount()
                            + " water=" + water.getFluid(0).getAmount());
        }

        // ---- 输出满（待机时） ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        launder = launderAt(level, launderPos);
        water = waterAt(level, waterPos);
        mold = moldAt(level, moldPos);
        mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 40000), false);
        water.fill(0, new FluidStack(Fluids.WATER, 40000), false);
        m.energy = 0L;
        m.acceptEnergy(buf);
        m.setItem(PressPowerBlockEntity.SLOT_OUTPUT, new ItemStack(Items.COBBLESTONE, 64));
        tickN(level, powerPos, 1);
        check("press/output_full_idle",
                m.status == PressPowerBlockEntity.STATUS_OUTPUT_FULL && !m.hasActiveRecipe()
                        && launder.getFluid(0).getAmount() == 40000 && water.getFluid(0).getAmount() == 40000
                        && m.getItem(0).is(Items.COBBLESTONE) && m.getItem(0).getCount() == 64,
                "status=" + m.status + " active=" + m.hasActiveRecipe() + " metal=" + launder.getFluid(0).getAmount()
                        + " water=" + water.getFluid(0).getAmount());

        // ---- 输出满（加工中途被占）→ 进度满后不扣电等空位 → 腾空后结算 ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        launder = launderAt(level, launderPos);
        water = waterAt(level, waterPos);
        mold = moldAt(level, moldPos);
        mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 40000), false);
        water.fill(0, new FluidStack(Fluids.WATER, 40000), false);
        m.energy = 0L;
        m.acceptEnergy(buf);
        tickN(level, powerPos, 1); // 启动
        tickN(level, powerPos, T - 1); // progress = T-1
        m.setItem(PressPowerBlockEntity.SLOT_OUTPUT, new ItemStack(Items.COBBLESTONE, 64));
        long eBeforeBlock = m.energy;
        tickN(level, powerPos, 1); // progress -> T，试图产出但输出满
        check("press/output_full_midway",
                m.status == PressPowerBlockEntity.STATUS_OUTPUT_FULL && m.hasActiveRecipe() && m.progress == T
                        && m.energy == eBeforeBlock - EU && m.getItem(0).is(Items.COBBLESTONE)
                        && m.getItem(0).getCount() == 64,
                "status=" + m.status + " active=" + m.hasActiveRecipe() + " progress=" + m.progress + " energy=" + m.energy
                        + " out=" + m.getItem(0));
        long eBlocked = m.energy;
        tickN(level, powerPos, 2);
        check("press/output_full_holds_without_eu",
                m.status == PressPowerBlockEntity.STATUS_OUTPUT_FULL && m.hasActiveRecipe() && m.progress == T
                        && m.energy == eBlocked && m.getItem(0).is(Items.COBBLESTONE),
                "status=" + m.status + " progress=" + m.progress + " energy=" + m.energy + " out=" + m.getItem(0));
        m.setItem(PressPowerBlockEntity.SLOT_OUTPUT, ItemStack.EMPTY);
        tickN(level, powerPos, 1);
        check("press/output_full_release",
                !m.hasActiveRecipe() && m.progress == 0 && m.energy == eBlocked
                        && ItemStack.isSameItemSameComponents(m.getItem(0), ingot.result())
                        && m.getItem(0).getCount() == ingot.result().getCount(),
                "active=" + m.hasActiveRecipe() + " out=" + m.getItem(0) + " energy=" + m.energy);

        // ---- 工作中拆块 → INVALID 暂停（不丢进度/电）→ 补回续跑完成 ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        launder = launderAt(level, launderPos);
        water = waterAt(level, waterPos);
        mold = moldAt(level, moldPos);
        mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 40000), false);
        water.fill(0, new FluidStack(Fluids.WATER, 40000), false);
        m.energy = 0L;
        m.acceptEnergy(buf);
        long eBr = m.energy;
        tickN(level, powerPos, 1);
        tickN(level, powerPos, 5);
        int p5 = m.progress;
        long e5 = m.energy;
        BlockPos breakCasing = new BlockPos(x + 1, y + 1, z);
        level.setBlock(breakCasing, Blocks.AIR.defaultBlockState(), 3);
        tickN(level, powerPos, 2);
        check("press/structure_break_midwork",
                m.status == PressPowerBlockEntity.STATUS_INVALID && m.progress == p5 && m.energy == e5
                        && m.getPullRequest() == 0L && m.hasActiveRecipe(),
                "status=" + m.status + " progress=" + m.progress + " energy=" + m.energy + " req=" + m.getPullRequest());
        level.setBlock(breakCasing, MineralBlocks.PRESS_CASING.get().defaultBlockState(), 3);
        tickN(level, powerPos, 1);
        check("press/structure_break_resume",
                m.status == PressPowerBlockEntity.STATUS_RUNNING && m.progress == p5 + 1 && m.energy == e5 - EU
                        && m.getPullRequest() == Math.min(pu, buf - m.energy),
                "status=" + m.status + " progress=" + m.progress + " energy=" + m.energy + " req=" + m.getPullRequest());
        tickN(level, powerPos, T - (p5 + 1));
        check("press/structure_break_complete",
                !m.hasActiveRecipe() && ItemStack.isSameItemSameComponents(m.getItem(0), ingot.result())
                        && m.energy == eBr - (long) T * EU,
                "out=" + m.getItem(0) + " active=" + m.hasActiveRecipe() + " energy=" + m.energy);

        // ---- 比较器 ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        launder = launderAt(level, launderPos);
        water = waterAt(level, waterPos);
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 40000), false);
        water.fill(0, new FluidStack(Fluids.WATER, 40000), false);
        m.energy = 0L;
        m.acceptEnergy(buf);
        PressPowerBlock powerBlock = MineralBlocks.PRESS_POWER.get();
        BlockState powerState = level.getBlockState(powerPos);
        int sigFull = m.comparatorSignal();
        int sigBlock = powerBlock.getAnalogOutputSignal(powerState, level, powerPos, Direction.NORTH);
        check("press/comparator_full", sigFull == 15 && sigBlock == 15 && powerBlock.hasAnalogOutputSignal(powerState),
                "signal=" + sigFull + " viaBlock=" + sigBlock);
        launder.consumeMolten(Integer.MAX_VALUE);
        m.energy = 0L;
        check("press/comparator_water_only", m.comparatorSignal() == 5, "signal=" + m.comparatorSignal());
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 20000), false);
        water.consumeWater(Integer.MAX_VALUE);
        water.fill(0, new FluidStack(Fluids.WATER, 20000), false);
        m.energy = 0L;
        m.acceptEnergy(buf / 2);
        check("press/comparator_half", m.comparatorSignal() == 8, "signal=" + m.comparatorSignal());
        launder.consumeMolten(Integer.MAX_VALUE);
        water.consumeWater(Integer.MAX_VALUE);
        m.energy = 0L;
        check("press/comparator_empty", m.comparatorSignal() == 0, "signal=" + m.comparatorSignal());

        // ---- 菜单 / 数据槽 ----
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        m = powerAt(level, powerPos);
        launder = launderAt(level, launderPos);
        water = waterAt(level, waterPos);
        mold = moldAt(level, moldPos);
        mold.setItem(0, new ItemStack(MineralItems.MOLD_INGOT.get()));
        launder.fill(0, new FluidStack(MineralFluids.MOLTEN_IRON.get(), 12340), false);
        water.fill(0, new FluidStack(Fluids.WATER, 23450), false);
        m.energy = 0L;
        m.acceptEnergy(5000L);
        tickN(level, powerPos, 1); // 启动：扣液，不计电
        FakePlayer fp = FakePlayerFactory.getMinecraft(level);
        fp.getInventory().clearContent();
        fp.setPos(powerPos.getX() + 0.5, powerPos.getY() + 1.0, powerPos.getZ() + 0.5);
        PressPowerMenu menu = new PressPowerMenu(0, fp.getInventory(), m);
        check("press/menu_layout",
                menu.slots.size() == PressPowerMenu.SLOT_COUNT && menu.slots.size() == 38
                        && menu.getSlot(0).x == 118 && menu.getSlot(0).y == 17
                        && menu.getSlot(1).x == 118 && menu.getSlot(1).y == 45
                        && menu.getSlot(2).x == 8 && menu.getSlot(2).y == 84
                        && menu.getSlot(29).x == 8 && menu.getSlot(29).y == 142
                        && menu.stillValid(fp),
                "slots=" + menu.slots.size() + " s0=(" + menu.getSlot(0).x + "," + menu.getSlot(0).y + ") s1=("
                        + menu.getSlot(1).x + "," + menu.getSlot(1).y + ") valid=" + menu.stillValid(fp));
        check("press/menu_slot_rules",
                !menu.getSlot(0).mayPlace(new ItemStack(MineralItems.MOLD_PLATE.get()))
                        && !menu.getSlot(0).mayPickup(fp)
                        && !menu.getSlot(1).mayPlace(new ItemStack(Items.IRON_INGOT)),
                "moldMayPlace=" + menu.getSlot(0).mayPlace(new ItemStack(MineralItems.MOLD_PLATE.get()))
                        + " moldMayPickup=" + menu.getSlot(0).mayPickup(fp)
                        + " outMayPlace=" + menu.getSlot(1).mayPlace(new ItemStack(Items.IRON_INGOT)));
        check("press/menu_mold_display",
                menu.getMoldStack().getItem() == MineralItems.MOLD_INGOT.get()
                        && menu.getSlot(0).getItem().getItem() == MineralItems.MOLD_INGOT.get(),
                "moldStack=" + menu.getMoldStack() + " slot0=" + menu.getSlot(0).getItem());
        check("press/menu_data_status",
                menu.getStatus() == PressPowerBlockEntity.STATUS_RUNNING
                        && menu.getStatus() == m.status && menu.getMaxProgress() == T
                        && menu.getProgress() == m.progress && menu.isStructureValid(),
                "menuStatus=" + menu.getStatus() + " beStatus=" + m.status + " max=" + menu.getMaxProgress()
                        + " progress=" + menu.getProgress() + " valid=" + menu.isStructureValid());
        check("press/menu_data_fluids",
                menu.getMolten() == 12340 - ingot.metal() && menu.getMoltenCap() == MineralConfig.PRESS_MOLTEN_CAPACITY.get()
                        && menu.getMoltenKind() == PressPowerBlockEntity.moltenKind(launder.getFluid(0))
                        && menu.getMoltenKind() == 1
                        && menu.getWater() == 23450 - ingot.water()
                        && menu.getWaterCap() == MineralConfig.PRESS_WATER_CAPACITY.get(),
                "molten=" + menu.getMolten() + "/" + menu.getMoltenCap() + " kind=" + menu.getMoltenKind()
                        + " water=" + menu.getWater() + "/" + menu.getWaterCap());
        check("press/menu_data_energy",
                menu.getEnergy() == (int) m.energy && menu.getBuffer() == buf,
                "energy=" + menu.getEnergy() + " be=" + m.energy + " buffer=" + menu.getBuffer());

        PressPowerMenu clientMenu = new PressPowerMenu(1, fp.getInventory());
        check("press/menu_client_ctor",
                clientMenu.slots.size() == 38 && clientMenu.getStatus() == 0 && clientMenu.getMaxProgress() == 0
                        && clientMenu.getEnergy() == 0 && clientMenu.getMolten() == 0 && clientMenu.getWater() == 0
                        && clientMenu.getMoldStack().isEmpty()
                        && clientMenu.data().getCount() == PressPowerBlockEntity.DATA_COUNT,
                "slots=" + clientMenu.slots.size() + " dataCount=" + clientMenu.data().getCount());

        // 快速移动：输出槽 → 玩家背包
        fp.getInventory().clearContent();
        m.setItem(PressPowerBlockEntity.SLOT_OUTPUT, new ItemStack(Items.IRON_INGOT, 3));
        ItemStack movedOut = menu.quickMoveStack(fp, PressPowerMenu.SLOT_OUTPUT);
        check("press/menu_quickmove_output",
                movedOut.getCount() == 3 && movedOut.is(Items.IRON_INGOT) && m.getItem(0).isEmpty()
                        && countInInventory(fp, Items.IRON_INGOT) == 3,
                "moved=" + movedOut + " slot=" + m.getItem(0) + " invIron=" + countInInventory(fp, Items.IRON_INGOT));
        // 玩家背包主区 → 快捷栏
        fp.getInventory().clearContent();
        fp.getInventory().setItem(9, new ItemStack(Items.STONE, 5)); // 主区第 0 格 → 菜单槽 2
        ItemStack movedMain = menu.quickMoveStack(fp, PressPowerMenu.SLOT_PLAYER_MAIN_START);
        check("press/menu_quickmove_player",
                movedMain.getCount() == 5 && countInInventory(fp, Items.STONE) == 5,
                "moved=" + movedMain + " stones=" + countInInventory(fp, Items.STONE));
        // 模具格不可快移
        ItemStack movedMold = menu.quickMoveStack(fp, PressPowerMenu.SLOT_MOLD);
        check("press/menu_quickmove_mold_blocked", movedMold.isEmpty() && !mold.isEmpty(),
                "moved=" + movedMold + " mold=" + mold.getItem(0));
        // 玩家把输出槽物品拿出来（模拟 GUI 取出后的状态同步基础：container 就是 BE）
        fp.getInventory().clearContent();
        m.setItem(PressPowerBlockEntity.SLOT_OUTPUT, new ItemStack(Items.IRON_INGOT, 2));
        ItemStack taken = menu.getSlot(PressPowerMenu.SLOT_OUTPUT).safeTake(2, 64, fp);
        check("press/menu_output_slot_live",
                taken.getCount() == 2 && m.getItem(0).isEmpty() && !menu.getSlot(PressPowerMenu.SLOT_OUTPUT).hasItem(),
                "taken=" + taken + " beOut=" + m.getItem(0));
    }

    /** 跑完一条配方：新机 → 装模/注液/注水/供电 → 启动 → ticks 后校验产物与消耗。 */
    private static void runRecipeCycle(ServerLevel level, BlockPos powerPos, BlockPos launderPos, BlockPos waterPos,
            BlockPos moldPos, RecipeHolder<?> holder) {
        PressingRecipe r = (PressingRecipe) holder.value();
        String name = "press/recipe/" + holder.id().identifier().getPath();
        resetMachine(level, powerPos, launderPos, waterPos, moldPos);
        PressPowerBlockEntity m = powerAt(level, powerPos);
        PressLaunderBlockEntity launder = launderAt(level, launderPos);
        PressWaterBlockEntity water = waterAt(level, waterPos);
        PressMoldBlockEntity mold = moldAt(level, moldPos);
        if (m == null || launder == null || water == null || mold == null) {
            check(name, false, "part BE missing");
            return;
        }
        int metal0 = 40000;
        int water0 = 40000;
        launder.fill(0, new FluidStack(r.fluid(), metal0), false);
        water.fill(0, new FluidStack(Fluids.WATER, water0), false);
        mold.setItem(0, new ItemStack(r.mold()));
        m.energy = 0L;
        m.acceptEnergy(MineralConfig.PRESS_BUFFER.get());
        long e0 = m.energy;
        int T = Math.max(1, r.ticks());
        int EU = Math.max(0, r.euPerTick());

        tickN(level, powerPos, 1);
        int afterMetal = launder.getFluid(0).getAmount();
        int afterWater = water.getFluid(0).getAmount();
        boolean startOk = m.status == PressPowerBlockEntity.STATUS_RUNNING && m.hasActiveRecipe() && m.progress == 0
                && afterMetal == metal0 - r.metal() && afterWater == water0 - r.water()
                && m.energy == e0 && m.activeTicks() == T
                && ItemStack.isSameItemSameComponents(m.activeResult(), r.result());
        check(name + "/start", startOk,
                "status=" + m.status + " active=" + m.hasActiveRecipe() + " metal=" + afterMetal + " expectMetal="
                        + (metal0 - r.metal()) + " water=" + afterWater + " expectWater=" + (water0 - r.water())
                        + " result=" + r.result() + " ticks=" + T + " eu=" + EU);

        tickN(level, powerPos, T);
        ItemStack out = m.getItem(PressPowerBlockEntity.SLOT_OUTPUT);
        long eExpect = e0 - (long) T * EU;
        // 若 EU 不足（理论上不会：buffer 80000 ≥ T*EU），以实际可行性为准
        boolean doneOk = !m.hasActiveRecipe() && m.progress == 0
                && ItemStack.isSameItemSameComponents(out, r.result()) && out.getCount() == r.result().getCount()
                && m.energy == eExpect && launder.getFluid(0).getAmount() == metal0 - r.metal()
                && water.getFluid(0).getAmount() == water0 - r.water();
        check(name + "/done", doneOk,
                "out=" + out + " expect=" + r.result() + " active=" + m.hasActiveRecipe() + " progress=" + m.progress
                        + " energy=" + m.energy + " expectEnergy=" + eExpect + " metal=" + launder.getFluid(0).getAmount()
                        + " water=" + water.getFluid(0).getAmount());
    }

    // ============================================================ 小工具

    /** 新单位下 1 锭对应熔体量（1 锭 = 1000 mB），取自铁的压锭配方 metal()。 */
    private static int ingotMbFor(ServerLevel level) {
        PressingRecipe r = findPressing(level, MineralItems.MOLD_INGOT.get(), MineralFluids.MOLTEN_IRON.get());
        return r == null ? 1000 : Math.max(1, r.metal());
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            passed++;
            MineralIndustryMod.LOGGER.info("{} PASS {}", TAG, name);
        } else {
            failed++;
            MineralIndustryMod.LOGGER.error("{} FAIL {}: {}", TAG, name, detail);
        }
    }

    private static PressPowerBlockEntity powerAt(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof PressPowerBlockEntity be ? be : null;
    }

    private static PressLaunderBlockEntity launderAt(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof PressLaunderBlockEntity be ? be : null;
    }

    private static PressWaterBlockEntity waterAt(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof PressWaterBlockEntity be ? be : null;
    }

    private static PressMoldBlockEntity moldAt(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof PressMoldBlockEntity be ? be : null;
    }

    /** 手动驱动主控 tick n 次（每次通过 level 重新取 BE，重建后自动指向新 BE）。 */
    private static void tickN(ServerLevel level, BlockPos powerPos, int n) {
        for (int i = 0; i < Math.max(0, n); i++) {
            BlockState state = level.getBlockState(powerPos);
            if (level.getBlockEntity(powerPos) instanceof PressPowerBlockEntity be) {
                PressPowerBlockEntity.serverTick(level, powerPos, state, be);
            }
        }
    }

    /**
     * 重置整机：清空导流槽/水槽/模板槽内容并重建主控 BE（能量、进度、当前配方、状态全部归零）。
     * 不触发掉落（不改走 playerWillDestroy），其余 7 格保持不变。
     */
    private static void resetMachine(ServerLevel level, BlockPos powerPos, BlockPos launderPos, BlockPos waterPos,
            BlockPos moldPos) {
        PressLaunderBlockEntity l = launderAt(level, launderPos);
        if (l != null) {
            l.consumeMolten(Integer.MAX_VALUE);
        }
        PressWaterBlockEntity w = waterAt(level, waterPos);
        if (w != null) {
            w.consumeWater(Integer.MAX_VALUE);
        }
        PressMoldBlockEntity m = moldAt(level, moldPos);
        if (m != null) {
            m.clearContent();
        }
        level.setBlock(powerPos, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(powerPos, MineralBlocks.PRESS_POWER.get().defaultBlockState(), 3);
    }

    private static void clearArea(ServerLevel level, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int xx = Math.min(x0, x1); xx <= Math.max(x0, x1); xx++) {
            for (int yy = Math.min(y0, y1); yy <= Math.max(y0, y1); yy++) {
                for (int zz = Math.min(z0, z1); zz <= Math.max(z0, z1); zz++) {
                    BlockPos p = new BlockPos(xx, yy, zz);
                    if (!level.getBlockState(p).isAir()) {
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
        }
    }

    private static PressingRecipe findPressing(ServerLevel level, Item moldItem, Fluid fluid) {
        for (RecipeHolder<?> holder : level.recipeAccess().getRecipes()) {
            if (holder.value() instanceof PressingRecipe r && r.mold() == moldItem && r.fluid() == fluid) {
                return r;
            }
        }
        return null;
    }

    private static InteractionResult useOn(ServerLevel level, BlockPos pos, FakePlayer player, ItemStack hand) {
        player.setItemInHand(InteractionHand.MAIN_HAND, hand);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        return level.getBlockState(pos).useItemOn(player.getItemInHand(InteractionHand.MAIN_HAND), level, player,
                InteractionHand.MAIN_HAND, hit);
    }

    private static InteractionResult useWithout(ServerLevel level, BlockPos pos, FakePlayer player) {
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        return level.getBlockState(pos).useWithoutItem(level, player, hit);
    }

    private static int countInInventory(Player player, Item item) {
        int n = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (!s.isEmpty() && s.getItem() == item) {
                n += s.getCount();
            }
        }
        return n;
    }
}
