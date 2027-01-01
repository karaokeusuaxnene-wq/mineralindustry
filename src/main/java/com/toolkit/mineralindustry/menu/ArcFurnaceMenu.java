package com.toolkit.mineralindustry.menu;

import javax.annotation.Nullable;

import com.toolkit.mineralindustry.MineralMenus;
import com.toolkit.mineralindustry.block.ArcFurnaceBlockEntity;

import net.minecraft.server.level.ServerLevel;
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
 * 电弧冶炼炉菜单。
 * 槽位：0 = 燃料槽（主控内置 1 格）；1..27 = 玩家背包 3×9；28..36 = 快捷栏 9。
 * 输入 9 格熔炼队列是主控内部队列（经加料口塞入），通过 ContainerData（DATA_QUEUE_COUNT）显示数量。
 */
public class ArcFurnaceMenu extends AbstractContainerMenu {
    public static final int SLOT_FUEL = 0;
    public static final int PLAYER_INV_START = 1;
    public static final int HOTBAR_START = 28;
    public static final int SLOT_COUNT = 37;

    @Nullable
    private final ArcFurnaceBlockEntity core;
    @Nullable
    private final Inventory inventory;
    private final Container fuelContainer;
    private final ContainerData data;

    /** 客户端/注册用构造器（MineralMenus 使用）。 */
    public ArcFurnaceMenu(int id, Inventory inv) {
        this(id, inv, null);
    }

    /** 服务端构造器：直接绑定主控。inv 允许为 null（headless 自测）。 */
    public ArcFurnaceMenu(int id, @Nullable Inventory inv, @Nullable ArcFurnaceBlockEntity core) {
        super(MineralMenus.ARC_FURNACE.get(), id);
        this.core = core;
        this.inventory = inv;
        if (core != null) {
            this.fuelContainer = core.getFuelContainer();
            this.data = core;
        } else {
            this.fuelContainer = new SimpleContainer(1);
            this.data = new SimpleContainerData(ArcFurnaceBlockEntity.DATA_COUNT);
        }
        this.checkContainerDataCount(this.data, ArcFurnaceBlockEntity.DATA_COUNT);

        // 0: 燃料槽（56,53）
        this.addSlot(new Slot(this.fuelContainer, 0, 56, 53) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                if (stack.isEmpty()) return false;
                if (ArcFurnaceMenu.this.core != null && ArcFurnaceMenu.this.core.getLevel() instanceof ServerLevel sl) {
                    return sl.fuelValues().isFuel(stack);
                }
                return true;
            }
        });

        // 玩家背包 3×9 + 快捷栏
        if (inv != null) {
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 9; col++) {
                    this.addSlot(new Slot(inv, col + row * 9 + 9, 8 + col * 18, 84 + row * 18));
                }
            }
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(inv, col, 8 + col * 18, 142));
            }
        }

        this.addDataSlots(this.data);
    }

    public ContainerData getData() {
        return data;
    }

    @Nullable
    public ArcFurnaceBlockEntity getCore() {
        return core;
    }

    public int getSlotCount() {
        return this.slots.size();
    }

    public int getDataCount() {
        return this.data.getCount();
    }

    public int getDataInt(int index) {
        return this.data.get(index);
    }

    public int getProgress() {
        return data.get(ArcFurnaceBlockEntity.DATA_PROGRESS);
    }

    public int getRecipeTicks() {
        return data.get(ArcFurnaceBlockEntity.DATA_RECIPE_TICKS);
    }

    public int getEnergy() {
        return data.get(ArcFurnaceBlockEntity.DATA_ENERGY);
    }

    public int getEnergyCap() {
        return Math.max(1, data.get(ArcFurnaceBlockEntity.DATA_ENERGY_CAP));
    }

    public int getFluidTotal() {
        return data.get(ArcFurnaceBlockEntity.DATA_FLUID_TOTAL);
    }

    public int getFluidCap() {
        return Math.max(1, data.get(ArcFurnaceBlockEntity.DATA_FLUID_CAP));
    }

    public int getLayerCount() {
        return data.get(ArcFurnaceBlockEntity.DATA_LAYER_COUNT);
    }

    public int getLayerFluidId(int layer) {
        return switch (layer) {
            case 0 -> data.get(ArcFurnaceBlockEntity.DATA_LAYER0_FLUID);
            case 1 -> data.get(ArcFurnaceBlockEntity.DATA_LAYER1_FLUID);
            case 2 -> data.get(ArcFurnaceBlockEntity.DATA_LAYER2_FLUID);
            default -> -1;
        };
    }

    public int getLayerAmount(int layer) {
        return switch (layer) {
            case 0 -> data.get(ArcFurnaceBlockEntity.DATA_LAYER0_AMOUNT);
            case 1 -> data.get(ArcFurnaceBlockEntity.DATA_LAYER1_AMOUNT);
            case 2 -> data.get(ArcFurnaceBlockEntity.DATA_LAYER2_AMOUNT);
            default -> 0;
        };
    }

    public int getBurnTime() {
        return data.get(ArcFurnaceBlockEntity.DATA_BURN_TIME);
    }

    public int getBurnTotal() {
        return data.get(ArcFurnaceBlockEntity.DATA_BURN_TOTAL);
    }

    public int getStatus() {
        return data.get(ArcFurnaceBlockEntity.DATA_STATUS);
    }

    public int getQueueCount() {
        return data.get(ArcFurnaceBlockEntity.DATA_QUEUE_COUNT);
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
        ItemStack original = stack.copy();
        if (index == SLOT_FUEL) {
            // 燃料槽 → 玩家背包
            if (!this.moveItemStackTo(stack, PLAYER_INV_START, SLOT_COUNT, true)) {
                return ItemStack.EMPTY;
            }
            slot.onQuickCraft(stack, original);
        } else if (index >= PLAYER_INV_START && index < SLOT_COUNT) {
            boolean moved = false;
            if (player.level() instanceof ServerLevel sl && sl.fuelValues().isFuel(stack)
                    && !this.slots.get(SLOT_FUEL).hasItem()) {
                moved = this.moveItemStackTo(stack, SLOT_FUEL, SLOT_FUEL + 1, false);
            }
            if (!moved && this.core != null && player.level() instanceof ServerLevel sl && this.core.isSmeltable(sl, stack)) {
                int inserted = this.core.insertQueue(sl, stack);
                if (inserted > 0) {
                    return original.copyWithCount(inserted);
                }
            }
            if (!moved) {
                if (index < HOTBAR_START) {
                    moved = this.moveItemStackTo(stack, HOTBAR_START, SLOT_COUNT, false);
                } else {
                    moved = this.moveItemStackTo(stack, PLAYER_INV_START, HOTBAR_START, false);
                }
            }
            if (!moved) {
                return ItemStack.EMPTY;
            }
        } else {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        if (this.core != null) {
            return Container.stillValidBlockEntity(this.core, player);
        }
        return this.inventory != null;
    }
}
