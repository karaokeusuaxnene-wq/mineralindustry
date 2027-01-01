package com.toolkit.mineralindustry.client;

import com.toolkit.mineralindustry.MineralIndustryMod;
import com.toolkit.mineralindustry.MineralMenus;
import com.toolkit.mineralindustry.menu.BorerCoreMenu;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * 掘进采矿机 GUI（面板 176x196，贴图 borer.png 为 256x256 画布；进度箭头 borer_arrow_empty/full、火苗 borer_flame_empty/full 叠加）。
 *
 * 布局：标题 (8,6)；钻头槽 (20,18)、燃料槽 (44,18)、铁轨槽 (96,18)、路基槽 (120,18)；
 * 进度箭头 (68,22) 22x12；火焰 (46,38) 10x12；产物仓 3x9 从 (8,48) 起；玩家背包 y=112/130/148；快捷栏 y=170。
 * 状态文字区 (8,38)-(167,46)：左侧显示已挖格数 n/9，右侧右对齐显示状态词（避开火焰叠加位）。
 */
@EventBusSubscriber(modid = MineralIndustryMod.MODID, value = Dist.CLIENT)
public class BorerCoreScreen extends AbstractContainerScreen<BorerCoreMenu> {
    private static final Identifier TEXTURE =
            Identifier.fromNamespaceAndPath(MineralIndustryMod.MODID, "textures/gui/container/borer.png");
    private static final Identifier ARROW_EMPTY =
            Identifier.fromNamespaceAndPath(MineralIndustryMod.MODID, "textures/gui/container/borer_arrow_empty.png");
    private static final Identifier ARROW_FULL =
            Identifier.fromNamespaceAndPath(MineralIndustryMod.MODID, "textures/gui/container/borer_arrow_full.png");
    private static final Identifier FLAME_EMPTY =
            Identifier.fromNamespaceAndPath(MineralIndustryMod.MODID, "textures/gui/container/borer_flame_empty.png");
    private static final Identifier FLAME_FULL =
            Identifier.fromNamespaceAndPath(MineralIndustryMod.MODID, "textures/gui/container/borer_flame_full.png");

    private static final int ARROW_W = 22;
    private static final int ARROW_H = 12;
    private static final int FLAME_W = 10;
    private static final int FLAME_H = 12;

    private static final int TEXT_COLOR = 0x404040;
    private static final int BAD_COLOR = 0xAA2222;

    public BorerCoreScreen(BorerCoreMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 176;
        this.imageHeight = 196;
        this.titleLabelX = 8;
        this.titleLabelY = 6;
        this.inventoryLabelX = BorerCoreMenu.INV_X;
        this.inventoryLabelY = 101;
    }

