package com.toolkit.mineralindustry.item;

import java.util.Locale;
import java.util.function.Consumer;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

/**
 * 掘进采矿机钻头：只携带两项能力参数，耐久走原版耐久条。
 * 钢钻头 5.0 硬度 / 1.0 速度 / 4096 耐久；钨钻头 30.0 硬度 / 2.0 速度 / 16384 耐久（注册处给出）。
 */
public class BorerDrillItem extends Item {
    private final float maxHardness;
    private final float speed;

    public BorerDrillItem(float maxHardness, float speed, Properties properties) {
        super(properties);
        this.maxHardness = maxHardness;
        this.speed = speed;
    }

    public float maxHardness() {
        return maxHardness;
    }

    public float speed() {
        return speed;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display,
            Consumer<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, display, tooltip, flag);
        tooltip.accept(Component.translatable("mineralindustry.tooltip.borer_drill.max_hardness", format(maxHardness)));
        tooltip.accept(Component.translatable("mineralindustry.tooltip.borer_drill.speed", format(speed)));
    }

    private static String format(float value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
