package com.toolkit.mineralindustry.client;

import com.toolkit.mineralindustry.MineralIndustryMod;
import com.toolkit.mineralindustry.block.PressPowerBlockEntity;
import com.toolkit.mineralindustry.menu.PressPowerMenu;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;

/**
 * 冲压机 GUI（176×166，贴图 textures/gui/container/press.png）：
 * - 三条竖向条槽：熔融金属 (26,17)-(36,73)、水 (44,17)-(54,73)、EU (62,17)-(72,73)，内腔均 8×54；
 * - 进度箭头底槽 (80,38)-(109,53) 30×16，overlay press_arrow.png 按进度从左侧裁剪；
 * - 模具显示格 (118,17)、输出槽 (118,45)；
 * - 标题 (8,6)，状态行 (80,58)，背包 3×9 y=84/102/120，快捷栏 y=142。
 */
public class PressPowerScreen extends AbstractContainerScreen<PressPowerMenu> {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath(MineralIndustryMod.MODID, "textures/gui/container/press.png");
    private static final Identifier ARROW = Identifier.fromNamespaceAndPath(MineralIndustryMod.MODID, "textures/gui/container/press_arrow.png");

    private static final int BAR_X_MOLTEN = 28;
    private static final int BAR_X_WATER = 46;
    private static final int BAR_X_ENERGY = 64;
    private static final int BAR_Y = 19;
    private static final int BAR_W = 8;
    private static final int BAR_H = 54;

    private static final int COLOR_IRON = 0xFFFFD2A6;
    private static final int COLOR_IRON_DIM = 0xFF5C4736;
    private static final int COLOR_COPPER = 0xFFFF8A3C;
    private static final int COLOR_COPPER_DIM = 0xFF5E3620;
    private static final int COLOR_GOLD = 0xFFFFD84A;
    private static final int COLOR_GOLD_DIM = 0xFF5E4B1C;
    private static final int COLOR_WATER = 0xFF3F76E4;
    private static final int COLOR_ENERGY = 0xFFE0702A;

    public PressPowerScreen(PressPowerMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 176;
        this.imageHeight = 166;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, leftPos, topPos, 0.0F, 0.0F, imageWidth, imageHeight, 256, 256);

        // 熔融金属条：先按当前金属铺暗色底，再按量从底部向上填充亮色
        int moltenKind = menu.getMoltenKind();
        int moltenDim = switch (moltenKind) {
            case 1 -> COLOR_IRON_DIM;
            case 2 -> COLOR_COPPER_DIM;
            case 3 -> COLOR_GOLD_DIM;
            default -> 0;
        };
        if (moltenDim != 0) {
            g.fill(leftPos + BAR_X_MOLTEN, topPos + BAR_Y, leftPos + BAR_X_MOLTEN + BAR_W, topPos + BAR_Y + BAR_H, moltenDim);
        }
        int moltenColor = switch (moltenKind) {
            case 1 -> COLOR_IRON;
            case 2 -> COLOR_COPPER;
            case 3 -> COLOR_GOLD;
            default -> 0;
        };
        drawBar(g, BAR_X_MOLTEN, menu.getMolten(), menu.getMoltenCap(), moltenColor);

        // 水条
        drawBar(g, BAR_X_WATER, menu.getWater(), menu.getWaterCap(), menu.getWater() > 0 ? COLOR_WATER : 0);

        // EU 条
        drawBar(g, BAR_X_ENERGY, menu.getEnergy(), menu.getBuffer(), COLOR_ENERGY);

        // 进度箭头 overlay（从左侧裁剪）
        int max = menu.getMaxProgress();
        int progress = menu.getProgress();
        if (max > 0 && progress > 0) {
            int w = Math.min(30, (progress * 30 + max - 1) / max);
            if (w > 0) {
                g.blit(RenderPipelines.GUI_TEXTURED, ARROW, leftPos + 80, topPos + 38, 0.0F, 0.0F, w, 16, 30, 16);
            }
        }
    }

    private void drawBar(GuiGraphics g, int x, int amount, int cap, int color) {
        if (color == 0 || cap <= 0 || amount <= 0) {
            return;
        }
        int h = (int) Math.round((double) BAR_H * Math.min(amount, cap) / cap);
        if (h <= 0) {
            return;
        }
        h = Math.min(BAR_H, h);
        g.fill(leftPos + x, topPos + BAR_Y + BAR_H - h, leftPos + x + BAR_W, topPos + BAR_Y + BAR_H, color);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        // 标题 (8,6)；不画原版 "Inventory" 标签（会压在条槽/分隔线上）
        g.drawString(this.font, this.title, 8, 6, 0xFF404040, false);

        int status = menu.getStatus();
        String key = switch (status) {
            case PressPowerBlockEntity.STATUS_RUNNING -> "running";
            case PressPowerBlockEntity.STATUS_NO_MOLD -> "no_mold";
            case PressPowerBlockEntity.STATUS_NO_METAL -> "no_metal";
            case PressPowerBlockEntity.STATUS_NO_WATER -> "no_water";
            case PressPowerBlockEntity.STATUS_NO_POWER -> "no_power";
            case PressPowerBlockEntity.STATUS_OUTPUT_FULL -> "output_full";
            case PressPowerBlockEntity.STATUS_PAUSED -> "paused";
            case PressPowerBlockEntity.STATUS_INVALID -> "invalid";
            default -> "idle";
        };
        boolean bad = status == PressPowerBlockEntity.STATUS_NO_MOLD || status == PressPowerBlockEntity.STATUS_NO_METAL
                || status == PressPowerBlockEntity.STATUS_NO_WATER || status == PressPowerBlockEntity.STATUS_NO_POWER
                || status == PressPowerBlockEntity.STATUS_OUTPUT_FULL || status == PressPowerBlockEntity.STATUS_PAUSED
                || status == PressPowerBlockEntity.STATUS_INVALID;
        int color = bad ? 0xFFAA2222 : (status == PressPowerBlockEntity.STATUS_RUNNING ? 0xFF206020 : 0xFF404040);
        g.drawString(this.font, Component.translatable("mineralindustry.message." + key), 80, 58, color, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Component tip = barTooltip(mouseX, mouseY);
        if (tip != null && this.hoveredSlot == null) {
            g.setTooltipForNextFrame(this.font, tip, mouseX, mouseY);
        }
    }

    private Component barTooltip(int mouseX, int mouseY) {
        int rx = mouseX - leftPos;
        int ry = mouseY - topPos;
        if (ry < 17 || ry > 73) {
            return null;
        }
        if (rx >= 26 && rx <= 36) {
            return Component.translatable("mineralindustry.label.fluid")
                    .append(": " + menu.getMolten() + " / " + menu.getMoltenCap() + " mB");
        }
        if (rx >= 44 && rx <= 54) {
            return Component.translatable("mineralindustry.label.water")
                    .append(": " + menu.getWater() + " / " + menu.getWaterCap() + " mB");
        }
        if (rx >= 62 && rx <= 72) {
            return Component.translatable("mineralindustry.label.energy")
                    .append(": " + menu.getEnergy() + " / " + menu.getBuffer() + " EU");
        }
        return null;
    }
}
