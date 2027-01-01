package com.toolkit.mineralindustry.block;

import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralItems;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * 冲压机模板槽：1 格容器，只收 5 种模具（mold_ingot/block/plate/rod/gear）。
 * 右键装/换/取由 {@link PressMoldBlock} 处理；漏斗可从顶/侧塞入模具、也可抽出。
 */
public class PressMoldBlockEntity extends BlockEntity implements Container {
    public static final int SIZE = 1;
    public static final int SLOT_MOLD = 0;

    private final NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);

    public PressMoldBlockEntity(BlockPos pos, BlockState state) {
        super(MineralBlockEntities.PRESS_MOLD.get(), pos, state);
    }

    /** 是否为真正的冲压模具（不含模具基体 mold_base）。 */
    public static boolean isMoldItem(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        return item == MineralItems.MOLD_INGOT.get()
                || item == MineralItems.MOLD_BLOCK.get()
                || item == MineralItems.MOLD_PLATE.get()
                || item == MineralItems.MOLD_ROD.get()
                || item == MineralItems.MOLD_GEAR.get();
    }

    // ---------------- Container ----------------

    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    public boolean isEmpty() {
        return items.get(SLOT_MOLD).isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot == SLOT_MOLD ? items.get(SLOT_MOLD) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot != SLOT_MOLD || amount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = ContainerHelper.removeItem(items, SLOT_MOLD, amount);
        if (!removed.isEmpty()) {
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot != SLOT_MOLD) {
            return ItemStack.EMPTY;
        }
        return ContainerHelper.takeItem(items, SLOT_MOLD);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot != SLOT_MOLD) {
            return;
        }
        if (!stack.isEmpty() && !isMoldItem(stack)) {
            return;
        }
        int max = Math.min(getMaxStackSize(), stack.getMaxStackSize());
        if (stack.getCount() > max) {
            stack.setCount(max);
        }
        items.set(SLOT_MOLD, stack);
        setChanged();
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return slot == SLOT_MOLD && isMoldItem(stack);
    }

    @Override
    public int getMaxStackSize() {
        return 64;
    }

    @Override
    public boolean stillValid(Player player) {
        return Container.stillValidBlockEntity(this, player);
    }

    @Override
    public void clearContent() {
        items.clear();
        setChanged();
    }

    // ---------------- 存档 / 同步 ----------------

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        ContainerHelper.saveAllItems(output, items);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        items.clear();
        ContainerHelper.loadAllItems(input, items);
        ItemStack in = items.get(SLOT_MOLD);
        if (!in.isEmpty() && !isMoldItem(in)) {
            items.set(SLOT_MOLD, ItemStack.EMPTY);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return this.saveCustomOnly(registries);
    }
}
