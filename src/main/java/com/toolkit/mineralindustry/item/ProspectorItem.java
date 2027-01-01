package com.toolkit.mineralindustry.item;

import com.toolkit.mineralindustry.MineralConfig;
import com.toolkit.mineralindustry.worldgen.VeinDef;
import com.toolkit.mineralindustry.worldgen.VeinHit;
import com.toolkit.mineralindustry.worldgen.VeinSampler;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * 勘探锤（guide §2.2）：不消耗、不在客户端计算，只读 (seed, 维度, 坐标) 找当前 cell 半径内最近的矿脉，
 * 通过 actionbar 播报方向 8 向 / 水平距离 / 中心深度范围 / 矿脉名与品位，冷却 20 tick（可配置）。
 *
 * <p>文案全部走 translatable 键（见 {@link #KEY_FOUND} 等），中文翻译由资源文件提供：
 * <ul>
 *   <li>{@code mineralindustry.message.prospector_found}：6 参
 *       (矿脉名组件, 方向组件, 距离 int, 深度下界 int, 深度上界 int, 品位组件)</li>
 *   <li>{@code mineralindustry.message.prospector_near}：无参（距离 ≤ 32 时以 {@code " · "} 追加）</li>
 *   <li>{@code mineralindustry.message.prospector_none}：1 参（搜索半径 int）</li>
 *   <li>{@code mineralindustry.message.prospector_cooldown}：无参（仅当原版/配置外部阻拦时兜底）</li>
 * </ul>
 * 方向键 {@code mineralindustry.direction.<north|northeast|east|southeast|south|southwest|west|northwest>}；
 * 矿脉名 {@code mineralindustry.vein.<id>}；品位 {@code mineralindustry.grade.<poor|medium|rich|fine|fuel|sulfur>}。</p>
 *
 * <p>搜索只遍历半径覆盖的 cells（每个 cell 一次确定性采样），不加载区块、不改变世界；
 * 「方向」按实际指向矿脉中心（中心方块 +0.5 的中心）的向量 atan2 分 8 扇区（+x 东、+z 南），
 * 距离 = 中心水平距离四舍五入取整。</p>
 */
public class ProspectorItem extends Item {
    public static final String KEY_FOUND = "mineralindustry.message.prospector_found";
    public static final String KEY_NEAR = "mineralindustry.message.prospector_near";
    public static final String KEY_NONE = "mineralindustry.message.prospector_none";
    public static final String KEY_COOLDOWN = "mineralindustry.message.prospector_cooldown";
    public static final String KEY_DIRECTION_PREFIX = "mineralindustry.direction.";
    /** 距离 ≤ 此值（四舍五入后）时追加「就在脚下」（方块）。 */
    public static final int NEAR_DISTANCE = 32;
    /** 8 向索引 0..7 对应 east, southeast, south, southwest, west, northwest, north, northeast。 */
    public static final String[] DIRECTION_NAMES = {
            "east", "southeast", "south", "southwest", "west", "northwest", "north", "northeast"
    };
    /** 「就在脚下」前的分隔符。 */
    public static final String NEAR_SEPARATOR = " · ";

    public ProspectorItem(Properties properties) {
        super(properties);
    }

    /** 右键方块：与右键空气走同一逻辑（不是对着方块才触发）。 */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        return use(context.getLevel(), player, context.getHand());
    }

    /** 右键空气/方块：服务端查最近矿脉并播报；客户端只返回 SUCCESS 不做计算。 */
    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!(level instanceof ServerLevel server)) {
            return InteractionResult.SUCCESS;
        }
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) {
            // 正常路径下客户端已按冷却拦截；这是双端/指令等情况的兜底文案，不重置冷却。
            player.displayClientMessage(Component.translatable(KEY_COOLDOWN), true);
            return InteractionResult.FAIL;
        }
        int cooldownTicks = MineralConfig.PROSPECTOR_COOLDOWN_TICKS.get();
        int radius = MineralConfig.PROSPECTOR_SEARCH_RADIUS.get();
        long seed = server.getSeed();
        long salt = VeinSampler.dimSalt(server.dimension());
        double px = player.getX();
        double pz = player.getZ();

        VeinHit hit = VeinSampler.nearestVein(seed, salt, px, pz, radius, VeinSampler.configuredDensityPercent());
        Component message = hit != null ? foundMessage(hit, px, pz) : noneMessage(radius);
        player.displayClientMessage(message, true);
        if (cooldownTicks > 0) {
            player.getCooldowns().addCooldown(stack, cooldownTicks);
        }
        return InteractionResult.SUCCESS;
    }

    /** 未发现文案：{@code mineralindustry.message.prospector_none}（参数：搜索半径）。 */
    public static Component noneMessage(int radius) {
        return Component.translatable(KEY_NONE, radius);
    }

    /**
     * 发现文案：矿脉名 · 方向 距离 格 · 深度 min～max · 品位；距离 ≤ 32 再追加「 · 就在脚下」。
     * 参数顺序与 assets 约定一致：name, direction, distance, minY, maxY, grade。
     */
    public static Component foundMessage(VeinHit hit, double x, double z) {
        VeinDef def = hit.def();
        double dx = hit.dx(x);
        double dz = hit.dz(z);
        double distance = Math.hypot(dx, dz);
        int shown = (int) Math.round(distance);
        MutableComponent message = Component.translatable(KEY_FOUND,
                Component.translatable(def.nameKey()),
                Component.translatable(directionKey(directionIndex(dx, dz))),
                shown,
                hit.minY(),
                hit.maxY(),
                Component.translatable(def.gradeKey()));
        if (shown <= NEAR_DISTANCE) {
            message.append(NEAR_SEPARATOR).append(Component.translatable(KEY_NEAR));
        }
        return message;
    }

    /**
     * 8 向索引：向量 (dx 东, dz 南) 的 atan2 角度分 8 个 45° 扇区（正东=0、东南=1、南=2…东北=7）。
     * 例：dx=1,dz=0 → east(0)；dx=1,dz=1 → southeast(1)；dx=0,dz=1 → south(2)；dx=-1,dz=1 → southwest(3)。
     */
    public static int directionIndex(double dx, double dz) {
        double degrees = Math.toDegrees(Math.atan2(dz, dx));
        return Math.floorMod((int) Math.floor((degrees + 22.5) / 45.0), 8);
    }

    /** 8 向名称（east/southeast/…/northeast）。 */
    public static String directionName(int index) {
        return DIRECTION_NAMES[Math.floorMod(index, 8)];
    }

    /** 8 向翻译键 {@code mineralindustry.direction.<name>}。 */
    public static String directionKey(int index) {
        return KEY_DIRECTION_PREFIX + directionName(index);
    }
}
