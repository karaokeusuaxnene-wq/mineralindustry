package com.toolkit.mineralindustry.menu;

import java.util.List;

import javax.annotation.Nullable;

import com.toolkit.mineralindustry.MineralMenus;
import com.toolkit.mineralindustry.block.PressPowerBlockEntity;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * 冲压机 GUI 菜单（176×166）：
 * 槽 0 = 模具显示格 (118,17)（只读，镜像 press_mold 的槽，不能拿取/放入）；
 * 槽 1 = 输出槽 (118,45)（只出不进）；
 * 槽 2..37 = 玩家背包 3×9（y=84/102/120）+ 快捷栏（y=142）。
 */
public class PressPowerMenu extends AbstractContainerMenu {
    public static final int SLOT_MOLD = 0;
    public static final int SLOT_OUTPUT = 1;
    public static final int SLOT_PLAYER_START = 2;
    public static final int SLOT_PLAYER_MAIN_START = 2;
    public static final int SLOT_PLAYER_MAIN_END = 29;
    public static final int SLOT_PLAYER_HOTBAR_START = 29;
    public static final int SLOT_PLAYER_END = 38;
    public static final int SLOT_COUNT = 38;

    private final Container output;
    private final MoldDisplayContainer moldDisplay;
    private final ContainerData data;

    /** 客户端构造：输出槽用本地 SimpleContainer（由服务端同步填充），模具格只用本地缓存。 */
    public PressPowerMenu(int id, Inventory inv) {
        this(id, inv, new SimpleContainer(PressPowerBlockEntity.SIZE),
                new SimpleContainerData(PressPowerBlockEntity.DATA_COUNT), null);
    }

    /** 服务端构造：输出槽直接是主控 BE，模具格镜像模板槽 BE。 */
    public PressPowerMenu(int id, Inventory inv, PressPowerBlockEntity be) {
        this(id, inv, be, be, be);
    }

    private PressPowerMenu(int id, Inventory inv, Container output, ContainerData data, @Nullable PressPowerBlockEntity be) {
        super(MineralMenus.PRESS_POWER.get(), id);
        checkContainerSize(output, PressPowerBlockEntity.SIZE);
        checkContainerDataCount(data, PressPowerBlockEntity.DATA_COUNT);
        this.output = output;
        this.data = data;
        this.moldDisplay = new MoldDisplayContainer(be);

        // 槽 0：模具显示格（只读）
        this.addSlot(new Slot(moldDisplay, 0, 118, 17) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }

            @Override
            public boolean mayPickup(Player player) {
                return false;
            }
        });
        // 槽 1：输出槽（只出不进）
        this.addSlot(new Slot(output, PressPowerBlockEntity.SLOT_OUTPUT, 118, 45) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }
        });
        // 玩家背包 3×9
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(inv, col + row * 9 + 9, 8 + col * 18, 84 + row * 18));
            }
        }
        // 快捷栏 9 格
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(inv, col, 8 + col * 18, 142));
        }
        this.addDataSlots(data);
    }

    // ---------------- 数据槽读取 ----------------

    public int getStatus() {
        return data.get(PressPowerBlockEntity.DATA_STATUS);
    }

    public int getProgress() {
        return data.get(PressPowerBlockEntity.DATA_PROGRESS);
    }

    public int getMaxProgress() {
        return data.get(PressPowerBlockEntity.DATA_MAX_PROGRESS);
    }

    public int getEnergy() {
        return data.get(PressPowerBlockEntity.DATA_ENERGY);
    }

    public int getBuffer() {
        return data.get(PressPowerBlockEntity.DATA_BUFFER);
    }

    public int getMolten() {
        return data.get(PressPowerBlockEntity.DATA_MOLTEN);
    }

    public int getMoltenCap() {
        return data.get(PressPowerBlockEntity.DATA_MOLTEN_CAP);
    }

    public int getMoltenKind() {
        return data.get(PressPowerBlockEntity.DATA_MOLTEN_KIND);
    }

    public int getWater() {
        return data.get(PressPowerBlockEntity.DATA_WATER);
    }

    public int getWaterCap() {
        return data.get(PressPowerBlockEntity.DATA_WATER_CAP);
    }

    public boolean isStructureValid() {
        return data.get(PressPowerBlockEntity.DATA_VALID) != 0;
    }

    /** 模具显示格里的物品（只读）。 */
    public ItemStack getMoldStack() {
        return moldDisplay.getItem(0);
    }

    public ContainerData data() {
        return data;
    }

    // ---------------- 菜单基础 ----------------

    @Override
    public boolean stillValid(Player player) {
        return output.stillValid(player);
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
        if (index == SLOT_OUTPUT) {
            // 输出 → 玩家背包
            if (!this.moveItemStackTo(stack, SLOT_PLAYER_START, SLOT_PLAYER_END, true)) {
                return ItemStack.EMPTY;
            }
        } else if (index == SLOT_MOLD) {
            // 只读显示格：不可快速移动
            return ItemStack.EMPTY;
        } else if (index < SLOT_PLAYER_HOTBAR_START) {
            // 背包主区 → 快捷栏
            if (!this.moveItemStackTo(stack, SLOT_PLAYER_HOTBAR_START, SLOT_PLAYER_END, false)) {
                return ItemStack.EMPTY;
            }
        } else {
            // 快捷栏 → 背包主区
            if (!this.moveItemStackTo(stack, SLOT_PLAYER_MAIN_START, SLOT_PLAYER_MAIN_END, false)) {
                return ItemStack.EMPTY;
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

    /** 模具显示格容器：服务端直接读模板槽 BE；客户端用缓存（由槽位同步包写入）。 */
    private static final class MoldDisplayContainer implements Container {
        @Nullable
        private final PressPowerBlockEntity be;
        private final SimpleContainer cache = new SimpleContainer(1);

        MoldDisplayContainer(@Nullable PressPowerBlockEntity be) {
            this.be = be;
        }

        @Override
        public int getContainerSize() {
            return 1;
        }

        @Override
        public boolean isEmpty() {
            return getItem(0).isEmpty();
        }

        @Override
        public ItemStack getItem(int slot) {
            if (be != null) {
                return be.getMoldStack();
            }
            return cache.getItem(0);
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            // 只读
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            // 只读
            return ItemStack.EMPTY;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (be == null) {
                cache.setItem(0, stack);
            }
        }

        @Override
        public void setChanged() {
            if (be == null) {
                cache.setChanged();
            }
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
            cache.clearContent();
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return false;
        }

        @Override
        public int getMaxStackSize() {
            return 64;
        }
    }

    /** 仅测试用：菜单里的槽位列表。 */
    public List<Slot> slotsView() {
        return this.slots;
    }
}
