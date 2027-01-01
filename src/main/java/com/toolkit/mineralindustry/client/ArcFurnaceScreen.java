package com.toolkit.mineralindustry.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.toolkit.mineralindustry.MineralFluids;
import com.toolkit.mineralindustry.MineralIndustryMod;
import com.toolkit.mineralindustry.MineralMenus;
import com.toolkit.mineralindustry.block.ArcFurnaceBlockEntity;
import com.toolkit.mineralindustry.menu.ArcFurnaceMenu;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 电弧冶炼炉 GUI（176×166，贴图 textures/gui/container/arc_furnace.png）。
 * 布局：标题 (8,6)；左侧洁净文字区 (8,18)-(54,76) 显示状态/待熔数；
 * 金属液条外框 (80,17)-(90,73)、内腔 x=82..90 / y=19..73，按层序自底向上堆叠不同金属液颜色；
 * EU 条外框 (96,17)-(106,73)、内腔 x=98..106 / y=19..73；
 * 进度箭头 (112,38) 30×16（arc_furnace_arrow.png，自左裁剪）；火焰 (55,32) 14×14（arc_furnace_flame.png，自底裁剪）；
 * 燃料槽 (56,53)；玩家背包 y=84/102/120，快捷栏 y=142。悬停液条/EU 条显示数值与层序 tooltip。
 */
@EventBusSubscriber(modid = MineralIndustryMod.MODID, value = Dist.CLIENT)
public class ArcFurnaceScreen extends AbstractContainerScreen<ArcFurnaceMenu> {
    private static final Identifier TEXTURE =
            Identifier.fromNamespaceAndPath(MineralIndustryMod.MODID, "textures/gui/container/arc_furnace.png");
    private static final Identifier ARROW =
            Identifier.fromNamespaceAndPath(MineralIndustryMod.MODID, "textures/gui/container/arc_furnace_arrow.png");
    private static final Identifier FLAME =
            Identifier.fromNamespaceAndPath(MineralIndustryMod.MODID, "textures/gui/container/arc_furnace_flame.png");

    private static final int LIQUID_X = 82;
    private static final int LIQUID_W = 8;
    private static final int BAR_Y = 19;
    private static final int BAR_H = 54;
    private static final int LIQUID_FRAME_X0 = 80;
    private static final int LIQUID_FRAME_X1 = 91;
    private static final int EU_FRAME_X0 = 96;
    private static final int EU_FRAME_X1 = 107;
    private static final int EU_X = 98;

    private static final int ARROW_X = 112;
    private static final int ARROW_Y = 38;
    private static final int ARROW_W = 30;
    private static final int ARROW_H = 16;
    private static final int FLAME_X = 55;
    private static final int FLAME_Y = 32;
    private static final int FLAME_SIZE = 14;

    private static final int COLOR_ENERGY = 0xFFE0702A;
    private static final int COLOR_IRON = 0xFFE7A16B;
    private static final int COLOR_COPPER = 0xFFD67C40;
    private static final int COLOR_GOLD = 0xFFDEB74B;
    private static final int COLOR_OTHER = 0xFF9AA0A6;

    public ArcFurnaceScreen(ArcFurnaceMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 176;
        this.imageHeight = 166;
        this.titleLabelX = 8;
        this.titleLabelY = 6;
        this.inventoryLabelX = 8;
        this.inventoryLabelY = 84;
    }

