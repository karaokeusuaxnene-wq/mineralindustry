package com.toolkit.mineralindustry.item;

import com.toolkit.mineralindustry.block.BorerStructure;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;

import java.util.function.Consumer;

/**
 * 「掘进采矿机」单物品：右键地面一次性摆出整台 3×3×2（18 格）掘进机。
 * 锚点 = 所点面外侧那一格（后层底部正中，放在地面/铁轨上），朝向 = 玩家水平面向的方向（整机往前方掘进）。
 * 18 格空间不足时提示并不消耗物品。拆除由 {@link BorerStructure#dismantle} 负责，任意一格掉落 1 个本物品。
 */
public class BorerPlacerItem extends BlockItem {
    public BorerPlacerItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        BlockPos clicked = context.getClickedPos();
        BlockPos base = level.getBlockState(clicked).canBeReplaced() ? clicked : clicked.relative(context.getClickedFace());
        Direction facing = context.getHorizontalDirection();
        boolean ok = BorerStructure.place(level, base, facing);
        if (!ok) {
            if (player != null) {
                player.displayClientMessage(Component.translatable("mineralindustry.message.borer_no_space"), true);
            }
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide()) {
            level.playSound(null, base, SoundType.METAL.getPlaceSound(), SoundSource.BLOCKS, 1.0F, 1.0F);
            if (player == null || !player.isCreative()) {
                ItemStack stack = context.getItemInHand();
                stack.shrink(1);
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display,
            Consumer<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, display, tooltip, flag);
        tooltip.accept(Component.translatable("mineralindustry.tooltip.borer_placer").withStyle(ChatFormatting.GRAY));
    }
}
