package com.toolkit.mineralindustry.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.toolkit.mineralindustry.MineralConfig;
import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralIndustryMod;
import com.toolkit.mineralindustry.block.ArcFurnaceBlockEntity;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * 电弧冶炼炉 BER（极简版）：在炉膛上部绘制横梁（gantry）+ 三根垂下的电极杆，全部为长方体。
 * <ul>
 *   <li>{@code SMELTERY_GANTRY_ENABLED=false} 时完全不画。</li>
 *   <li>structure 无效时不画。</li>
 *   <li>渲染类型 {@code RenderTypes.entitySolid(arc_furnace_electrode.png)}，使用方块光照。</li>
 * </ul>
 * 未绘制：电弧火花粒子（客户端粒子在 headless 下无法验证；需要可后续在 BER 中用 RenderTypes.lightning() 或 particle 补充）。
 */
public class ArcFurnaceRenderer implements BlockEntityRenderer<ArcFurnaceBlockEntity, ArcFurnaceRenderer.State> {
    private static final Identifier ELECTRODE_TEXTURE = Identifier.fromNamespaceAndPath(
            MineralIndustryMod.MODID, "textures/block/arc_furnace_electrode.png");
    private static final RenderType TYPE = RenderTypes.entitySolid(ELECTRODE_TEXTURE);
    private static final int FULL_BRIGHT = 0xF000F0;

    public static class State extends BlockEntityRenderState {
        public boolean valid;
        public int x0;
        public int y0;
        public int z0;
        public int n;
        public int h;
        public boolean gantryEnabled;
        public boolean arcEnabled;
        public boolean working;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(ArcFurnaceBlockEntity be, State state, float partialTick, Vec3 cameraPos,
            ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
        BlockEntityRenderer.super.extractRenderState(be, state, partialTick, cameraPos, crumblingOverlay);
        state.valid = be.isStructureValid();
        state.x0 = be.getX0();
        state.y0 = be.getY0();
        state.z0 = be.getZ0();
        state.n = be.getN();
        state.h = be.getH();
        state.gantryEnabled = MineralConfig.SMELTERY_GANTRY_ENABLED.get();
        state.arcEnabled = MineralConfig.SMELTERY_ARC_ENABLED.get();
        state.working = be.getStatus() == ArcFurnaceBlockEntity.STATUS_WORKING;
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.blockPos == null || !state.valid || !state.gantryEnabled || state.n <= 0 || state.h <= 0) {
            return;
        }
        final int n = state.n;
        final int h = state.h;
        // 结构原点相对主控方块（BER 原点）的偏移
        final float ox = state.x0 - state.blockPos.getX();
        final float oy = state.y0 - state.blockPos.getY();
        final float oz = state.z0 - state.blockPos.getZ();
        final int light = state.lightCoords != 0 ? state.lightCoords : FULL_BRIGHT;
        final boolean arc = state.arcEnabled && state.working;

        collector.submitCustomGeometry(pose, TYPE, (p, vc) -> {
            float cx = ox + n * 0.5f;
            float cz = oz + n * 0.5f;
            // 横梁：横跨炉膛上部（贴着 h 层顶部内侧）
            float beamY0 = oy + h - 0.62f;
            float beamY1 = oy + h - 0.42f;
            float beamX0 = ox + 0.15f;
            float beamX1 = ox + n - 0.15f;
            float beamZ0 = cz - 0.14f;
            float beamZ1 = cz + 0.14f;
            box(vc, p, beamX0, beamY0, beamZ0, beamX1, beamY1, beamZ1, 0xC8C8C8, light);

            // 三根电极杆：从横梁下沿垂入炉膛，间距 = n/4
            float spacing = n * 0.25f;
            float tipY = oy + 1.35f;
            for (int k = -1; k <= 1; k++) {
                float rx = cx + k * spacing;
                box(vc, p, rx - 0.09f, tipY, cz - 0.09f, rx + 0.09f, beamY0 + 0.02f, cz + 0.09f, 0xFFFFFF, light);
                if (arc) {
                    // 电极尖端的小亮点（用稍亮的颜色乘电极贴图近似电弧辉光）
                    box(vc, p, rx - 0.13f, tipY - 0.12f, cz - 0.13f, rx + 0.13f, tipY, cz + 0.13f, 0xFFE0A0, FULL_BRIGHT);
                }
            }
        });
    }

    private static void box(VertexConsumer vc, PoseStack.Pose pose, float x0, float y0, float z0, float x1, float y1, float z1,
            int rgb, int light) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        int a = 255;
        // -X
        quad(vc, pose, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, -1, 0, 0, r, g, b, a, light);
        // +X
        quad(vc, pose, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, 1, 0, 0, r, g, b, a, light);
        // -Z
        quad(vc, pose, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, 0, 0, -1, r, g, b, a, light);
        // +Z
        quad(vc, pose, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, 0, 0, 1, r, g, b, a, light);
        // -Y
        quad(vc, pose, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, 0, -1, 0, r, g, b, a, light);
        // +Y
        quad(vc, pose, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, 0, 1, 0, r, g, b, a, light);
    }

    private static void quad(VertexConsumer vc, PoseStack.Pose pose,
            float ax, float ay, float az, float bx, float by, float bz,
            float cx, float cy, float cz, float dx, float dy, float dz,
            float nx, float ny, float nz, int r, int g, int b, int a, int light) {
        vertex(vc, pose, ax, ay, az, 0f, 0f, nx, ny, nz, r, g, b, a, light);
        vertex(vc, pose, bx, by, bz, 1f, 0f, nx, ny, nz, r, g, b, a, light);
        vertex(vc, pose, cx, cy, cz, 1f, 1f, nx, ny, nz, r, g, b, a, light);
        vertex(vc, pose, dx, dy, dz, 0f, 1f, nx, ny, nz, r, g, b, a, light);
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z, float u, float v,
            float nx, float ny, float nz, int r, int g, int b, int a, int light) {
        vc.addVertex(pose, x, y, z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(nx, ny, nz);
    }

    /** BER 注册（与 industry 的 ClientEvents 相同模式：@EventBusSubscriber + 默认总线上的 RegisterRenderers）。 */
    @EventBusSubscriber(modid = MineralIndustryMod.MODID, value = Dist.CLIENT)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(MineralBlockEntities.ARC_FURNACE.get(), ctx -> new ArcFurnaceRenderer());
        }
    }
}