    @SubscribeEvent
    public static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(MineralMenus.ARC_FURNACE.get(), ArcFurnaceScreen::new);
    }

    private static int fluidColor(int fluidId) {
        if (fluidId < 0) return COLOR_OTHER;
        Fluid f = BuiltInRegistries.FLUID.byId(fluidId);
        if (f == null || f == Fluids.EMPTY) return COLOR_OTHER;
        if (f.isSame(MineralFluids.MOLTEN_IRON.get())) return COLOR_IRON;
        if (f.isSame(MineralFluids.MOLTEN_COPPER.get())) return COLOR_COPPER;
        if (f.isSame(MineralFluids.MOLTEN_GOLD.get())) return COLOR_GOLD;
        return COLOR_OTHER;
    }

    private static Component fluidName(int fluidId) {
        if (fluidId < 0) return Component.empty();
        Fluid f = BuiltInRegistries.FLUID.byId(fluidId);
        if (f == null || f == Fluids.EMPTY) return Component.empty();
        return new FluidStack(f, 1).getHoverName();
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        // 本贴图实际尺寸 176×166（非 256×256 惯例图），uv 归一化必须用真实尺寸，否则会只采样左上 ~69%×65% 区域
        g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, leftPos, topPos, 0.0F, 0.0F, imageWidth, imageHeight, imageWidth, imageHeight);

        // 金属液条：按层序自底向上绘制（层 0 = 最底层）
        int cap = menu.getFluidCap();
        int layers = Math.min(3, menu.getLayerCount());
        int bottomY = topPos + BAR_Y + BAR_H;
        int minY = topPos + BAR_Y;
        for (int i = 0; i < layers && bottomY > minY; i++) {
            int amount = menu.getLayerAmount(i);
            if (amount <= 0) continue;
            int h = (int) Math.round((double) BAR_H * Math.min(amount, cap) / cap);
            if (h <= 0) h = 1;
            h = Math.min(h, bottomY - minY);
            int color = fluidColor(menu.getLayerFluidId(i));
            g.fill(leftPos + LIQUID_X, bottomY - h, leftPos + LIQUID_X + LIQUID_W, bottomY, color);
            bottomY -= h;
        }

        // EU 条
        int energy = menu.getEnergy();
        int energyCap = menu.getEnergyCap();
        if (energy > 0 && energyCap > 0) {
            int h = (int) Math.round((double) BAR_H * Math.min(energy, energyCap) / energyCap);
            if (h > 0) {
                h = Math.min(BAR_H, h);
                g.fill(leftPos + EU_X, topPos + BAR_Y + BAR_H - h, leftPos + EU_X + LIQUID_W, topPos + BAR_Y + BAR_H, COLOR_ENERGY);
            }
        }

        // 进度箭头 overlay：按 progress / recipeTicks 自左侧裁剪
        int max = menu.getRecipeTicks();
        int progress = menu.getProgress();
        if (max > 0 && progress > 0) {
            int w = Math.min(ARROW_W, (int) Math.round((double) ARROW_W * Math.min(progress, max) / max));
            if (w > 0) {
                g.blit(RenderPipelines.GUI_TEXTURED, ARROW, leftPos + ARROW_X, topPos + ARROW_Y, 0.0F, 0.0F, w, ARROW_H, ARROW_W, ARROW_H);
            }
        }

        // 火焰 overlay：按剩余燃烧时间自底部裁剪
        int burnTime = menu.getBurnTime();
        int burnTotal = menu.getBurnTotal();
        if (burnTime > 0 && burnTotal > 0) {
            int h = Math.max(1, Math.min(FLAME_SIZE, (int) Math.ceil((double) FLAME_SIZE * Math.min(burnTime, burnTotal) / burnTotal)));
            int srcV = FLAME_SIZE - h;
            g.blit(RenderPipelines.GUI_TEXTURED, FLAME, leftPos + FLAME_X, topPos + FLAME_Y + srcV,
                    0.0F, (float) srcV, FLAME_SIZE, h, FLAME_SIZE, FLAME_SIZE);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(this.font, this.title, 8, 6, 0xFF404040, false);

        int status = menu.getStatus();
        String key = switch (status) {
            case ArcFurnaceBlockEntity.STATUS_WORKING -> "working";
            case ArcFurnaceBlockEntity.STATUS_NO_POWER -> "no_power";
            case ArcFurnaceBlockEntity.STATUS_TANK_FULL -> "tank_full";
            case ArcFurnaceBlockEntity.STATUS_PAUSED -> "paused";
            case ArcFurnaceBlockEntity.STATUS_INVALID -> "invalid";
            default -> "idle";
        };
        boolean bad = status == ArcFurnaceBlockEntity.STATUS_NO_POWER || status == ArcFurnaceBlockEntity.STATUS_TANK_FULL
                || status == ArcFurnaceBlockEntity.STATUS_PAUSED || status == ArcFurnaceBlockEntity.STATUS_INVALID;
        int color = bad ? 0xFFAA2222 : (status == ArcFurnaceBlockEntity.STATUS_WORKING ? 0xFF206020 : 0xFF404040);
        g.drawString(this.font, Component.translatable("mineralindustry.arc.status." + key), 8, 22, color, false);

        g.drawString(this.font, Component.translatable("mineralindustry.arc.label.queue", menu.getQueueCount()), 8, 36, 0xFF404040, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (this.hoveredSlot != null) {
            return;
        }
        int rx = mouseX - leftPos;
        int ry = mouseY - topPos;
        if (ry < BAR_Y - 2 || ry > BAR_Y + BAR_H + 1) {
            return;
        }
        if (rx >= LIQUID_FRAME_X0 && rx < LIQUID_FRAME_X1) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("mineralindustry.arc.tooltip.fluid", menu.getFluidTotal(), menu.getFluidCap()));
            int layers = Math.min(3, menu.getLayerCount());
            for (int i = 0; i < layers; i++) {
                lines.add(Component.translatable("mineralindustry.arc.tooltip.layer",
                        fluidName(menu.getLayerFluidId(i)), menu.getLayerAmount(i)));
            }
            g.setTooltipForNextFrame(this.font, lines, Optional.empty(), mouseX, mouseY);
        } else if (rx >= EU_FRAME_X0 && rx < EU_FRAME_X1) {
            g.setTooltipForNextFrame(this.font,
                    Component.translatable("mineralindustry.arc.tooltip.energy", menu.getEnergy(), menu.getEnergyCap()),
                    mouseX, mouseY);
        }
    }
}
