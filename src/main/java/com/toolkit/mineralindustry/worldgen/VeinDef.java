package com.toolkit.mineralindustry.worldgen;

import java.util.function.Supplier;

import net.minecraft.world.level.block.Block;

/**
 * 一种矿脉的静态定义（guide §3.2 的 17 行参数表逐项翻译）。
 *
 * <p>字段与 guide 列一一对应：id（同时是矿脉方块路径）、family（铁/铜/金/煤/黄铁）、方块、产出 mB/块（1000 mB = 1 锭）、
 * 燃料 tick/块（仅煤）、中心 y 带 [minY, maxY]、椭球半轴 [rx, ry, rz]、每 cell 抽中概率 p、
 * 硬度档（石镐/铁镐，和 MineralBlocks 里的 hardness 3.0/4.5 对应）、品位展示档。</p>
 *
 * <p><b>体积/单条产量不存死值</b>，统一由 {@link #volume()} / {@link #ingotsPerVein()} 按
 * {@code 4/3·π·rx·ry·rz×0.8} 计算。guide 表里 {@code gold_ore_native} 行写半轴 11,8,11 但体积/单条写
 * 2,700/216（自相矛盾，按半轴公式应 ≈3,244/≈260）；{@code copper_ore_cuprite} 行 3,300/264 同理按公式
 * ≈3,244/≈260。半轴决定真实生成范围，故以半轴+公式为准（lead 已确认）。</p>
 *
 * <p>抽中概率逐项相加 = 0.933（铁 0.40 + 铜 0.29 + 金 0.093 + 煤 0.13 + 黄铁 0.02），空 cell ≈ 6.7%；
 * guide 粗体写的 0.953 / 4.7% 是笔误（lead 已确认按 0.933 校验）。</p>
 */
public final class VeinDef {
    public static final String FAMILY_IRON = "iron";
    public static final String FAMILY_COPPER = "copper";
    public static final String FAMILY_GOLD = "gold";
    public static final String FAMILY_COAL = "coal";
    public static final String FAMILY_PYRITE = "pyrite";

    /** 石镐档（hardness 3.0）。 */
    public static final String TIER_STONE = "stone";
    /** 铁镐档（hardness 4.5）。 */
    public static final String TIER_IRON = "iron";

    public static final String GRADE_POOR = "poor";
    public static final String GRADE_MEDIUM = "medium";
    public static final String GRADE_RICH = "rich";
    public static final String GRADE_FINE = "fine";
    public static final String GRADE_FUEL = "fuel";
    public static final String GRADE_SULFUR = "sulfur";

    public static final String VEIN_NAME_KEY_PREFIX = "mineralindustry.vein.";
    public static final String GRADE_KEY_PREFIX = "mineralindustry.grade.";

    private final String id;
    private final String family;
    private final Supplier<? extends Block> block;
    private final int outputMb;
    private final int fuelTicks;
    private final int minY;
    private final int maxY;
    private final int rx;
    private final int ry;
    private final int rz;
    private final double probability;
    private final String toolTier;
    private final String grade;

    VeinDef(String id, String family, Supplier<? extends Block> block, int outputMb, int fuelTicks,
            int minY, int maxY, int rx, int ry, int rz, double probability, String toolTier, String grade) {
        this.id = id;
        this.family = family;
        this.block = block;
        this.outputMb = outputMb;
        this.fuelTicks = fuelTicks;
        this.minY = minY;
        this.maxY = maxY;
        this.rx = rx;
        this.ry = ry;
        this.rz = rz;
        this.probability = probability;
        this.toolTier = toolTier;
        this.grade = grade;
    }

    /** 矿脉 id（= 矿脉方块的注册路径，如 {@code iron_ore_magnetite}）。 */
    public String id() {
        return id;
    }

    /** 所属族：iron / copper / gold / coal / pyrite。 */
    public String family() {
        return family;
    }

    /** 矿脉方块（来自 {@link com.toolkit.mineralindustry.MineralBlocks} 常量）。 */
    public Block block() {
        return block.get();
    }

    /** 每块熔出 mB（贫 100 / 中 300 / 富 500 / 精 800，1000 mB = 1 锭）；煤与黄铁矿为 0（不熔）。 */
    public int outputMb() {
        return outputMb;
    }

    /** 每块燃料 tick（仅 4 种煤非 0；其他为 0）。 */
    public int fuelTicks() {
        return fuelTicks;
    }

    /** 中心 y 带下界（含）。 */
    public int minY() {
        return minY;
    }

    /** 中心 y 带上界（含）。 */
    public int maxY() {
        return maxY;
    }

    /** x 半轴（方块）。 */
    public int rx() {
        return rx;
    }

    /** y 半轴（方块）。 */
    public int ry() {
        return ry;
    }

    /** z 半轴（方块）。 */
    public int rz() {
        return rz;
    }

    /** 每 cell（64×64 方块）抽中概率 p（density=100 时）。 */
    public double probability() {
        return probability;
    }

    /** 硬度/镐档：{@link #TIER_STONE} 或 {@link #TIER_IRON}。 */
    public String toolTier() {
        return toolTier;
    }

    /** 品位展示档（poor/medium/rich/fine，煤为 fuel，黄铁矿为 sulfur）。 */
    public String grade() {
        return grade;
    }

    /** 体积估算：4/3·π·rx·ry·rz×0.8（guide §3.2 口径）。 */
    public double volume() {
        return VeinSampler.ellipsoidVolume(rx, ry, rz);
    }

    /** 单条金属矿脉的锭数估算 = 体积 × mB ÷ 1000（1000 mB = 1 锭）；非金属脉返回 0。 */
    public double ingotsPerVein() {
        return outputMb > 0 ? volume() * outputMb / 1000.0 : 0.0;
    }

    /** 单条煤矿脉的煤当量（个，按 1 个原版煤 = 1600 tick）= 体积 × fuelTicks ÷ 1600；非煤返回 0。 */
    public double coalEquivalentPerVein() {
        return fuelTicks > 0 ? volume() * fuelTicks / 1600.0 : 0.0;
    }

    /** 单条黄铁矿脉的硫平均产量（1.5 个/块）；非黄铁矿返回 0。 */
    public double sulfurPerVein() {
        return FAMILY_PYRITE.equals(family) ? volume() * 1.5 : 0.0;
    }

    /** 矿脉中文/英文名翻译键（{@code mineralindustry.vein.<id>}）。 */
    public String nameKey() {
        return VEIN_NAME_KEY_PREFIX + id;
    }

    /** 品位标签翻译键（{@code mineralindustry.grade.<grade>}）。 */
    public String gradeKey() {
        return GRADE_KEY_PREFIX + grade;
    }

    @Override
    public String toString() {
        return "VeinDef[" + id + ", " + rx + "x" + ry + "x" + rz + ", y=" + minY + ".." + maxY + ", p=" + probability + "]";
    }
}
