package com.toolkit.mineralindustry.worldgen;

import com.toolkit.mineralindustry.MineralConfig;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 确定性矿脉采样（guide §3.3 / §3.5）：不加载区块、不依赖世界状态，只吃 (seed, 维度盐, 坐标)。
 *
 * <p><b>cell 划分</b>：64×64 方块 = 4×4 区块一个 cell，每个 cell 最多 1 条矿脉。cell 的随机序列只由
 * (seed, dimSalt, cellX, cellZ) 决定，所以同一 cell 无论从哪个区块、世界重启几次都得到同一条矿脉；
 * 不同维度用不同盐（{@link #dimSalt(ResourceKey)}）→ 同 seed 的主世界/下界矿脉不同。</p>
 *
 * <p><b>抽签</b>：每个 cell 先掷一次 roll∈[0,1)。权重 w_i = p_i × density/100（density 取
 * {@link MineralConfig#VEIN_DENSITY_PERCENT}，100=标准）。总和 T = 0.933 × density/100。
 * <ul>
 *   <li>T ≤ 1（density ≤ 107.19）：严格按 guide 字面——若 roll ≥ T 则该 cell 为空；否则选第一个使
 *       Σw ≥ roll 的矿脉（这正是 guide 表 "p 之和 = 0.933、空 cell 6.7%" 的含义）。density 0 时 T=0 → 全空。</li>
 *   <li>T &gt; 1（density &gt; 107.19，含 density=200）：guide 字面会有约 T-1 比例的 cell 永远抽不到后半段矿脉，
 *       故按 T 归一化（score = roll × T），可视为先按 p 选族再按 density 反复抽。</li>
 * </ul>
 * density = 100 / 50 / 0 时与 guide 字面完全一致。</p>
 *
 * <p><b>中心与形状</b>：中心 x/z 在 cell 内并留出 rx+3 / rz+3 边距（中心本身在 cell 内，且整条椭球（含噪声外溢）
 * 也落在 cell 内 → 不同矿脉永不重叠、每条为纯单矿种）；中心 y = minY+ry + nextInt(maxY-minY-2ry+1)，
 * 保证中心 y ∈ [minY, maxY] 且椭球上下不超出中心的 y 带。</p>
 *
 * <p><b>椭球</b>：归一化距离 (x/rx)²+(y/ry)²+(z/rz)² + 0.20×noise3D &lt; 1 视为脉内。0.20 的正弦式噪声使形状不规则；
 * 噪声 ∈ [-1,1) 使水平最多外溢 2 格、竖直 0 格（ry ≤ 10），所以扫描范围取 rx+2 / rz+2 / ry 即可。
 * 体积估算（不含噪声）= 4/3·π·rx·ry·rz×0.8。</p>
 */
public final class VeinSampler {
    /** cell 边长（方块）：64 = 4×4 区块（guide §3.2/§3.5）。 */
    public static final int CELL_SIZE = 64;
    /** 椭球体积系数 0.8（guide §3.3 逐字）。 */
    public static final double VOLUME_FACTOR = 0.8;
    /** 形状噪声幅度（椭球值加 ±0.20×noise）。 */
    public static final double NOISE_AMPLITUDE = 0.20;
    /** 形状噪声晶格间距（8 方块）。 */
    public static final int NOISE_LATTICE = 8;
    /** 中心距 cell 边缘的最小余量（方块）：≥ 最大噪声外溢 2 + 1 缓冲。 */
    public static final int CENTER_MARGIN = 3;
    /** 特征扫描时在 rx / rz 之外多扫的格数（噪声最多外溢 2 格）。 */
    public static final int EXTENT_MARGIN = 2;

    private static final double TWO_POW_53 = 0x1.0p-53;
    private static final long MIX_X = 0x9E3779B97F4A7C15L;
    private static final long MIX_Z = 0xC2B2AE3D27D4EB4FL;
    private static final long MIX_Y = 0xD6E8FEB86659FD93L;

    private VeinSampler() {
    }

    /** SplitMix64 终混函数（纯函数，自测用同一公式独立核对）。 */
    public static long splitmix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** 一条独立的 SplitMix64 流：nextLong 先加黄金比例常数再终混。 */
    private static final class Stream {
        private long state;

        Stream(long seed) {
            this.state = seed;
        }

        long nextLong() {
            long z = (state += 0x9E3779B97F4A7C15L);
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        /** 无偏取 [0, bound)：用 63 位高位。 */
        int nextInt(int bound) {
            return (int) ((nextLong() >>> 1) % bound);
        }

        /** [0, 1) 双精度：取高 53 位。 */
        double nextDouble() {
            return (nextLong() >>> 11) * TWO_POW_53;
        }
    }

    /** 某维度对应的 64-bit 盐：FNV-1a64("dimension id") 再 splitmix64。 */
    public static long dimSalt(ResourceKey<Level> dimension) {
        Identifier id = dimension.identifier();
        return dimSalt(id.toString());
    }

    /** 维度 id 字符串 → 盐（FNV-1a64 后 splitmix64）。 */
    public static long dimSalt(String dimensionId) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < dimensionId.length(); i++) {
            h ^= dimensionId.charAt(i);
            h *= 0x100000001b3L;
        }
        return splitmix64(h);
    }

    /** 当前配置的矿脉密度百分比（0..1000）；配置不可用时回退 100。 */
    public static int configuredDensityPercent() {
        try {
            return clampDensity(MineralConfig.VEIN_DENSITY_PERCENT.get());
        } catch (RuntimeException e) {
            return 100;
        }
    }

    public static int clampDensity(int densityPercent) {
        return Math.max(0, Math.min(1000, densityPercent));
    }

    /** 用当前配置密度采样 cell。 */
    public static VeinHit sampleCell(long seed, long salt, int cellX, int cellZ) {
        return sampleCell(seed, salt, cellX, cellZ, configuredDensityPercent());
    }

    /**
     * 采样 cell (cellX, cellZ)：返回该 cell 唯一的矿脉（可能为空）。纯函数、确定性。
     *
     * <p>随机消耗顺序（自测参考实现同步）：nextDouble（roll）→ [命中时] nextInt（cx）→ nextInt（cz）→
     * nextInt（cy）→ nextLong（shapeSeed）。空 cell 只消耗 roll。</p>
     */
    public static VeinHit sampleCell(long seed, long salt, int cellX, int cellZ, int densityPercent) {
        int density = clampDensity(densityPercent);
        long cellHash = splitmix64(seed ^ salt ^ (cellX * MIX_X) ^ (cellZ * MIX_Z));
        Stream rng = new Stream(cellHash);
        double roll = rng.nextDouble();

        double total = 0.0;
        for (VeinDef def : VeinTable.ALL) {
            total += def.probability() * density / 100.0;
        }
        double sample = total <= 1.0 ? roll : roll * total;
        double cumulative = 0.0;
        VeinDef chosen = null;
        for (VeinDef def : VeinTable.ALL) {
            double weight = def.probability() * density / 100.0;
            cumulative += weight;
            if (weight > 0.0 && sample < cumulative) {
                chosen = def;
                break;
            }
        }
        if (chosen == null) {
            return VeinHit.absent(cellX, cellZ);
        }
        return placeChosen(chosen, rng, cellX, cellZ);
    }

    private static VeinHit placeChosen(VeinDef chosen, Stream rng, int cellX, int cellZ) {
        int rx = chosen.rx();
        int ry = chosen.ry();
        int rz = chosen.rz();
        int baseX = cellX * CELL_SIZE;
        int baseZ = cellZ * CELL_SIZE;
        int centerX = baseX + rx + CENTER_MARGIN + rng.nextInt(CELL_SIZE - 2 * rx - 2 * CENTER_MARGIN);
        int centerZ = baseZ + rz + CENTER_MARGIN + rng.nextInt(CELL_SIZE - 2 * rz - 2 * CENTER_MARGIN);
        int centerY = chosen.minY() + ry + rng.nextInt(chosen.maxY() - chosen.minY() - 2 * ry + 1);
        long shapeSeed = rng.nextLong();
        return new VeinHit(chosen, cellX, cellZ, centerX, centerY, centerZ, shapeSeed, chosen.probability());
    }

    /** 用当前配置密度找最近矿脉。 */
    public static VeinHit nearestVein(long seed, long salt, double x, double z, int radiusBlocks) {
        return nearestVein(seed, salt, x, z, radiusBlocks, configuredDensityPercent());
    }

    /**
     * 找水平距离 ≤ radiusBlocks 的最近矿脉（按中心计算）；没有则返回 {@code null}。
     *
     * <p>只遍历覆盖 [x-radius, x+radius]×[z-radius, z+radius] 的 cells（不加载区块）；距离用
     * {@link VeinHit#horizontalDistance}；平手时 cellX 小者优先。radius ≤ 0 直接返回 null。</p>
     */
    public static VeinHit nearestVein(long seed, long salt, double x, double z, int radiusBlocks, int densityPercent) {
        if (radiusBlocks <= 0) {
            return null;
        }
        int minCellX = (int) Math.floorDiv((long) Math.floor(x - radiusBlocks), CELL_SIZE);
        int maxCellX = (int) Math.floorDiv((long) Math.floor(x + radiusBlocks), CELL_SIZE);
        int minCellZ = (int) Math.floorDiv((long) Math.floor(z - radiusBlocks), CELL_SIZE);
        int maxCellZ = (int) Math.floorDiv((long) Math.floor(z + radiusBlocks), CELL_SIZE);
        VeinHit best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int cellX = minCellX; cellX <= maxCellX; cellX++) {
            for (int cellZ = minCellZ; cellZ <= maxCellZ; cellZ++) {
                VeinHit hit = sampleCell(seed, salt, cellX, cellZ, densityPercent);
                if (!hit.isPresent()) {
                    continue;
                }
                double distance = hit.horizontalDistance(x, z);
                if (distance <= radiusBlocks && distance < bestDistance) {
                    best = hit;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    /** 体积估算 = 4/3·π·rx·ry·rz×0.8（不含噪声；guide §3.2 的 "体积" 列口径）。 */
    public static double ellipsoidVolume(int rx, int ry, int rz) {
        return 4.0 / 3.0 * Math.PI * rx * ry * rz * VOLUME_FACTOR;
    }

    /**
     * 归一化椭球距离 (x-cx)²/rx² + (y-cy)²/ry² + (z-cz)²/rz²：中心方块处为 0，名义椭球面为 1。
     * 坐标是方块坐标（中心方块 = (centerX, centerY, centerZ)）。
     */
    public static double ellipsoidValue(VeinHit hit, double x, double y, double z) {
        VeinDef def = hit.def();
        double nx = (x - hit.centerX()) / def.rx();
        double ny = (y - hit.centerY()) / def.ry();
        double nz = (z - hit.centerZ()) / def.rz();
        return nx * nx + ny * ny + nz * nz;
    }

    /** 方块 (x, y, z) 是否在矿脉椭球内：ellipsoidValue + 0.20×noise3D &lt; 1。 */
    public static boolean isInside(VeinHit hit, int x, int y, int z) {
        return ellipsoidValue(hit, x, y, z) + NOISE_AMPLITUDE * noise3D(x, y, z, hit.shapeSeed()) < 1.0;
    }

    /** 3D 平滑值噪声，值 ∈ [-1, 1)：8 格晶格、smoothstep 三线性插值、晶格点值由 splitmix64 决定。 */
    public static double noise3D(int x, int y, int z, long shapeSeed) {
        int gx = Math.floorDiv(x, NOISE_LATTICE);
        int gy = Math.floorDiv(y, NOISE_LATTICE);
        int gz = Math.floorDiv(z, NOISE_LATTICE);
        double tx = smoothstep((x - gx * NOISE_LATTICE) / (double) NOISE_LATTICE);
        double ty = smoothstep((y - gy * NOISE_LATTICE) / (double) NOISE_LATTICE);
        double tz = smoothstep((z - gz * NOISE_LATTICE) / (double) NOISE_LATTICE);
        double c000 = latticeValue(gx, gy, gz, shapeSeed);
        double c100 = latticeValue(gx + 1, gy, gz, shapeSeed);
        double c010 = latticeValue(gx, gy + 1, gz, shapeSeed);
        double c110 = latticeValue(gx + 1, gy + 1, gz, shapeSeed);
        double c001 = latticeValue(gx, gy, gz + 1, shapeSeed);
        double c101 = latticeValue(gx + 1, gy, gz + 1, shapeSeed);
        double c011 = latticeValue(gx, gy + 1, gz + 1, shapeSeed);
        double c111 = latticeValue(gx + 1, gy + 1, gz + 1, shapeSeed);
        double x00 = c000 + (c100 - c000) * tx;
        double x10 = c010 + (c110 - c010) * tx;
        double x01 = c001 + (c101 - c001) * tx;
        double x11 = c011 + (c111 - c011) * tx;
        double y0 = x00 + (x10 - x00) * ty;
        double y1 = x01 + (x11 - x01) * ty;
        return y0 + (y1 - y0) * tz;
    }

    private static double latticeValue(int gx, int gy, int gz, long shapeSeed) {
        long h = splitmix64(shapeSeed ^ (gx * MIX_X) ^ (gy * MIX_Y) ^ (gz * MIX_Z));
        return ((h >>> 11) * TWO_POW_53) * 2.0 - 1.0;
    }

    private static double smoothstep(double t) {
        return t * t * (3.0 - 2.0 * t);
    }

    /**
     * 矿脉可替换的岩石：主世界石头类 + 深板岩类（原版 ore replaceable 标签，含石头/花岗岩/闪长岩/安山岩/凝灰岩/
     * 深板岩…）、下界岩、末地石。空气/水/熔岩/泥土/砂砾/基岩/已有矿石/矿脉方块都不替换。
     */
    public static boolean isVeinHost(BlockState state) {
        return state.is(BlockTags.STONE_ORE_REPLACEABLES)
                || state.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)
                || state.is(Blocks.NETHERRACK)
                || state.is(Blocks.END_STONE)
                || state.is(Blocks.TUFF);
    }

    /** 某坐标是否落在矿脉体（含噪声）内；空 hit 返回 false。 */
    public static boolean contains(VeinHit hit, BlockPos pos) {
        return hit.isPresent() && isInside(hit, pos.getX(), pos.getY(), pos.getZ());
    }
}
