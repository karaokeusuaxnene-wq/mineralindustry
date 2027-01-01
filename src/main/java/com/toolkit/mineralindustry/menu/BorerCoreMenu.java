package com.toolkit.mineralindustry.menu;

import com.toolkit.mineralindustry.MineralMenus;
import com.toolkit.mineralindustry.block.BorerCoreBlockEntity;
import com.toolkit.mineralindustry.item.BorerDrillItem;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * 掘进采矿机菜单：4 个输入槽（钻头/燃料/铁轨/路基）+ 27 格产物仓（只出不进）+ 标准玩家背包。
 * 槽位坐标与贴图 borer.png 对应（176x196）。
 */
public class BorerCoreMenu extends AbstractContainerMenu {
    // 槽位布局（相对面板左上角）
    public static final int DRILL_X = 20;
    public static final int DRILL_Y = 18;
    public static final int FUEL_X = 44;
    public static final int FUEL_Y = 18;
    public static final int RAIL_X = 96;
    public static final int RAIL_Y = 18;
    public static final int ROADBED_X = 120;
    public static final int ROADBED_Y = 18;
    public static final int OUTPUT_X = 8;
    public static final int OUTPUT_Y = 48;
    public static final int INV_X = 8;
    public static final int INV_Y = 112;
    public static final int HOTBAR_Y = 170;
    public static final int ARROW_X = 68;
    public static final int ARROW_Y = 22;
    public static final int FLAME_X = 46;
    public static final int FLAME_Y = 38;
    public static final int STATUS_X = 8;
    public static final int STATUS_Y = 38;

    public static final int SIZE = BorerCoreBlockEntity.SIZE;
    public static final int PLAYER_INV_START = SIZE;
    public static final int HOTBAR_START = SIZE + 27;
    public static final int TOTAL_SLOTS = SIZE + 36;

    // 状态码（与 BE 一致）
    public static final int STATUS_IDLE = 0;
    public static final int STATUS_WORKING = 1;
    public static final int STATUS_NO_FUEL = 2;
    public static final int STATUS_NO_DRILL = 3;
    public static final int STATUS_NO_RAIL = 4;
    public static final int STATUS_NO_ROADBED = 5;
    public static final int STATUS_STORAGE_FULL = 6;
    public static final int STATUS_OBSTRUCTED = 7;
    public static final int STATUS_PAUSED = 8;
    public static final int STATUS_INVALID = 9;

    private final Container container;
    private final ContainerData data;
    /** 服务端用于判断燃料；客户端兜底为 null（只影响客户端预测，服务端仍严格校验）。 */
    private final Level level;

    public BorerCoreMenu(int id, Inventory inv) {
        this(id, inv, new SimpleContainer(SIZE), new SimpleContainerData(8), null);
    }

    public BorerCoreMenu(int id, Inventory inv, BorerCoreBlockEntity be) {
        this(id, inv, be, be.getData(), be.getLevel());
    }

    private BorerCoreMenu(int id, Inventory inv, Container container, ContainerData data, Level level) {
        super(MineralMenus.BORER_CORE.get(), id);
        checkContainerSize(container, SIZE);
        this.container = container;
        this.data = data;
        this.level = level;
        this.addDataSlots(data);

        // 0 钻头
        this.addSlot(new Slot(container, BorerCoreBlockEntity.SLOT_DRILL, DRILL_X, DRILL_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.getItem() instanceof BorerDrillItem;
            }
        });
        // 1 燃料
        this.addSlot(new Slot(container, BorerCoreBlockEntity.SLOT_FUEL, FUEL_X, FUEL_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return BorerCoreBlockEntity.isAllowedInSlot(BorerCoreMenu.this.level, BorerCoreBlockEntity.SLOT_FUEL, stack);
            }
        });
        // 2 铁轨（只收 minecraft:rail）
        this.addSlot(new Slot(container, BorerCoreBlockEntity.SLOT_RAIL, RAIL_X, RAIL_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.is(Items.RAIL);
            }
        });
        // 3 路基
        this.addSlot(new Slot(container, BorerCoreBlockEntity.SLOT_ROADBED, ROADBED_X, ROADBED_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.is(com.toolkit.mineralindustry.MineralItems.ROADBED.get());
            }
        });
        // 4..30 产物仓：只出不进
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int slot = BorerCoreBlockEntity.OUTPUT_START + row * 9 + col;
                this.addSlot(new Slot(container, slot, OUTPUT_X + col * 18, OUTPUT_Y + row * 18) {
                    @Override
                    public boolean mayPlace(ItemStack stack) {
                        return false;
                    }
                });
            }
        }
        // 玩家背包 27 格
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(inv, col + row * 9 + 9, INV_X + col * 18, INV_Y + row * 18));
            }
        }
        // 快捷栏 9 格
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(inv, col, INV_X + col * 18, HOTBAR_Y));
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return this.container.stillValid(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= this.slots.size()) {
            return ItemStack.EMPTY;
        }
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack result = stack.copy();
        if (index < SIZE) {
            // 机器槽 → 玩家背包
            if (!this.moveItemStackTo(stack, PLAYER_INV_START, TOTAL_SLOTS, true)) {
                return ItemStack.EMPTY;
            }
        } else if (index < HOTBAR_START) {
            // 背包 → 机器（按槽位过滤自动匹配），放不进则进快捷栏
            if (!this.moveItemStackTo(stack, 0, SIZE, false)) {
                if (!this.moveItemStackTo(stack, HOTBAR_START, TOTAL_SLOTS, false)) {
                    return ItemStack.EMPTY;
                }
            }
        } else {
            // 快捷栏 → 机器，否则背包
            if (!this.moveItemStackTo(stack, 0, SIZE, false)) {
                if (!this.moveItemStackTo(stack, PLAYER_INV_START, HOTBAR_START, false)) {
                    return ItemStack.EMPTY;
                }
            }
        }
        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == result.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        return result;
    }

    // ---------- ContainerData 读取（菜单索引 0..7） ----------
    public int getStatus() {
        return this.data.get(0);
    }

    /** 0..1000 */
    public int getProgressScaled() {
        return this.data.get(1);
    }

    public int getBlocksDone() {
        return this.data.get(2);
    }

    public int getPhase() {
        return this.data.get(3);
    }

    public int getBurnTime() {
        return this.data.get(4);
    }

    public int getBurnTotal() {
        return this.data.get(5);
    }

    public int getDrillDamage() {
        return this.data.get(6);
    }

    public int getDrillMax() {
        return this.data.get(7);
    }
}
