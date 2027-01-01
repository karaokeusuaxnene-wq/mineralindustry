package com.toolkit.mineralindustry.worldgen;

import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * 矿脉放置特征（feature type {@code mineralindustry:vein}，由 {@code MineralFeatures.VEIN} 注册，
 * placed_feature {@code mineralindustry:veins} 每个区块调用一次）。
 *
 * <p>place 只处理与 origin 所在区块重叠的那一条矿脉：{@code cell = 区块最小坐标 >> 6}，
 * 由 {@link VeinSampler#sampleCell} 得到该 cell 唯一的矿脉（空 cell 直接返回 false），然后只在本区块内、
 * 椭球包围盒（rx+2 / ry / rz+2，覆盖噪声外溢）∩ 椭球的格子里，把可替换岩石替换成矿脉方块。</p>
 *
 * <p>跳过空气/水/熔岩/泥土/砂砾/基岩/已有矿石/其他矿脉方块（{@link VeinSampler#isVeinHost}），所以不破坏洞穴、
 * 不覆盖玩家矿物、重复调用不会叠加；生成的格子只可能是该矿脉自己的方块（纯单矿种）。
 * 返回 true 表示本区块至少替换了 1 个方块（全部已是矿脉方块时返回 false，保持幂等）。</p>
 */
public class VeinFeature extends Feature<NoneFeatureConfiguration> {
    public VeinFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        int chunkMinX = origin.getX() & ~15;
        int chunkMinZ = origin.getZ() & ~15;
        int chunkMaxX = chunkMinX + 15;
        int chunkMaxZ = chunkMinZ + 15;
        int cellX = Math.floorDiv(chunkMinX, VeinSampler.CELL_SIZE);
        int cellZ = Math.floorDiv(chunkMinZ, VeinSampler.CELL_SIZE);

        long seed = level.getSeed();
        long salt = VeinSampler.dimSalt(level.getLevel().dimension());
        VeinHit hit = VeinSampler.sampleCell(seed, salt, cellX, cellZ, VeinSampler.configuredDensityPercent());
        if (!hit.isPresent()) {
            return false;
        }
        VeinDef def = hit.def();
        BlockState oreState = def.block().defaultBlockState();

        // 噪声最多把椭球外扩 2 格（水平），y 不扩（ry ≤ 10）；扫描范围与自测/实际范围一致。
        int rx = def.rx() + VeinSampler.EXTENT_MARGIN;
        int ry = def.ry();
        int rz = def.rz() + VeinSampler.EXTENT_MARGIN;
        int x0 = Math.max(chunkMinX, hit.centerX() - rx);
        int x1 = Math.min(chunkMaxX, hit.centerX() + rx);
        int z0 = Math.max(chunkMinZ, hit.centerZ() - rz);
        int z1 = Math.min(chunkMaxZ, hit.centerZ() + rz);
        int y0 = Math.max(level.getMinY(), hit.centerY() - ry);
        int y1 = Math.min(level.getMaxY(), hit.centerY() + ry);

        int placed = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    if (!VeinSampler.isInside(hit, x, y, z)) {
                        continue;
                    }
                    pos.set(x, y, z);
                    if (!VeinSampler.isVeinHost(level.getBlockState(pos))) {
                        continue;
                    }
                    // 1.21.11：Feature.safeSetBlock 返回 void——先判谓词、再写、按写入计数。
                    safeSetBlock(level, pos, oreState, VeinSampler::isVeinHost);
                    placed++;
                }
            }
        }
        return placed > 0;
    }
}
