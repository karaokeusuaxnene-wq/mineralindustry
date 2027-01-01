package com.toolkit.mineralindustry.worldgen;

/**
 * 一个 cell 的抽签结果（{@link VeinSampler#sampleCell} 的返回值）。
 *
 * <p>每个 cell（64×64 方块）最多 1 条矿脉：{@link #isPresent()} 为 false 表示该 cell 没有矿脉（空 cell）。
 * 命中时包含矿脉定义、中心方块坐标（中心严格在 cell 内，且整条椭球都落在 cell 内，故不同矿脉永不重叠、
 * 每条都是纯单矿种）、形状噪声种子。{@code shapeSeed} 只在 {@link VeinSampler#isInside} 中参与 3D 噪声。</p>
 */
public final class VeinHit {
    private final VeinDef def;
    private final int cellX;
    private final int cellZ;
    private final int centerX;
    private final int centerY;
    private final int centerZ;
    private final long shapeSeed;
    private final double effectiveProbability;

    public VeinHit(VeinDef def, int cellX, int cellZ, int centerX, int centerY, int centerZ,
            long shapeSeed, double effectiveProbability) {
        this.def = def;
        this.cellX = cellX;
        this.cellZ = cellZ;
        this.centerX = centerX;
        this.centerY = centerY;
        this.centerZ = centerZ;
        this.shapeSeed = shapeSeed;
        this.effectiveProbability = effectiveProbability;
    }

    /** 空 cell 的占位结果（def == null）。 */
    public static VeinHit absent(int cellX, int cellZ) {
        return new VeinHit(null, cellX, cellZ, 0, 0, 0, 0L, 0.0);
    }

    /** 该 cell 是否有矿脉。 */
    public boolean isPresent() {
        return def != null;
    }

    /** 矿脉定义；空 cell 返回 {@code null}。 */
    public VeinDef def() {
        return def;
    }

    /** 所在 cell 的 x 索引（实际方块坐标 / 64，向下取整）。 */
    public int cellX() {
        return cellX;
    }

    /** 所在 cell 的 z 索引。 */
    public int cellZ() {
        return cellZ;
    }

    /** 矿脉中心方块 x。 */
    public int centerX() {
        return centerX;
    }

    /** 矿脉中心方块 y。 */
    public int centerY() {
        return centerY;
    }

    /** 矿脉中心方块 z。 */
    public int centerZ() {
        return centerZ;
    }

    /** 形状噪声种子（{@link VeinSampler#isInside} 用）。 */
    public long shapeSeed() {
        return shapeSeed;
    }

    /** 该矿脉在本次抽签中实际生效的概率权重（p × density/100，必要时归一化）。 */
    public double effectiveProbability() {
        return effectiveProbability;
    }

    /** 深度范围下界 = centerY - ry（空 cell 返回 0）。 */
    public int minY() {
        return def == null ? 0 : centerY - def.ry();
    }

    /** 深度范围上界 = centerY + ry（空 cell 返回 0）。 */
    public int maxY() {
        return def == null ? 0 : centerY + def.ry();
    }

    /** 从水平点 (x, z) 指向矿脉中心的 x 分量（中心方块取 +0.5 中心）。 */
    public double dx(double x) {
        return centerX + 0.5 - x;
    }

    /** 从水平点 (x, z) 指向矿脉中心的 z 分量（+z 为南）。 */
    public double dz(double z) {
        return centerZ + 0.5 - z;
    }

    /** 水平距离（方块，浮点）；探测锤显示时四舍五入。 */
    public double horizontalDistance(double x, double z) {
        return Math.hypot(dx(x), dz(z));
    }

    @Override
    public String toString() {
        if (def == null) {
            return "VeinHit[cell=" + cellX + "," + cellZ + " empty]";
        }
        return "VeinHit[" + def.id() + " cell=" + cellX + "," + cellZ + " center=" + centerX + "," + centerY + ","
                + centerZ + " shapeSeed=" + Long.toHexString(shapeSeed) + "]";
    }
}
