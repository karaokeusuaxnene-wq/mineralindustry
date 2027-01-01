package com.toolkit.mineralindustry.selftest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.toolkit.mineralindustry.MineralBlocks;
import com.toolkit.mineralindustry.MineralFeatures;
import com.toolkit.mineralindustry.MineralItems;
import com.toolkit.mineralindustry.MineralSelfTest;
import com.toolkit.mineralindustry.item.ProspectorItem;
import com.toolkit.mineralindustry.worldgen.VeinDef;
import com.toolkit.mineralindustry.worldgen.VeinHit;
import com.toolkit.mineralindustry.worldgen.VeinSampler;
import com.toolkit.mineralindustry.worldgen.VeinTable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * 世界生成无头自测（由 {@link MineralSelfTest} 在 server tick 中调用，日志前缀 {@code [MI_SELFTEST]}）。
 *
 * <p>12 项检查：表结构/数值/参数合法性、维度盐、采样确定性（对照本类内**独立重写**的参考实现）、
 * 100×100 cell 分布统计、噪声与椭球形状、最近矿脉公式、方向与文案结构、可替换岩石谓词、勘探锤物品、
 * 真实调用 {@code VeinFeature.place} 生成区块内矿脉并逐格核对（只替换目标岩石、纯单矿种、不写邻区块、幂等）。</p>
 *
 * <p>任何检查抛异常都会被捕获并记为 FAIL，不会中断其他检查，也不会让 {@link #run} 抛出异常。
 * 日志格式：{@code [MI_SELFTEST] PASS <name>} / {@code [MI_SELFTEST] FAIL <name>: <reason>}。</p>
 */
public final class WorldgenSelfTest {
    private static final String TAG = MineralSelfTest.TAG;
    /** 独立 logger：不依赖主类 MineralIndustryMod（便于脱离注册表做纯逻辑校验，也避免主类初始化时机耦合）。 */
    private static final Logger LOGGER = LoggerFactory.getLogger("mineralindustry.worldgen.selftest");
    private static final long TEST_SEED = 20260101L;

    // ------------------------------------------------------------------
    // 自测内独立硬编码的 guide §3.2 期望表（不从 VeinTable 读，用来核对 VeinTable 本身）。
    // 列：id family rx ry rz minY maxY p mB/块 fuelTicks tier grade guide体积 guide产出
    // 新单位语义（×10）：1000 mB = 1 锭；mB/块 = 贫100 / 中300 / 富500 / 精800（旧 guide 的 1/3/5/8 ×10）。
    // guide产出：金属=单条锭数（= 体积 × mB/块 ÷ 1000，与原 guide 同数值）；煤=煤当量；黄铁矿=0（表未给，不核对）。
    // ------------------------------------------------------------------
    private static final String[] GUIDE_RAW = {
            "iron_ore_poor iron 26 9 26 -8 72 0.20 100 0 stone poor 20400 2038.77",
            "iron_ore_limonite iron 22 8 22 -24 56 0.10 300 0 stone medium 13000 3892.56",
            "iron_ore_hematite iron 16 10 16 -48 16 0.06 500 0 iron rich 8600 4289.32",
            "iron_ore_magnetite iron 13 9 13 -64 -16 0.04 800 0 iron fine 5100 4077.54",
            "copper_ore_malachite copper 24 9 24 0 88 0.15 100 0 stone poor 17400 1737.18",
            "copper_ore_chalcopyrite copper 18 8 18 -24 64 0.08 300 0 stone medium 8700 2605.76",
            "copper_ore_chalcocite copper 13 9 13 -48 8 0.04 500 0 iron rich 5100 2548.46",
            "copper_ore_cuprite copper 11 8 11 -64 -24 0.02 800 0 iron fine 3300 2595.04",
            "gold_ore_placer gold 18 7 18 24 96 0.04 100 0 iron poor 7600 760.01",
            "gold_ore_electrum gold 16 8 16 -24 32 0.03 300 0 iron medium 6900 2058.87",
            "gold_ore_calaverite gold 14 9 14 -56 0 0.015 500 0 iron rich 5900 2955.61",
            "gold_ore_native gold 11 8 11 -64 -32 0.008 800 0 iron fine 2700 2595.04",
            "coal_ore_lignite coal 22 9 22 16 96 0.05 0 400 stone fuel 14600 3650",
            "coal_ore_bituminous coal 18 8 18 -16 64 0.04 0 800 stone fuel 8700 4350",
            "coal_ore_anthracite coal 14 9 14 -48 16 0.025 0 1600 iron fuel 5900 5900",
            "coal_ore_coking coal 15 8 15 -32 32 0.015 0 800 iron fuel 6000 3000",
            "pyrite_ore pyrite 14 8 14 -16 48 0.02 0 0 stone sulfur 5300 0"
    };

    private static final List<GuideRow> GUIDE = parseGuide();

    private WorldgenSelfTest() {
    }

    /** guide 表一行（自测参考数据）。 */
    private record GuideRow(String id, String family, int rx, int ry, int rz, int minY, int maxY, double p,
            int outputMb, int fuelTicks, String tier, String grade, double guideVolume, double guideYield) {
    }

    /** 独立参考采样结果（不含定义对象，只存字段）。 */
    private record RefHit(String id, int centerX, int centerY, int centerZ, long shapeSeed) {
    }

    private static List<GuideRow> parseGuide() {
        List<GuideRow> rows = new ArrayList<>();
        for (String line : GUIDE_RAW) {
            String[] f = line.trim().split("\\s+");
            if (f.length != 14) {
                throw new IllegalStateException("bad GUIDE_RAW row: " + line);
            }
            rows.add(new GuideRow(f[0], f[1], Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]),
                    Integer.parseInt(f[5]), Integer.parseInt(f[6]), Double.parseDouble(f[7]), Integer.parseInt(f[8]),
                    Integer.parseInt(f[9]), f[10], f[11], Double.parseDouble(f[12]), Double.parseDouble(f[13])));
        }
        return rows;
    }

    // ------------------------------------------------------------------
    // 入口
    // ------------------------------------------------------------------
    public static void run(ServerLevel level, int x, int y, int z) {
        BlockPos refPos = new BlockPos(x, y, z);
        LOGGER.info("{} worldgen selftest at origin {},{} level={} seed={}", TAG, x, y, z, level.getSeed());
        runCheck("table_count", WorldgenSelfTest::checkTableCount);
        runCheck("table_values", WorldgenSelfTest::checkTableValues);
        runCheck("unit_semantics", WorldgenSelfTest::checkUnitSemantics);
        runCheck("table_params", () -> checkTableParams(level, refPos));
        runCheck("dim_salt", WorldgenSelfTest::checkDimSalt);
        runCheck("sampler_determinism", WorldgenSelfTest::checkSamplerDeterminism);
        runCheck("sampler_distribution", WorldgenSelfTest::checkSamplerDistribution);
        runCheck("noise_ellipsoid", WorldgenSelfTest::checkNoiseEllipsoid);
        runCheck("nearest_formula", WorldgenSelfTest::checkNearestFormula);
        runCheck("direction_message", WorldgenSelfTest::checkDirectionMessage);
        runCheck("host_predicate", WorldgenSelfTest::checkHostPredicate);
        runCheck("prospector_item", WorldgenSelfTest::checkProspectorItem);
        runCheck("place_generation", () -> checkPlaceGeneration(level, x, z));
    }

    @FunctionalInterface
    private interface Check {
        void run() throws Exception;
    }

    private static void runCheck(String name, Check check) {
        try {
            check.run();
            LOGGER.info("{} PASS {}", TAG, name);
        } catch (Throwable t) {
            String reason = t.getClass().getSimpleName() + ": " + t.getMessage();
            LOGGER.error("{} FAIL {}: {}", TAG, name, reason);
            StackTraceElement[] trace = t.getStackTrace();
            for (int i = 0; i < Math.min(trace.length, 8); i++) {
                LOGGER.error("{}   at {}", TAG, trace[i]);
            }
        }
    }

    // ------------------------------------------------------------------
    // 断言辅助
    // ------------------------------------------------------------------
    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void checkClose(double actual, double expected, double relTol, String what) {
        double tolerance = Math.max(1e-9, Math.abs(expected) * relTol);
        check(Math.abs(actual - expected) <= tolerance, what + ": actual=" + actual + " expected=" + expected + " (tol " + tolerance + ")");
    }

    // ------------------------------------------------------------------
    // 1. 表结构
    // ------------------------------------------------------------------
    private static void checkTableCount() {
        List<VeinDef> all = VeinTable.ALL;
        check(all.size() == 17, "expected 17 veins, got " + all.size());
        Set<String> ids = new HashSet<>();
        Set<Block> blocks = new HashSet<>();
        Map<String, Integer> familyCounts = new LinkedHashMap<>();
        for (VeinDef def : all) {
            check(ids.add(def.id()), "duplicate vein id " + def.id());
            Block block = def.block();
            check(block != null, "null block for " + def.id());
            check(blocks.add(block), "duplicate block for " + def.id());
            Identifier key = BuiltInRegistries.BLOCK.getKey(block);
            check(key != null, "block not registered: " + def.id());
            check(key.toString().equals("mineralindustry:" + def.id()), "block id mismatch: " + key + " vs " + def.id());
            check(block.getDescriptionId().equals("block.mineralindustry." + def.id()), "descriptionId mismatch: " + block.getDescriptionId());
            familyCounts.merge(def.family(), 1, Integer::sum);
            check(def.nameKey().equals("mineralindustry.vein." + def.id()), "name key mismatch: " + def.nameKey());
            check(def.gradeKey().equals("mineralindustry.grade." + def.grade()), "grade key mismatch: " + def.gradeKey());
        }
        check(familyCounts.equals(Map.of("iron", 4, "copper", 4, "gold", 4, "coal", 4, "pyrite", 1)),
                "family counts wrong: " + familyCounts);
        // 注册表里 mineralindustry 的 "_ore" 方块应恰好是这 17 个
        Set<String> oreIds = new HashSet<>();
        for (Identifier id : BuiltInRegistries.BLOCK.keySet()) {
            if (id.getNamespace().equals("mineralindustry") && id.getPath().contains("_ore")) {
                oreIds.add(id.getPath());
            }
        }
        check(oreIds.size() == 17, "expected 17 mineralindustry *_ore blocks, got " + oreIds.size() + " " + oreIds);
        check(oreIds.equals(ids), "registered *_ore blocks differ from VeinTable ids: " + oreIds);
        check(VeinTable.byId("iron_ore_poor") == all.get(0), "byId lookup broken");
        check(VeinTable.byId("does_not_exist") == null, "byId should be null for unknown id");
        check(VeinTable.byFamily("iron").size() == 4 && VeinTable.byFamily("pyrite").size() == 1
                && VeinTable.byFamily("nope").isEmpty(), "byFamily broken");
    }

    // ------------------------------------------------------------------
    // 1b. 单位换算：新语义 1000 mB = 1 锭、9000 mB = 1 块、10000 mB = 1 桶 = 10 锭
    // ------------------------------------------------------------------
    private static void checkUnitSemantics() {
        // 1 桶（10000 mB）熔体 = 10 锭等价金属；1 块（9000 mB）= 9 锭；1 锭 = 1000 mB。
        final int bucketMb = 10000;
        final int ingotMb = 1000;
        final int blockMb = 9000;
        check(bucketMb / ingotMb == 10, "1 桶（10000 mB）应 = 10 锭");
        check(blockMb / ingotMb == 9, "1 块（9000 mB）应 = 9 锭");

        VeinDef hematite = VeinTable.byId("iron_ore_hematite");
        check(hematite != null, "missing iron_ore_hematite");
        // 单条矿脉总 mB = 体积 × mB/块；锭数 = 总 mB ÷ 1000
        double veinMb = hematite.volume() * hematite.outputMb();
        checkClose(hematite.ingotsPerVein(), veinMb / 1000.0, 1e-12, "hematite ingotsPerVein = 体积×mB÷1000");
        // 富铁矿（旧 5 → 新 500 mB/块）：10000 mB 桶 ÷ 500 mB/块 = 20 块矿 → 恰好 10 锭
        check(hematite.outputMb() == 500, "hematite outputMb 应为 500（旧 5 ×10）");
        check(bucketMb / hematite.outputMb() == 20 && (bucketMb / hematite.outputMb()) * hematite.outputMb() == 10000,
                "1 桶(10000 mB) / 富铁矿 500 mB/块 = 20 块 → 10 锭");
        for (VeinDef def : VeinTable.ALL) {
            int mb = def.outputMb();
            if (mb > 0) {
                checkClose(def.ingotsPerVein(), def.volume() * mb / 1000.0, 1e-12, def.id() + " 锭数 = 体积×mB÷1000");
            }
        }
    }

    // ------------------------------------------------------------------
    // 2. 数值（逐项对照 guide 期望表 + 公式复核）
    // ------------------------------------------------------------------
    private static void checkTableValues() {
        List<VeinDef> all = VeinTable.ALL;
        check(all.size() == GUIDE.size(), "guide rows=" + GUIDE.size() + " table=" + all.size());
        for (int i = 0; i < GUIDE.size(); i++) {
            GuideRow row = GUIDE.get(i);
            VeinDef def = all.get(i);
            String id = row.id();
            check(def.id().equals(id), "row " + i + ": id " + def.id() + " != " + id);
            check(def.family().equals(row.family()), id + ": family " + def.family() + " != " + row.family());
            check(def.rx() == row.rx() && def.ry() == row.ry() && def.rz() == row.rz(),
                    id + ": 半轴 " + def.rx() + "," + def.ry() + "," + def.rz() + " != " + row.rx() + "," + row.ry() + "," + row.rz());
            check(def.minY() == row.minY() && def.maxY() == row.maxY(), id + ": y 带 " + def.minY() + ".." + def.maxY()
                    + " != " + row.minY() + ".." + row.maxY());
            check(Math.abs(def.probability() - row.p()) < 1e-15, id + ": p " + def.probability() + " != " + row.p());
            check(def.outputMb() == row.outputMb(), id + ": mB " + def.outputMb() + " != " + row.outputMb());
            check(def.fuelTicks() == row.fuelTicks(), id + ": fuel " + def.fuelTicks() + " != " + row.fuelTicks());
            check(def.toolTier().equals(row.tier()), id + ": tier " + def.toolTier() + " != " + row.tier());
            check(def.grade().equals(row.grade()), id + ": grade " + def.grade() + " != " + row.grade());

            // 体积：独立按 4/3·π·rx·ry·rz×0.8 计算
            double formulaVolume = 4.0 / 3.0 * Math.PI * row.rx() * row.ry() * row.rz() * 0.8;
            checkClose(def.volume(), formulaVolume, 1e-12, id + " volume()");
            // guide 表对 gold_ore_native 的「体积 2,700 / 单条 216」与半轴 11,8,11 不自洽（公式 ≈3,243.8 / ≈259.5）；
            // lead 已同意以半轴+公式为准，故该行只核对公式、不核对 guide 表列数（此处仅记录注记）。
            boolean nativeNote = id.equals("gold_ore_native");
            if (nativeNote) {
                LOGGER.info("{} note: {} guideVolume={} formula={} (guide 表列与半轴不自洽, 以公式为准)",
                        TAG, id, row.guideVolume(), Math.round(formulaVolume * 100) / 100.0);
            } else {
                checkClose(def.volume(), row.guideVolume(), 0.02, id + " volume vs guide");
            }
            // 单条产量（新单位：1000 mB = 1 锭 → 体积 × mB/块 ÷ 1000）
            if (row.outputMb() > 0) {
                double formulaYield = formulaVolume * row.outputMb() / 1000.0;
                checkClose(def.ingotsPerVein(), formulaYield, 1e-12, id + " ingotsPerVein()");
                // 换算合理性：int 除 1000 后与旧口径（原 mB/100）同值，且 1 桶（10000 mB）= 10 锭
                check(row.outputMb() % 100 == 0, id + ": mB/块 " + row.outputMb() + " 应为 100 的整数倍（×10 后）");
                if (nativeNote) {
                    LOGGER.info("{} note: {} guideYield={} formulaYield={} (同上, 以公式为准)", TAG, id, row.guideYield(),
                            Math.round(formulaYield * 100) / 100.0);
                } else {
                    checkClose(def.ingotsPerVein(), row.guideYield(), 0.02, id + " ingots vs guide");
                }
                check(def.coalEquivalentPerVein() == 0.0 && def.sulfurPerVein() == 0.0, id + ": metal vein must not have coal/sulfur yield");
            } else if (row.fuelTicks() > 0) {
                double formulaCoal = formulaVolume * row.fuelTicks() / 1600.0;
                checkClose(def.coalEquivalentPerVein(), formulaCoal, 1e-12, id + " coalEquivalentPerVein()");
                checkClose(def.coalEquivalentPerVein(), row.guideYield(), 0.02, id + " coal equiv vs guide");
                check(def.ingotsPerVein() == 0.0 && def.sulfurPerVein() == 0.0, id + ": coal vein must not have ingot/sulfur yield");
            } else {
                check(def.ingotsPerVein() == 0.0 && def.coalEquivalentPerVein() == 0.0, id + ": pyrite must not have ingot/coal yield");
                checkClose(def.sulfurPerVein(), formulaVolume * 1.5, 1e-12, id + " sulfurPerVein()");
            }
        }
        // 概率合计：铁 0.40、铜 0.29、金 0.093、煤 0.13、黄铁 0.02 → 0.933（guide 粗体 0.953 为笔误，lead 已确认按 0.933）
        checkClose(VeinTable.familyProbability("iron"), 0.40, 1e-12, "iron p sum");
        checkClose(VeinTable.familyProbability("copper"), 0.29, 1e-12, "copper p sum");
        checkClose(VeinTable.familyProbability("gold"), 0.093, 1e-12, "gold p sum");
        checkClose(VeinTable.familyProbability("coal"), 0.13, 1e-12, "coal p sum");
        checkClose(VeinTable.familyProbability("pyrite"), 0.02, 1e-12, "pyrite p sum");
        double sum = 0.0;
        for (VeinDef def : all) {
            sum += def.probability();
        }
        checkClose(sum, 0.933, 1e-12, "total p sum");
        checkClose(VeinTable.TOTAL_PROBABILITY, sum, 1e-12, "TOTAL_PROBABILITY");
    }

    // ------------------------------------------------------------------
    // 3. 参数合法性 + 方块硬度/镐档与 VeinDef.toolTier 一致
    // ------------------------------------------------------------------
    private static void checkTableParams(ServerLevel level, BlockPos refPos) {
        int minY = level.getMinY();
        int maxY = level.getMaxY();
        for (VeinDef def : VeinTable.ALL) {
            String id = def.id();
            check(def.rx() > 0 && def.ry() > 0 && def.rz() > 0, id + ": 半轴必须 > 0");
            check(def.rx() <= 30 && def.rz() <= 30, id + ": 半轴过大 " + def.rx() + "/" + def.rz());
            check(VeinSampler.CELL_SIZE - 2 * def.rx() - 2 * VeinSampler.CENTER_MARGIN > 0, id + ": cell 放不下 x 方向");
            check(VeinSampler.CELL_SIZE - 2 * def.rz() - 2 * VeinSampler.CENTER_MARGIN > 0, id + ": cell 放不下 z 方向");
            check(def.minY() + def.ry() <= def.maxY() - def.ry(), id + ": 中心 y 带为空 [" + def.minY() + "," + def.maxY() + "] ry=" + def.ry());
            check(def.maxY() - def.minY() - 2 * def.ry() + 1 > 0, id + ": cy 取值范围必须 > 0");
            check(def.minY() >= minY && def.maxY() <= maxY, id + ": 中心 y 带超出世界 [" + minY + "," + maxY + "]");
            // 噪声竖直不外溢：ry=10 时 (1+1/10)²=1.21 > 1.2，故 |dy|>ry 绝不可能在脉内
            double firstOut = Math.pow((def.ry() + 1.0) / def.ry(), 2);
            check(firstOut > 1.20, id + ": ry=" + def.ry() + " 会让噪声竖直外溢 (value at ry+1 = " + firstOut + ")");
            // 噪声水平外溢不超过 2 格：rx=26 时 (1+3/26)²=1.244 > 1.2、rx=22 时 (1+2/22)²=1.19 可能 <1.2
            check(Math.pow((def.rx() + 3.0) / def.rx(), 2) > 1.20, id + ": x 方向噪声可能外溢超过 2 格");
            check(Math.pow((def.rz() + 3.0) / def.rz(), 2) > 1.20, id + ": z 方向噪声可能外溢超过 2 格");

            int mb = def.outputMb();
            int fuel = def.fuelTicks();
            boolean coal = def.family().equals(VeinDef.FAMILY_COAL);
            boolean pyrite = def.family().equals(VeinDef.FAMILY_PYRITE);
            if (coal) {
                check(mb == 0 && fuel > 0, id + ": 煤脉必须 mB=0 且 fuel>0");
                check(fuel == 400 || fuel == 800 || fuel == 1600, id + ": 煤 fuelTicks=" + fuel + " 不在 400/800/1600");
                check(def.grade().equals(VeinDef.GRADE_FUEL), id + ": 煤脉 grade 应为 fuel");
            } else if (pyrite) {
                check(mb == 0 && fuel == 0, id + ": 黄铁矿脉必须 mB=0、fuel=0");
                check(def.grade().equals(VeinDef.GRADE_SULFUR), id + ": 黄铁矿脉 grade 应为 sulfur");
            } else {
                check(mb > 0 && fuel == 0, id + ": 金属矿脉必须 mB>0、fuel=0");
                check(mb == 100 || mb == 300 || mb == 500 || mb == 800, id + ": mB=" + mb + " 不在 100/300/500/800");
                String expectedGrade = mb == 100 ? VeinDef.GRADE_POOR : mb == 300 ? VeinDef.GRADE_MEDIUM
                        : mb == 500 ? VeinDef.GRADE_RICH : VeinDef.GRADE_FINE;
                check(def.grade().equals(expectedGrade), id + ": grade=" + def.grade() + " 应与 mB=" + mb + " 对应 " + expectedGrade);
            }
            check(def.probability() > 0.0 && def.probability() < 1.0, id + ": p 非法 " + def.probability());
            check(def.toolTier().equals(VeinDef.TIER_STONE) || def.toolTier().equals(VeinDef.TIER_IRON), id + ": 未知镐档 " + def.toolTier());

            BlockState state = def.block().defaultBlockState();
            float hardness = state.getDestroySpeed(level, refPos);
            float expectedHardness = def.toolTier().equals(VeinDef.TIER_STONE) ? 3.0F : 4.5F;
            check(Math.abs(hardness - expectedHardness) < 1e-6, id + ": hardness=" + hardness + " 期望 " + expectedHardness + " (tier " + def.toolTier() + ")");
            check(state.requiresCorrectToolForDrops(), id + ": 矿脉方块必须 requiresCorrectToolForDrops");
        }
    }

    // ------------------------------------------------------------------
    // 4. 维度盐
    // ------------------------------------------------------------------
    private static void checkDimSalt() {
        long overworld = VeinSampler.dimSalt(Level.OVERWORLD);
        check(overworld == VeinSampler.dimSalt(Level.OVERWORLD), "dimSalt 必须确定");
        check(VeinSampler.dimSalt("minecraft:overworld") == overworld, "dimSalt(ResourceKey) 应与 dimSalt(id) 一致");
        check(overworld == refDimSalt("minecraft:overworld"), "dimSalt 应与独立 FNV-1a64+splitmix 实现一致");
        long nether = VeinSampler.dimSalt(Level.NETHER);
        long end = VeinSampler.dimSalt(Level.END);
        check(overworld != nether && overworld != end && nether != end, "三个维度盐必须互不相同");
        check(nether == refDimSalt("minecraft:the_nether") && end == refDimSalt("minecraft:the_end"), "下界/末地盐不匹配参考实现");
    }

    // ------------------------------------------------------------------
    // 5. 采样确定性（对照独立参考实现）
    // ------------------------------------------------------------------
    private static void checkSamplerDeterminism() {
        int[] densities = {0, 50, 100, 107, 108, 200, 1000};
        int[][] cells = {{0, 0}, {1, 0}, {-1, -1}, {7, 13}, {-123, 456}, {1000, -2000}};
        long[] seeds = {TEST_SEED, 0L, -1L, Long.MIN_VALUE};
        long[] salts = {VeinSampler.dimSalt(Level.OVERWORLD), VeinSampler.dimSalt(Level.NETHER)};
        for (long seed : seeds) {
            for (long salt : salts) {
                for (int[] cell : cells) {
                    for (int density : densities) {
                        String where = "seed=" + seed + " salt=" + Long.toHexString(salt) + " cell=" + cell[0] + "," + cell[1] + " d=" + density;
                        VeinHit a = VeinSampler.sampleCell(seed, salt, cell[0], cell[1], density);
                        VeinHit b = VeinSampler.sampleCell(seed, salt, cell[0], cell[1], density);
                        check(a.isPresent() == b.isPresent(), where + ": 重复采样 present 不一致");
                        if (a.isPresent()) {
                            check(a.def() == b.def() && a.centerX() == b.centerX() && a.centerY() == b.centerY()
                                    && a.centerZ() == b.centerZ() && a.shapeSeed() == b.shapeSeed(), where + ": 重复采样结果不一致");
                        }
                        RefHit ref = refSample(seed, salt, cell[0], cell[1], density);
                        checkSameHit(a, ref, where);
                        if (a.isPresent()) {
                            VeinDef def = a.def();
                            int baseX = cell[0] * 64;
                            int baseZ = cell[1] * 64;
                            check(a.cellX() == cell[0] && a.cellZ() == cell[1], where + ": cell 索引记录错误");
                            check(a.centerX() >= baseX + def.rx() + 3 && a.centerX() <= baseX + 60 - def.rx(), where + ": centerX 超出预期范围 " + a.centerX());
                            check(a.centerZ() >= baseZ + def.rz() + 3 && a.centerZ() <= baseZ + 60 - def.rz(), where + ": centerZ 超出预期范围 " + a.centerZ());
                            check(a.centerX() >= baseX && a.centerX() < baseX + 64 && a.centerZ() >= baseZ && a.centerZ() < baseZ + 64, where + ": 中心必须在 cell 内");
                            check(a.centerY() >= def.minY() + def.ry() && a.centerY() <= def.maxY() - def.ry(), where + ": centerY " + a.centerY() + " 不在 [" + (def.minY() + def.ry()) + "," + (def.maxY() - def.ry()) + "]");
                            // 整条椭球（含噪声外溢 2 格）必须落在 cell 内
                            check(a.centerX() - def.rx() - 2 >= baseX && a.centerX() + def.rx() + 2 < baseX + 64, where + ": x 方向椭球超出 cell");
                            check(a.centerZ() - def.rz() - 2 >= baseZ && a.centerZ() + def.rz() + 2 < baseZ + 64, where + ": z 方向椭球超出 cell");
                            // 注意：VeinDef.minY()/maxY() 是**中心** y 带；VeinHit.minY()/maxY() 是椭球深度范围 cy±ry（勘探锤播报用）
                            check(a.minY() == a.centerY() - def.ry() && a.maxY() == a.centerY() + def.ry(), where + ": 深度范围应 = cy±ry");
                            check(a.minY() >= def.minY() && a.maxY() <= def.maxY(), where + ": 深度范围应落在中心带内");
                        }
                    }
                }
            }
        }
        // 边界密度：density=0 全空；density=108 归一化后永不为空
        for (int[] cell : cells) {
            check(!VeinSampler.sampleCell(TEST_SEED, salts[0], cell[0], cell[1], 0).isPresent(), "density=0 必须全空");
            check(VeinSampler.sampleCell(TEST_SEED, salts[0], cell[0], cell[1], 108).isPresent(), "density=108 归一化后不应有空 cell");
        }
        // 换 seed / salt 至少部分 cell 结果不同（防止种子/盐未参与哈希）
        int diffs = 0;
        long otherSalt = VeinSampler.dimSalt(Level.NETHER);
        for (int[] cell : cells) {
            VeinHit h1 = VeinSampler.sampleCell(TEST_SEED, salts[0], cell[0], cell[1], 100);
            VeinHit h2 = VeinSampler.sampleCell(TEST_SEED + 1, otherSalt, cell[0], cell[1], 100);
            boolean same = h1.isPresent() == h2.isPresent()
                    && (!h1.isPresent() || (h1.def() == h2.def() && h1.centerX() == h2.centerX() && h1.centerZ() == h2.centerZ()));
            if (!same) {
                diffs++;
            }
        }
        check(diffs > 0, "换 seed/salt 后所有采样 cell 结果都相同，种子/盐未生效");
    }

    private static void checkSamplerDistribution() {
        checkDistribution(0);
        checkDistribution(50);
        checkDistribution(100);
        checkDistribution(200);
    }

    private static void checkDistribution(int density) {
        final int n = 100;
        final int totalCells = n * n;
        long salt = VeinSampler.dimSalt(Level.OVERWORLD);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (VeinDef def : VeinTable.ALL) {
            counts.put(def.id(), 0);
        }
        int empty = 0;
        for (int cx = 0; cx < n; cx++) {
            for (int cz = 0; cz < n; cz++) {
                VeinHit hit = VeinSampler.sampleCell(TEST_SEED, salt, cx, cz, density);
                if (hit.isPresent()) {
                    counts.merge(hit.def().id(), 1, Integer::sum);
                } else {
                    empty++;
                }
            }
        }
        String where = "density=" + density;
        if (density == 0) {
            check(empty == totalCells, where + ": 应全空, empty=" + empty);
            return;
        }
        double factor = density / 100.0;
        double total = VeinTable.TOTAL_PROBABILITY * factor;
        boolean normalized = total > 1.0;
        double emptyP = normalized ? 0.0 : 1.0 - total;
        double emptyExpected = totalCells * emptyP;
        double emptySigma = Math.sqrt(totalCells * emptyP * (1.0 - emptyP));
        check(Math.abs(empty - emptyExpected) <= 5.0 * emptySigma + 2.0, where + ": 空 cell 数 " + empty + " 期望 " + emptyExpected + " ± " + (5.0 * emptySigma + 2.0));
        double weightTotal = Math.max(1.0, total);
        double familySum = 0.0;
        for (GuideRow row : GUIDE) {
            double p = row.p() * factor / weightTotal;
            double expected = totalCells * p;
            double sigma = Math.sqrt(totalCells * p * (1.0 - p));
            int actual = counts.get(row.id());
            check(Math.abs(actual - expected) <= 5.0 * sigma + 2.0,
                    where + ": " + row.id() + " count=" + actual + " expected≈" + (Math.round(expected * 100) / 100.0) + " ± " + (Math.round((5.0 * sigma + 2.0) * 100) / 100.0));
        }
        for (String family : new String[]{"iron", "copper", "gold", "coal", "pyrite"}) {
            double famP = VeinTable.familyProbability(family) * factor / weightTotal;
            familySum += famP;
            double expected = totalCells * famP;
            double sigma = Math.sqrt(totalCells * famP * (1.0 - famP));
            int actual = 0;
            for (VeinDef def : VeinTable.byFamily(family)) {
                actual += counts.get(def.id());
            }
            check(Math.abs(actual - expected) <= 5.0 * sigma + 2.0, where + ": family " + family + " count=" + actual + " expected≈" + expected + " ± " + (5.0 * sigma + 2.0));
        }
        int sumCounts = empty;
        for (int c : counts.values()) {
            sumCounts += c;
        }
        check(sumCounts == totalCells, where + ": 计数和 " + sumCounts + " != " + totalCells);
        if (!normalized) {
            checkClose(familySum, total, 1e-12, where + ": 族概率和应等于 total");
        } else {
            checkClose(familySum, 1.0, 1e-12, where + ": 归一化族概率和应为 1");
        }
    }

    // ------------------------------------------------------------------
    // 6. 噪声与椭球
    // ------------------------------------------------------------------
    private static void checkNoiseEllipsoid() {
        // 噪声：确定性、范围 [-1,1)、种间敏感
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (int i = 0; i < 1500; i++) {
            int x = i * 7 - 3000;
            int y = i * 5 - 100;
            int z = i * 13 + 17;
            double v = VeinSampler.noise3D(x, y, z, 0xABCDEF123L);
            check(v == VeinSampler.noise3D(x, y, z, 0xABCDEF123L), "noise3D 必须确定");
            check(v >= -1.0 && v < 1.0, "noise3D 越界: " + v);
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        check(max - min > 0.5, "noise3D 取值范围过窄: " + min + " .. " + max);
        check(VeinSampler.noise3D(3, 4, 5, 0xABCDEF123L) != VeinSampler.noise3D(3, 4, 5, 0x123456789ABCDEF0L), "noise3D 应对 shapeSeed 敏感");

        VeinDef def = VeinTable.byId("iron_ore_hematite");
        check(def != null, "missing iron_ore_hematite");
        VeinHit hit = new VeinHit(def, 0, 0, 100, 0, 100, 0x123456789ABCDEF0L, def.probability());
        int rx = def.rx();
        int ry = def.ry();
        int rz = def.rz();
        check(VeinSampler.isInside(hit, 100, 0, 100), "中心方块必须在脉内");
        checkClose(VeinSampler.ellipsoidValue(hit, 100 + rx, 0, 100), 1.0, 1e-12, "x 半轴处椭球值");
        checkClose(VeinSampler.ellipsoidValue(hit, 100, ry, 100), 1.0, 1e-12, "y 半轴处椭球值");
        checkClose(VeinSampler.ellipsoidValue(hit, 100, 0, 100 - rz), 1.0, 1e-12, "z 半轴处椭球值");

        int insideCount = 0;
        int tested = 0;
        for (int x = 100 - rx - 4; x <= 100 + rx + 4; x++) {
            for (int z = 100 - rz - 4; z <= 100 + rz + 4; z++) {
                for (int y = -ry - 2; y <= ry + 2; y++) {
                    double value = VeinSampler.ellipsoidValue(hit, x, y, z);
                    double noise = VeinSampler.noise3D(x, y, z, hit.shapeSeed());
                    boolean inside = VeinSampler.isInside(hit, x, y, z);
                    tested++;
                    if (inside) {
                        insideCount++;
                        check(value + 0.20 * noise < 1.0, "isInside 与公式不符 at " + x + "," + y + "," + z);
                        check(Math.abs(x - 100) <= rx + 2 && Math.abs(z - 100) <= rz + 2 && Math.abs(y) <= ry,
                                "脉内方块超出扫描范围/外溢过大 at " + x + "," + y + "," + z + " value=" + value);
                    } else {
                        check(!(value + 0.20 * noise < 1.0), "isInside=false 但公式成立 at " + x + "," + y + "," + z);
                    }
                    if (value >= 1.25) {
                        check(!inside, "value≥1.25 必须不在脉内 at " + x + "," + y + "," + z + " value=" + value);
                    }
                    if (value <= 0.75) {
                        check(inside, "value≤0.75 必须在脉内 at " + x + "," + y + "," + z + " value=" + value);
                    }
                }
            }
        }
        check(tested > 10000 && insideCount > 1000, "椭球检查样本过少: tested=" + tested + " inside=" + insideCount);
        check(!VeinSampler.contains(VeinHit.absent(0, 0), new BlockPos(0, 0, 0)), "空 hit 的 contains 应为 false");
        check(VeinSampler.contains(hit, new BlockPos(100, 0, 100)), "contains(中心) 应为 true");
    }

    // ------------------------------------------------------------------
    // 7. 最近矿脉公式
    // ------------------------------------------------------------------
    private static void checkNearestFormula() {
        long salt = VeinSampler.dimSalt(Level.OVERWORLD);
        double[][] queries = {{8, 8}, {0.5, 0.5}, {-100, 77.3}, {1000.5, -250.25}, {37.25, -61.75}, {128, 128}, {-64.5, 64.5}};
        int[] radii = {32, 96, 128, 512};
        long[] seeds = {TEST_SEED, 123456789L};
        for (long seed : seeds) {
            for (double[] q : queries) {
                for (int radius : radii) {
                    String where = "seed=" + seed + " q=" + q[0] + "," + q[1] + " r=" + radius;
                    VeinHit hit = VeinSampler.nearestVein(seed, salt, q[0], q[1], radius, 100);
                    RefHit ref = refNearest(seed, salt, q[0], q[1], radius, 100);
                    checkSameHit(hit, ref, where);
                    if (hit != null) {
                        double d = Math.hypot(hit.centerX() + 0.5 - q[0], hit.centerZ() + 0.5 - q[1]);
                        checkClose(hit.horizontalDistance(q[0], q[1]), d, 1e-12, where + ": horizontalDistance");
                        check(d <= radius, where + ": 返回的矿脉距离 " + d + " 超过半径 " + radius);
                        // 方向索引与 atan2 扇区公式独立核对
                        double angle = Math.toDegrees(Math.atan2(hit.centerZ() + 0.5 - q[1], hit.centerX() + 0.5 - q[0]));
                        int expectedDir = Math.floorMod((int) Math.floor((angle + 22.5) / 45.0), 8);
                        check(ProspectorItem.directionIndex(hit.dx(q[0]), hit.dz(q[1])) == expectedDir, where + ": directionIndex 与 atan2 不一致");
                    }
                }
            }
        }
        check(VeinSampler.nearestVein(TEST_SEED, salt, 8, 8, 0, 100) == null, "radius=0 应返回 null");
        check(VeinSampler.nearestVein(TEST_SEED, salt, 8, 8, -5, 100) == null, "radius<0 应返回 null");
        // 半径边界：query (2,2) 半径 1 只覆盖 cell (0,0)，而该 cell 的矿脉中心 cx ≥ 11 → 距离 ≥ 9.5 > 1 → 必为 null
        check(VeinSampler.nearestVein(TEST_SEED, salt, 2.0, 2.0, 1, 100) == null, "半径 1 的 query(2,2) 不应命中 cell(0,0) 的矿脉");
        // 同一 query 放大到 96 格：结果必须与参考实现一致（若 cell(0,0) 有脉且中心 ≤96 则应命中）
        VeinHit wide = VeinSampler.nearestVein(TEST_SEED, salt, 2.0, 2.0, 96, 100);
        checkSameHit(wide, refNearest(TEST_SEED, salt, 2.0, 2.0, 96, 100), "q=2,2 r=96");
        // 半径增大不会让最近矿脉变远（单调性）
        VeinHit small = VeinSampler.nearestVein(TEST_SEED, salt, 8.0, 8.0, 32, 100);
        VeinHit big = VeinSampler.nearestVein(TEST_SEED, salt, 8.0, 8.0, 128, 100);
        if (small != null && big != null) {
            check(small.horizontalDistance(8.0, 8.0) <= big.horizontalDistance(8.0, 8.0) + 1e-9, "半径增大后最近距离不应变大");
        }
        // density=0 → 没有矿脉
        check(VeinSampler.nearestVein(TEST_SEED, salt, 8, 8, 512, 0) == null, "density=0 时 nearestVein 应为 null");
    }

    // ------------------------------------------------------------------
    // 8. 方向与文案结构
    // ------------------------------------------------------------------
    private static void checkDirectionMessage() {
        // 8 向：正东=0 起顺时针（+z 为南）
        double[][] vectors = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
        String[] names = {"east", "southeast", "south", "southwest", "west", "northwest", "north", "northeast"};
        for (int i = 0; i < 8; i++) {
            check(ProspectorItem.directionIndex(vectors[i][0], vectors[i][1]) == i, "directionIndex(" + vectors[i][0] + "," + vectors[i][1] + ") != " + i);
            check(ProspectorItem.directionName(i).equals(names[i]), "directionName(" + i + ") = " + ProspectorItem.directionName(i));
            check(ProspectorItem.directionKey(i).equals("mineralindustry.direction." + names[i]), "directionKey(" + i + ")");
        }
        // 扇区边界：22.4° 属东、22.6° 属东南；-22.4° 属东、-22.6° 属东北；180° 属西
        check(ProspectorItem.directionIndex(Math.cos(Math.toRadians(22.4)), Math.sin(Math.toRadians(22.4))) == 0, "22.4° 应为 east");
        check(ProspectorItem.directionIndex(Math.cos(Math.toRadians(22.6)), Math.sin(Math.toRadians(22.6))) == 1, "22.6° 应为 southeast");
        check(ProspectorItem.directionIndex(Math.cos(Math.toRadians(-22.4)), Math.sin(Math.toRadians(-22.4))) == 0, "-22.4° 应为 east");
        check(ProspectorItem.directionIndex(Math.cos(Math.toRadians(-22.6)), Math.sin(Math.toRadians(-22.6))) == 7, "-22.6° 应为 northeast");
        check(ProspectorItem.directionIndex(-1, 0) == 4 && ProspectorItem.directionIndex(-1, -1e-12) == 4, "正西应为 west");

        VeinDef def = VeinTable.byId("iron_ore_hematite");
        VeinHit hit = new VeinHit(def, 0, 0, 100, 0, 100, 1L, def.probability());

        // 近距（10 格正东）：铁族赤铁矿 → 贫/富？mB=5 → rich
        Component near = ProspectorItem.foundMessage(hit, 90.5, 100.5);
        TranslatableContents contents = (TranslatableContents) near.getContents();
        check(contents.getKey().equals(ProspectorItem.KEY_FOUND), "found 主键 " + contents.getKey());
        Object[] args = contents.getArgs();
        check(args.length == 6, "found 需要 6 个参数, got " + args.length);
        check(args[0] instanceof Component c0 && ((TranslatableContents) c0.getContents()).getKey().equals("mineralindustry.vein.iron_ore_hematite"), "arg0 应为矿脉名组件");
        check(args[1] instanceof Component c1 && ((TranslatableContents) c1.getContents()).getKey().equals("mineralindustry.direction.east"), "arg1 应为方向组件");
        check(args[2] instanceof Integer i2 && i2 == 10, "arg2 应为距离 10, got " + args[2]);
        // 合成 hit：中心 (100, 0, 100)，赤铁矿 ry=10 → 深度范围 cy±ry = -10..10（VeinHit.minY()/maxY() 即椭球范围）
        check(args[3] instanceof Integer i3 && i3 == -10, "arg3 应为深度下界 -10, got " + args[3]);
        check(args[4] instanceof Integer i4 && i4 == 10, "arg4 应为深度上界 10, got " + args[4]);
        check(args[5] instanceof Component c5 && ((TranslatableContents) c5.getContents()).getKey().equals("mineralindustry.grade.rich"), "arg5 应为品位组件");
        List<Component> nearSiblings = near.getSiblings();
        check(nearSiblings.size() == 2, "≤32 格应追加「 · 就在脚下」两个兄弟节点, got " + nearSiblings.size());
        check(nearSiblings.get(0).getString().equals(" · "), "分隔符应为 ' · ', got '" + nearSiblings.get(0).getString() + "'");
        check(nearSiblings.get(1).getContents() instanceof TranslatableContents tc && tc.getKey().equals(ProspectorItem.KEY_NEAR), "第二个兄弟节点应为 near 键");
        check(ProspectorItem.KEY_NEAR.equals("mineralindustry.message.prospector_near"), "KEY_NEAR");
        check(ProspectorItem.KEY_FOUND.equals("mineralindustry.message.prospector_found"), "KEY_FOUND");
        check(ProspectorItem.KEY_NONE.equals("mineralindustry.message.prospector_none"), "KEY_NONE");
        check(ProspectorItem.KEY_COOLDOWN.equals("mineralindustry.message.prospector_cooldown"), "KEY_COOLDOWN");
        check(ProspectorItem.NEAR_DISTANCE == 32, "NEAR_DISTANCE 应为 32");

        // 远距（南偏西 1 格、50 格）：dx=-1,dz=50 → atan2≈91.1° → south；不加 near
        Component far = ProspectorItem.foundMessage(hit, 100.5 + 1.0, 100.5 - 50.0);
        Object[] farArgs = ((TranslatableContents) far.getContents()).getArgs();
        check(far.getSiblings().isEmpty(), ">32 格不应追加 near");
        check(farArgs[1] instanceof Component cf && ((TranslatableContents) cf.getContents()).getKey().equals("mineralindustry.direction.south"), "dx=-1,dz=50 应约 south");
        check(farArgs[2] instanceof Integer ifar && ifar == 50, "arg2 应为 50, got " + farArgs[2]);

        // near 阈值边界：32.4 → 32 加；32.6 → 33 不加
        Component at32 = ProspectorItem.foundMessage(hit, 100.5 - 32.4, 100.5);
        check(at32.getSiblings().size() == 2, "距离 32.4 取整 32 应追加 near");
        Component at33 = ProspectorItem.foundMessage(hit, 100.5 - 32.6, 100.5);
        check(at33.getSiblings().isEmpty(), "距离 32.6 取整 33 不应追加 near");
        Object[] at33Args = ((TranslatableContents) at33.getContents()).getArgs();
        check(at33Args[2] instanceof Integer i33 && i33 == 33, "32.6 应取整为 33");

        // 正北/正西等方向也核对（dx=-10, dz=0 → west；dx=0, dz=-10 → north）
        Component west = ProspectorItem.foundMessage(hit, 110.5, 100.5);
        Object[] westArgs = ((TranslatableContents) west.getContents()).getArgs();
        check(westArgs[1] instanceof Component c && ((TranslatableContents) c.getContents()).getKey().equals("mineralindustry.direction.west"), "dx=-10 应为 west");
        Component north = ProspectorItem.foundMessage(hit, 100.5, 110.5);
        Object[] northArgs = ((TranslatableContents) north.getContents()).getArgs();
        check(northArgs[1] instanceof Component c && ((TranslatableContents) c.getContents()).getKey().equals("mineralindustry.direction.north"), "dz=-10 应为 north");

        // 未发现文案
        Component none = ProspectorItem.noneMessage(96);
        TranslatableContents noneContents = (TranslatableContents) none.getContents();
        check(noneContents.getKey().equals(ProspectorItem.KEY_NONE), "none 键 " + noneContents.getKey());
        check(noneContents.getArgs().length == 1 && noneContents.getArgs()[0] instanceof Integer r && r == 96, "none 参数应为搜索半径 96");
    }

    // ------------------------------------------------------------------
    // 9. 可替换岩石谓词
    // ------------------------------------------------------------------
    private static void checkHostPredicate() {
        Block[] hosts = {Blocks.STONE, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE, Blocks.DEEPSLATE, Blocks.TUFF,
                Blocks.NETHERRACK, Blocks.END_STONE};
        for (Block b : hosts) {
            check(VeinSampler.isVeinHost(b.defaultBlockState()), "应可替换: " + b);
        }
        Block[] nonHosts = {Blocks.AIR, Blocks.WATER, Blocks.LAVA, Blocks.DIRT, Blocks.GRAVEL, Blocks.SAND, Blocks.GRASS_BLOCK,
                Blocks.OAK_LOG, Blocks.GLASS, Blocks.BEDROCK, Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE, Blocks.COAL_ORE,
                Blocks.DEEPSLATE_COAL_ORE, Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_DIAMOND_ORE, Blocks.GOLD_ORE, Blocks.LAPIS_ORE};
        for (Block b : nonHosts) {
            check(!VeinSampler.isVeinHost(b.defaultBlockState()), "不应可替换: " + b);
        }
        for (VeinDef def : VeinTable.ALL) {
            check(!VeinSampler.isVeinHost(def.block().defaultBlockState()), "已有矿脉方块不应被替换: " + def.id());
        }
    }

    // ------------------------------------------------------------------
    // 10. 勘探锤物品
    // ------------------------------------------------------------------
    private static void checkProspectorItem() {
        ProspectorItem item = MineralItems.PROSPECTOR.get();
        check(item instanceof ProspectorItem, "PROSPECTOR 应为 ProspectorItem");
        check(item.getDescriptionId().equals("item.mineralindustry.prospector"), "descriptionId=" + item.getDescriptionId());
        check(new ItemStack(item).getMaxStackSize() == 1, "勘探锤应 stacksTo(1)");
        check(ProspectorItem.KEY_FOUND.startsWith("mineralindustry.message.prospector_"), "翻译键前缀");
        check(ProspectorItem.KEY_NEAR.startsWith("mineralindustry.message.prospector_"), "翻译键前缀");
        check(ProspectorItem.KEY_NONE.startsWith("mineralindustry.message.prospector_"), "翻译键前缀");
        check(ProspectorItem.DIRECTION_NAMES.length == 8, "8 向名称数量");
    }

    // ------------------------------------------------------------------
    // 11. 真实放置：在附近 3×3 cell 里选矿脉写入世界并逐格核对
    // ------------------------------------------------------------------
    private static void checkPlaceGeneration(ServerLevel level, int x, int z) throws Exception {
        long seed = level.getSeed();
        long salt = VeinSampler.dimSalt(level.getLevel().dimension());
        int density = VeinSampler.configuredDensityPercent();
        int baseCellX = Math.floorDiv(x, 64);
        int baseCellZ = Math.floorDiv(z, 64);
        List<VeinHit> all = new ArrayList<>();
        for (int dx = 0; dx < 3; dx++) {
            for (int dz = 0; dz < 3; dz++) {
                VeinHit h = VeinSampler.sampleCell(seed, salt, baseCellX + dx, baseCellZ + dz, density);
                if (h.isPresent()) {
                    all.add(h);
                }
            }
        }
        if (all.isEmpty()) {
            check(density == 0, "附近 3×3 cell 没有矿脉但 density=" + density + " (seed=" + seed + ")");
            // density=0：place 必须是 no-op 并返回 false
            int chunkMinX = (baseCellX * 64) & ~15;
            int chunkMinZ = (baseCellZ * 64) & ~15;
            for (int cx = baseCellX * 4; cx <= baseCellX * 4 + 3; cx++) {
                for (int cz = baseCellZ * 4; cz <= baseCellZ * 4 + 3; cz++) {
                    level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, true);
                }
            }
            FeaturePlaceContext<NoneFeatureConfiguration> ctx = new FeaturePlaceContext<>(Optional.empty(), level,
                    level.getChunkSource().getGenerator(), RandomSource.create(7L), new BlockPos(chunkMinX, level.getMinY(), chunkMinZ),
                    NoneFeatureConfiguration.INSTANCE);
            check(!MineralFeatures.VEIN.get().place(ctx), "density=0 时 place 应返回 false");
            return;
        }
        all.sort(Comparator.comparingInt(VeinHit::centerY).thenComparingInt(VeinHit::centerX).thenComparingInt(VeinHit::centerZ));
        List<VeinHit> chosen = new ArrayList<>();
        addUnique(chosen, all.get(0));
        addUnique(chosen, all.get(all.size() - 1));
        for (VeinHit h : all) {
            if (!h.def().family().equals(all.get(0).def().family())) {
                addUnique(chosen, h);
                break;
            }
        }
        LOGGER.info("{} place_generation: {} veins in cells {}..{},{}..{}, testing {}", TAG, all.size(),
                baseCellX, baseCellX + 2, baseCellZ, baseCellZ + 2, chosen);
        for (VeinHit hit : chosen) {
            placeOneVein(level, hit);
        }
    }

    private static void addUnique(List<VeinHit> list, VeinHit hit) {
        for (VeinHit other : list) {
            if (other.cellX() == hit.cellX() && other.cellZ() == hit.cellZ()) {
                return;
            }
        }
        list.add(hit);
    }

    private static void placeOneVein(ServerLevel level, VeinHit hit) {
        VeinDef def = hit.def();
        int cellBaseX = hit.cellX() * 64;
        int cellBaseZ = hit.cellZ() * 64;
        for (int ccx = hit.cellX() * 4; ccx <= hit.cellX() * 4 + 3; ccx++) {
            for (int ccz = hit.cellZ() * 4; ccz <= hit.cellZ() * 4 + 3; ccz++) {
                level.getChunkSource().getChunk(ccx, ccz, ChunkStatus.FULL, true);
            }
        }
        int cx = hit.centerX();
        int cy = hit.centerY();
        int cz = hit.centerZ();
        int rx = def.rx() + VeinSampler.EXTENT_MARGIN;
        int ry = def.ry();
        int rz = def.rz() + VeinSampler.EXTENT_MARGIN;
        int bx0 = cx - rx;
        int bx1 = cx + rx;
        int bz0 = cz - rz;
        int bz1 = cz + rz;
        int by0 = cy - ry;
        int by1 = cy + ry;
        check(bx0 >= cellBaseX && bx1 < cellBaseX + 64, "x 方向椭球+外溢超出 cell: " + hit);
        check(bz0 >= cellBaseZ && bz1 < cellBaseZ + 64, "z 方向椭球+外溢超出 cell: " + hit);
        check(by0 >= level.getMinY() && by1 <= level.getMaxY(), "y 范围超出世界: " + hit);

        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int bx = bx0; bx <= bx1; bx++) {
            for (int bz = bz0; bz <= bz1; bz++) {
                for (int by = by0; by <= by1; by++) {
                    pos.set(bx, by, bz);
                    level.setBlock(pos, stone, 2);
                }
            }
        }

        int chunkMinX = cx & ~15;
        int chunkMinZ = cz & ~15;
        int chunkMaxX = chunkMinX + 15;
        int chunkMaxZ = chunkMinZ + 15;
        int localX = cx & 15;
        int localZ = cz & 15;
        // 偏移后仍留在中心区块内（同一区块才会被这次 place 处理）
        int xNear = localX >= 8 ? -2 : 2;
        int xFar = localX >= 8 ? -3 : 3;
        int zNear = localZ >= 8 ? -2 : 2;
        int zFar = localZ >= 8 ? -3 : 3;

        BlockState target = def.block().defaultBlockState();
        Block otherOre = def.block() == MineralBlocks.GOLD_ORE_NATIVE.get()
                ? MineralBlocks.IRON_ORE_POOR.get() : MineralBlocks.GOLD_ORE_NATIVE.get();
        Map<Long, BlockState> markers = new LinkedHashMap<>();
        // 必须保持不变的标记（全部在中心区块内）
        markers.put(BlockPos.asLong(cx, cy, cz), Blocks.BEDROCK.defaultBlockState());            // 基岩
        markers.put(BlockPos.asLong(cx + xNear, cy, cz), Blocks.DIRT.defaultBlockState());      // 泥土
        markers.put(BlockPos.asLong(cx + xFar, cy, cz), Blocks.IRON_ORE.defaultBlockState());   // 已有（原版）矿
        markers.put(BlockPos.asLong(cx, cy, cz + zNear), Blocks.AIR.defaultBlockState());       // 空气/洞穴
        markers.put(BlockPos.asLong(cx, cy, cz + zFar), Blocks.GLASS.defaultBlockState());      // 玻璃/非目标
        markers.put(BlockPos.asLong(cx, cy + 1, cz), otherOre.defaultBlockState());             // 已有其他矿脉矿
        markers.put(BlockPos.asLong(cx, cy + 3, cz), Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState()); // 已有深板岩矿
        markers.put(BlockPos.asLong(cx, cy - 3, cz), Blocks.GRAVEL.defaultBlockState());        // 砂砾
        // 唯一应该被替换的标记：深板岩（中心上方 2 格内必在脉内）
        markers.put(BlockPos.asLong(cx, cy - 2, cz), Blocks.DEEPSLATE.defaultBlockState());
        for (Map.Entry<Long, BlockState> e : markers.entrySet()) {
            pos.set(BlockPos.getX(e.getKey()), BlockPos.getY(e.getKey()), BlockPos.getZ(e.getKey()));
            level.setBlock(pos, e.getValue(), 2);
        }

        // 记录：穴内但在中心区块之外的格子（4 个方向 × 3 格偏移 × 所有 y），place 之后必须原样不动
        Map<Long, BlockState> outsideProbes = new LinkedHashMap<>();
        for (int y = by0; y <= by1; y++) {
            for (int off = 1; off <= 3; off++) {
                int[][] candidates = {
                        {chunkMaxX + off, y, cz},
                        {chunkMinX - off, y, cz},
                        {cx, y, chunkMaxZ + off},
                        {cx, y, chunkMinZ - off}
                };
                for (int[] c : candidates) {
                    if (!VeinSampler.isInside(hit, c[0], c[1], c[2])) {
                        continue;
                    }
                    long key = BlockPos.asLong(c[0], c[1], c[2]);
                    pos.set(c[0], c[1], c[2]);
                    outsideProbes.put(key, level.getBlockState(pos));
                }
            }
        }
        check(!outsideProbes.isEmpty(), "没有找到位于相邻区块的脉内探测点（该矿脉未跨区块边界）: " + hit);

        FeaturePlaceContext<NoneFeatureConfiguration> ctx = new FeaturePlaceContext<>(Optional.empty(), level,
                level.getChunkSource().getGenerator(), RandomSource.create(1L), new BlockPos(chunkMinX, level.getMinY(), chunkMinZ),
                NoneFeatureConfiguration.INSTANCE);
        boolean placed = MineralFeatures.VEIN.get().place(ctx);
        check(placed, "place() 返回 false，但该矿脉应有可替换石头: " + hit);
        int expectedTargets = compareRegion(level, hit, chunkMinX, chunkMaxX, chunkMinZ, chunkMaxZ, by0, by1, markers, stone, target, "first");
        check(expectedTargets > 0, "期望生成 0 个矿脉方块: " + hit);

        // 幂等：第二次调用返回 false，且不改动任何方块
        boolean placedAgain = MineralFeatures.VEIN.get().place(ctx);
        check(!placedAgain, "第二次 place() 应返回 false（幂等）: " + hit);
        compareRegion(level, hit, chunkMinX, chunkMaxX, chunkMinZ, chunkMaxZ, by0, by1, markers, stone, target, "second");

        // 绝不写邻区块
        for (Map.Entry<Long, BlockState> e : outsideProbes.entrySet()) {
            pos.set(BlockPos.getX(e.getKey()), BlockPos.getY(e.getKey()), BlockPos.getZ(e.getKey()));
            BlockState now = level.getBlockState(pos);
            check(now.getBlock() == e.getValue().getBlock(), "矿脉写到了中心区块之外 at " + pos + ": now=" + now + " before=" + e.getValue());
        }
    }

    /**
     * 核对中心区块内、bbox y 范围内的每一格：期望 = 标记原状态（非标记则石头）在脉内且为可替换岩石时 → 矿脉方块，
     * 否则原状态；实际必须等于期望（由此保证只替换目标岩石、纯单矿种、非脉内不动）。返回期望的矿脉方块数。
     */
    private static int compareRegion(ServerLevel level, VeinHit hit, int x0, int x1, int z0, int z1, int y0, int y1,
            Map<Long, BlockState> markers, BlockState stone, BlockState target, String pass) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int expectedTargets = 0;
        int actualTargets = 0;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    long key = BlockPos.asLong(x, y, z);
                    BlockState old = markers.getOrDefault(key, stone);
                    boolean inside = VeinSampler.isInside(hit, x, y, z);
                    Block expected = inside && VeinSampler.isVeinHost(old) ? target.getBlock() : old.getBlock();
                    pos.set(x, y, z);
                    Block actual = level.getBlockState(pos).getBlock();
                    check(actual == expected, pass + " pass: 坐标 " + x + "," + y + "," + z + " 期望 " + expected + " 实际 " + actual
                            + " (vein=" + hit.def().id() + " inside=" + inside + " old=" + old.getBlock() + ")");
                    if (expected == target.getBlock()) {
                        expectedTargets++;
                    }
                    if (actual == target.getBlock()) {
                        actualTargets++;
                    }
                }
            }
        }
        check(actualTargets == expectedTargets, pass + " pass: 实际矿脉方块数 " + actualTargets + " != 期望 " + expectedTargets + " (vein=" + hit.def().id() + ")");
        return expectedTargets;
    }

    // ==================================================================
    // 独立参考实现（与 VeinSampler 分开重写，用 GUIDE 表而不是 VeinTable）
    // ==================================================================
    private static final class RefRng {
        private long state;

        RefRng(long seed) {
            this.state = seed;
        }

        long nextLong() {
            long z = (state += 0x9E3779B97F4A7C15L);
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        int nextInt(int bound) {
            return (int) ((nextLong() >>> 1) % bound);
        }

        double nextDouble() {
            return (nextLong() >>> 11) * 0x1.0p-53;
        }
    }

    private static long refSplitmix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static long refDimSalt(String dimensionId) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < dimensionId.length(); i++) {
            h ^= dimensionId.charAt(i);
            h *= 0x100000001b3L;
        }
        return refSplitmix(h);
    }

    private static RefHit refSample(long seed, long salt, int cellX, int cellZ, int density) {
        long h = refSplitmix(seed ^ salt ^ (cellX * 0x9E3779B97F4A7C15L) ^ (cellZ * 0xC2B2AE3D27D4EB4FL));
        RefRng rng = new RefRng(h);
        double roll = rng.nextDouble();
        double total = 0.0;
        for (GuideRow row : GUIDE) {
            total += row.p() * density / 100.0;
        }
        double score = total <= 1.0 ? roll : roll * total;
        double acc = 0.0;
        GuideRow chosen = null;
        for (GuideRow row : GUIDE) {
            double w = row.p() * density / 100.0;
            acc += w;
            if (w > 0.0 && score < acc) {
                chosen = row;
                break;
            }
        }
        if (chosen == null) {
            return null;
        }
        int rx = chosen.rx();
        int ry = chosen.ry();
        int rz = chosen.rz();
        int cx = cellX * 64 + rx + 3 + rng.nextInt(64 - 2 * rx - 6);
        int cz = cellZ * 64 + rz + 3 + rng.nextInt(64 - 2 * rz - 6);
        int cy = chosen.minY() + ry + rng.nextInt(chosen.maxY() - chosen.minY() - 2 * ry + 1);
        long shapeSeed = rng.nextLong();
        return new RefHit(chosen.id(), cx, cy, cz, shapeSeed);
    }

    private static RefHit refNearest(long seed, long salt, double x, double z, int radius, int density) {
        if (radius <= 0) {
            return null;
        }
        int minCX = (int) Math.floorDiv((long) Math.floor(x - radius), 64L);
        int maxCX = (int) Math.floorDiv((long) Math.floor(x + radius), 64L);
        int minCZ = (int) Math.floorDiv((long) Math.floor(z - radius), 64L);
        int maxCZ = (int) Math.floorDiv((long) Math.floor(z + radius), 64L);
        RefHit best = null;
        double bestD = Double.MAX_VALUE;
        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                RefHit h = refSample(seed, salt, cx, cz, density);
                if (h == null) {
                    continue;
                }
                double d = Math.hypot(h.centerX() + 0.5 - x, h.centerZ() + 0.5 - z);
                if (d <= radius && d < bestD) {
                    best = h;
                    bestD = d;
                }
            }
        }
        return best;
    }

    private static void checkSameHit(VeinHit hit, RefHit ref, String where) {
        if (ref == null) {
            check(hit == null || !hit.isPresent(), where + ": 期望空 cell，实际 " + hit);
            return;
        }
        check(hit != null && hit.isPresent(), where + ": 期望 " + ref.id() + "，实际空 cell");
        check(hit.def().id().equals(ref.id()), where + ": 矿脉类型期望 " + ref.id() + " 实际 " + hit.def().id());
        check(hit.centerX() == ref.centerX() && hit.centerY() == ref.centerY() && hit.centerZ() == ref.centerZ(),
                where + ": 中心期望 (" + ref.centerX() + "," + ref.centerY() + "," + ref.centerZ() + ") 实际 ("
                        + hit.centerX() + "," + hit.centerY() + "," + hit.centerZ() + ")");
        check(hit.shapeSeed() == ref.shapeSeed(), where + ": shapeSeed 期望 " + Long.toHexString(ref.shapeSeed()) + " 实际 " + Long.toHexString(hit.shapeSeed()));
    }
}
