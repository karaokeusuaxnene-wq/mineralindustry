package com.toolkit.mineralindustry.worldgen;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.toolkit.mineralindustry.MineralBlocks;

/**
 * 17 种矿脉的静态参数表（guide §3.2，行序与 guide 完全一致）。
 *
 * <p>纯 Java 静态表、不放 JSON（v1 简化，见 guide §3.3）。{@link #ALL} 不可变，生成（{@link VeinFeature}）、
 * 探测（{@link com.toolkit.mineralindustry.item.ProspectorItem}）和自测共用这一份数据。</p>
 *
 * <p>逐项 p 之和 = 0.933（空 cell ≈ 6.7%）；guide 粗体 0.953 / 4.7% 为笔误（lead 已确认）。
 * 半轴/中心带/逐项 p 严格照 guide；金属产出的 mB/块按新单位 ×10（100/300/500/800 mB，1000 mB = 1 锭）；体积与单条产量由 {@link VeinDef#volume()} 公式计算
 * （{@code gold_ore_native}、{@code copper_ore_cuprite} 两行 guide 表列体积/锭数与半轴不自洽，以半轴+公式为准）。</p>
 */
public final class VeinTable {
    public static final List<VeinDef> ALL;
    /** 各矿脉逐项概率之和（= 0.933，density=100 时的非空 cell 比例）。 */
    public static final double TOTAL_PROBABILITY;
    private static final Map<String, VeinDef> BY_ID;