    @SubscribeEvent
    public static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(MineralMenus.BORER_CORE.get(), BorerCoreScreen::new);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        // 底图 borer.png 为 256×256 画布：左上 176×196 是面板，右侧是素材区（不绘制）
        graphics.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, leftPos, topPos, 0.0F, 0.0F, imageWidth, imageHeight, 256, 256);

        // 进度箭头：先画空箭头底，再按 progress(0..1000) 从左向右叠加满箭头
        graphics.blit(RenderPipelines.GUI_TEXTURED, ARROW_EMPTY, leftPos + BorerCoreMenu.ARROW_X, topPos + BorerCoreMenu.ARROW_Y,
                0.0F, 0.0F, ARROW_W, ARROW_H, ARROW_W, ARROW_H);
        int progress = menu.getProgressScaled();
        if (progress > 0) {
            int w = Math.max(1, Math.min(ARROW_W, (progress * ARROW_W + 999) / 1000));
            graphics.blit(RenderPipelines.GUI_TEXTURED, ARROW_FULL, leftPos + BorerCoreMenu.ARROW_X, topPos + BorerCoreMenu.ARROW_Y,
                    0.0F, 0.0F, w, ARROW_H, ARROW_W, ARROW_H);
        }

        // 燃烧火苗：先画空火苗底，再按剩余燃烧时间从底部向上叠加满火苗
        graphics.blit(RenderPipelines.GUI_TEXTURED, FLAME_EMPTY, leftPos + BorerCoreMenu.FLAME_X, topPos + BorerCoreMenu.FLAME_Y,
                0.0F, 0.0F, FLAME_W, FLAME_H, FLAME_W, FLAME_H);
        int burnTime = menu.getBurnTime();
        int burnTotal = menu.getBurnTotal();
        if (burnTime > 0 && burnTotal > 0) {
            int h = Math.max(1, Math.min(FLAME_H, (burnTime * FLAME_H + burnTotal - 1) / burnTotal));
            int srcV = FLAME_H - h;
            graphics.blit(RenderPipelines.GUI_TEXTURED, FLAME_FULL, leftPos + BorerCoreMenu.FLAME_X,
                    topPos + BorerCoreMenu.FLAME_Y + srcV, 0.0F, (float) srcV, FLAME_W, h, FLAME_W, FLAME_H);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderLabels(graphics, mouseX, mouseY);

        int status = menu.getStatus();
        boolean bad = isBadStatus(status);
        Component statusText = statusText(status);
        // 状态词右对齐，避开 (46..55, 38..46) 的火焰叠加位
        int statusWidth = font.width(statusText);
        int statusX = Math.max(BorerCoreMenu.STATUS_X, imageWidth - 8 - statusWidth);
        graphics.drawString(font, statusText, statusX, BorerCoreMenu.STATUS_Y, bad ? BAD_COLOR : TEXT_COLOR, false);

        // 左侧：已挖格数（工作/受阻时显示 n/9；移动阶段加 > 标记）
        String blocks = menu.getBlocksDone() + "/9" + (menu.getPhase() == 1 ? " >" : "");
        int blocksMaxW = Math.max(16, statusX - BorerCoreMenu.STATUS_X - 4);
        graphics.drawString(font, font.plainSubstrByWidth(blocks, blocksMaxW), BorerCoreMenu.STATUS_X, BorerCoreMenu.STATUS_Y,
                TEXT_COLOR, false);
    }

    private static boolean isBadStatus(int status) {
        switch (status) {
            case BorerCoreMenu.STATUS_NO_FUEL:
            case BorerCoreMenu.STATUS_NO_DRILL:
            case BorerCoreMenu.STATUS_NO_RAIL:
            case BorerCoreMenu.STATUS_NO_ROADBED:
            case BorerCoreMenu.STATUS_STORAGE_FULL:
            case BorerCoreMenu.STATUS_OBSTRUCTED:
            case BorerCoreMenu.STATUS_INVALID:
                return true;
            default:
                return false;
        }
    }

    private static Component statusText(int status) {
        switch (status) {
            case BorerCoreMenu.STATUS_WORKING:
                return Component.translatable("mineralindustry.message.working");
            case BorerCoreMenu.STATUS_NO_FUEL:
                return Component.translatable("mineralindustry.message.no_fuel");
            case BorerCoreMenu.STATUS_NO_DRILL:
                return Component.translatable("mineralindustry.message.no_drill");
            case BorerCoreMenu.STATUS_NO_RAIL:
                return Component.translatable("mineralindustry.message.no_rail");
            case BorerCoreMenu.STATUS_NO_ROADBED:
                return Component.translatable("mineralindustry.message.no_roadbed");
            case BorerCoreMenu.STATUS_STORAGE_FULL:
                return Component.translatable("mineralindustry.message.storage_full");
            case BorerCoreMenu.STATUS_OBSTRUCTED:
                return Component.translatable("mineralindustry.message.obstructed");
            case BorerCoreMenu.STATUS_PAUSED:
                return Component.translatable("mineralindustry.message.paused");
            case BorerCoreMenu.STATUS_INVALID:
                return Component.translatable("mineralindustry.message.invalid");
            case BorerCoreMenu.STATUS_IDLE:
            default:
                return Component.translatable("mineralindustry.message.idle");
        }
    }
}
