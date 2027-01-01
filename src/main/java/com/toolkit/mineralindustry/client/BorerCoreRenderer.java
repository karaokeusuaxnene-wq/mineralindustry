package com.toolkit.mineralindustry.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralIndustryMod;
import com.toolkit.mineralindustry.block.BorerCoreBlock;
import com.toolkit.mineralindustry.block.BorerCoreBlockEntity;
import com.toolkit.mineralindustry.block.BorerStructure;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * 掘进机平移滑动动画的 BER。
 *
 * <p>平移开始（phase 1 第 1 tick）时，18 格方块状态被置为 {@code moving=true}（blockstate 指向空模型，实体本身照常存在）；
 * 本渲染器挂在核心方块实体上，在 {@code moveTicks} 这段时间里把整台 3×3×2 的 18 格模型按
 * {@code progress(0→1) × facing} 平移绘制，形成「逐渐行走」的视觉效果；平移结束时服务端一次性落位到新坐标并
 * 把方块恢复 {@code moving=false}，动画无跳变。</p>
 */
public class BorerCoreRenderer implements BlockEntityRenderer<BorerCoreBlockEntity, BorerCoreRenderer.State> {
    private static final int FULL_BRIGHT = 0xF000F0;

    public static class State extends BlockEntityRenderState {
        public boolean animating;
        public Direction facing = Direction.NORTH;
        public float progress;
        public int light = FULL_BRIGHT;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(BorerCoreBlockEntity be, State state, float partialTick, Vec3 cameraPos,
            ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
        BlockEntityRenderer.super.extractRenderState(be, state, partialTick, cameraPos, crumblingOverlay);
        BlockState bs = be.getBlockState();
        boolean hasFacing = bs.hasProperty(BlockStateProperties.HORIZONTAL_FACING);
        state.facing = hasFacing ? bs.getValue(BlockStateProperties.HORIZONTAL_FACING) : Direction.NORTH;
        state.animating = bs.hasProperty(BorerCoreBlock.MOVING) && bs.getValue(BorerCoreBlock.MOVING);
        state.light = state.lightCoords != 0 ? state.lightCoords : FULL_BRIGHT;
        // 进度由服务端每 tick 同步（moveAnimProgress 0..1）；红石暂停时同步停止，模型也停在半路
        state.progress = state.animating ? Mth.clamp(be.getMoveAnimProgress(), 0.0f, 1.0f) : 0.0f;
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (!state.animating) {
            return;
        }
        Direction f = state.facing;
        float t = state.progress;
        pose.pushPose();
        // 整机作为刚体沿 facing 从旧位置滑到新位置（1 格）
        pose.translate(f.getStepX() * t, 0.0, f.getStepZ() * t);
        BlockPos relBase = new BlockPos(0, -1, 0);
        for (int forward = 0; forward < BorerStructure.DEPTH; forward++) {
            for (int side = -1; side <= 1; side++) {
                for (int height = 0; height < BorerStructure.HEIGHT; height++) {
                    BlockPos rel = BorerStructure.cell(relBase, f, forward, side, height);
                    BlockState bs = BorerStructure.isCoreCell(forward, side, height)
                            ? BorerStructure.coreState(f, false)
                            : BorerStructure.casingState(f, forward, side, height, false);
                    pose.pushPose();
                    pose.translate(rel.getX(), rel.getY(), rel.getZ());
                    collector.submitBlock(pose, bs, state.light, OverlayTexture.NO_OVERLAY, 0);
                    pose.popPose();
                }
            }
        }
        pose.popPose();
    }

    @EventBusSubscriber(modid = MineralIndustryMod.MODID, value = Dist.CLIENT)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(MineralBlockEntities.BORER_CORE.get(), ctx -> new BorerCoreRenderer());
        }
    }
}