    static {
        List<VeinDef> list = new ArrayList<>(17);

        // ---------------- 铁族（熔成 molten_iron）：p 合计 0.40 ----------------
        list.add(new VeinDef("iron_ore_poor", VeinDef.FAMILY_IRON, MineralBlocks.IRON_ORE_POOR,
                100, 0, -8, 72, 26, 9, 26, 0.20, VeinDef.TIER_STONE, VeinDef.GRADE_POOR));
        list.add(new VeinDef("iron_ore_limonite", VeinDef.FAMILY_IRON, MineralBlocks.IRON_ORE_LIMONITE,
                300, 0, -24, 56, 22, 8, 22, 0.10, VeinDef.TIER_STONE, VeinDef.GRADE_MEDIUM));
        list.add(new VeinDef("iron_ore_hematite", VeinDef.FAMILY_IRON, MineralBlocks.IRON_ORE_HEMATITE,
                500, 0, -48, 16, 16, 10, 16, 0.06, VeinDef.TIER_IRON, VeinDef.GRADE_RICH));
        list.add(new VeinDef("iron_ore_magnetite", VeinDef.FAMILY_IRON, MineralBlocks.IRON_ORE_MAGNETITE,
                800, 0, -64, -16, 13, 9, 13, 0.04, VeinDef.TIER_IRON, VeinDef.GRADE_FINE));

        // ---------------- 铜族（熔成 molten_copper）：p 合计 0.29 ----------------
        list.add(new VeinDef("copper_ore_malachite", VeinDef.FAMILY_COPPER, MineralBlocks.COPPER_ORE_MALACHITE,
                100, 0, 0, 88, 24, 9, 24, 0.15, VeinDef.TIER_STONE, VeinDef.GRADE_POOR));
        list.add(new VeinDef("copper_ore_chalcopyrite", VeinDef.FAMILY_COPPER, MineralBlocks.COPPER_ORE_CHALCOPYRITE,
                300, 0, -24, 64, 18, 8, 18, 0.08, VeinDef.TIER_STONE, VeinDef.GRADE_MEDIUM));
        list.add(new VeinDef("copper_ore_chalcocite", VeinDef.FAMILY_COPPER, MineralBlocks.COPPER_ORE_CHALCOCITE,
                500, 0, -48, 8, 13, 9, 13, 0.04, VeinDef.TIER_IRON, VeinDef.GRADE_RICH));
        list.add(new VeinDef("copper_ore_cuprite", VeinDef.FAMILY_COPPER, MineralBlocks.COPPER_ORE_CUPRITE,
                800, 0, -64, -24, 11, 8, 11, 0.02, VeinDef.TIER_IRON, VeinDef.GRADE_FINE));

        // ---------------- 金族（熔成 molten_gold）：p 合计 0.093 ----------------
        list.add(new VeinDef("gold_ore_placer", VeinDef.FAMILY_GOLD, MineralBlocks.GOLD_ORE_PLACER,
                100, 0, 24, 96, 18, 7, 18, 0.04, VeinDef.TIER_IRON, VeinDef.GRADE_POOR));
        list.add(new VeinDef("gold_ore_electrum", VeinDef.FAMILY_GOLD, MineralBlocks.GOLD_ORE_ELECTRUM,
                300, 0, -24, 32, 16, 8, 16, 0.03, VeinDef.TIER_IRON, VeinDef.GRADE_MEDIUM));
        list.add(new VeinDef("gold_ore_calaverite", VeinDef.FAMILY_GOLD, MineralBlocks.GOLD_ORE_CALAVERITE,
                500, 0, -56, 0, 14, 9, 14, 0.015, VeinDef.TIER_IRON, VeinDef.GRADE_RICH));
        list.add(new VeinDef("gold_ore_native", VeinDef.FAMILY_GOLD, MineralBlocks.GOLD_ORE_NATIVE,
                800, 0, -64, -32, 11, 8, 11, 0.008, VeinDef.TIER_IRON, VeinDef.GRADE_FINE));

        // ---------------- 煤族（不可熔；方块本身是燃料，掉自身）：p 合计 0.13 ----------------
        // 每块燃料 400 / 800 / 1600 / 800 tick（原版煤 1,600 tick、煤块 16,000 tick）
        list.add(new VeinDef("coal_ore_lignite", VeinDef.FAMILY_COAL, MineralBlocks.COAL_ORE_LIGNITE,
                0, 400, 16, 96, 22, 9, 22, 0.05, VeinDef.TIER_STONE, VeinDef.GRADE_FUEL));
        list.add(new VeinDef("coal_ore_bituminous", VeinDef.FAMILY_COAL, MineralBlocks.COAL_ORE_BITUMINOUS,
                0, 800, -16, 64, 18, 8, 18, 0.04, VeinDef.TIER_STONE, VeinDef.GRADE_FUEL));
        list.add(new VeinDef("coal_ore_anthracite", VeinDef.FAMILY_COAL, MineralBlocks.COAL_ORE_ANTHRACITE,
                0, 1600, -48, 16, 14, 9, 14, 0.025, VeinDef.TIER_IRON, VeinDef.GRADE_FUEL));
        list.add(new VeinDef("coal_ore_coking", VeinDef.FAMILY_COAL, MineralBlocks.COAL_ORE_COKING,
                0, 800, -32, 32, 15, 8, 15, 0.015, VeinDef.TIER_IRON, VeinDef.GRADE_FUEL));

        // ---------------- 特殊：黄铁矿脉（硫资源，不熔）：p 0.02 ----------------
        // 掉落 industry:sulfur_dust ×1（50% 额外 +1，平均 1.5/块）
        list.add(new VeinDef("pyrite_ore", VeinDef.FAMILY_PYRITE, MineralBlocks.PYRITE_ORE,
                0, 0, -16, 48, 14, 8, 14, 0.02, VeinDef.TIER_STONE, VeinDef.GRADE_SULFUR));

        ALL = Collections.unmodifiableList(list);
        Map<String, VeinDef> byId = new LinkedHashMap<>();
        double total = 0.0;
        for (VeinDef def : ALL) {
            if (byId.put(def.id(), def) != null) {
                throw new IllegalStateException("duplicate vein id: " + def.id());
            }
            total += def.probability();
        }
        BY_ID = Collections.unmodifiableMap(byId);
        TOTAL_PROBABILITY = total;
    }

    private VeinTable() {
    }

    /** 按 id 查矿脉；不存在返回 {@code null}。 */
    public static VeinDef byId(String id) {
        return BY_ID.get(id);
    }

    /** 某族全部矿脉（表序）。 */
    public static List<VeinDef> byFamily(String family) {
        List<VeinDef> result = new ArrayList<>();
        for (VeinDef def : ALL) {
            if (def.family().equals(family)) {
                result.add(def);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** 某族概率合计。 */
    public static double familyProbability(String family) {
        double sum = 0.0;
        for (VeinDef def : ALL) {
            if (def.family().equals(family)) {
                sum += def.probability();
            }
        }
        return sum;
    }
}
