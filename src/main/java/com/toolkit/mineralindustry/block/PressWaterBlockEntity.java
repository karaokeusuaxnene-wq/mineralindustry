package com.toolkit.mineralindustry.block;

import com.toolkit.industry.energy.FluidHolder;
import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralConfig;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 冲压机储水槽：单罐只收 {@link Fluids#WATER}，容量 PRESS_WATER_CAPACITY；只进不出（canDrain=false / drain 恒 EMPTY）。
 * 冲压机主控通过 {@link #consumeWater(int)} 内部消耗水；外部（水桶/管道）只能注入。
 */
public class PressWaterBlockEntity extends BlockEntity implements FluidHolder {
    public static final int TANK = 0;

    public FluidStack fluid = FluidStack.EMPTY;

    public PressWaterBlockEntity(BlockPos pos, BlockState state) {
        super(MineralBlockEntities.PRESS_WATER.get(), pos, state);
    }

    public static boolean isWater(Fluid fluid) {
        return fluid == Fluids.WATER;
    }

    public int capacity() {
        return MineralConfig.PRESS_WATER_CAPACITY.get();
    }

    // ---------------- FluidHolder（只进不出） ----------------

    @Override
    public int getTankCount() {
        return 1;
    }

    @Override
    public FluidStack getFluid(int tank) {
        return tank == TANK ? fluid : FluidStack.EMPTY;
    }

    @Override
    public int getCapacity(int tank) {
        return tank == TANK ? capacity() : 0;
    }

    @Override
    public boolean canFill(int tank, FluidStack resource) {
        if (tank != TANK || resource.isEmpty() || !isWater(resource.getFluid())) {
            return false;
        }
        return fluid.isEmpty() || FluidStack.isSameFluidSameComponents(fluid, resource);
    }

    @Override
    public boolean canDrain(int tank) {
        return false;
    }

    @Override
    public int fill(int tank, FluidStack resource, boolean simulate) {
        if (!canFill(tank, resource)) {
            return 0;
        }
        int room = capacity() - fluid.getAmount();
        int filled = Math.min(room, resource.getAmount());
        if (filled <= 0) {
            return 0;
        }
        if (!simulate) {
            if (fluid.isEmpty()) {
                fluid = resource.copyWithAmount(filled);
            } else {
                fluid.grow(filled);
            }
            setChanged();
        }
        return filled;
    }

    @Override
    public FluidStack drain(int tank, int maxAmount, boolean simulate) {
        // 只进不出；冲压机内部消耗走 consumeWater。
        return FluidStack.EMPTY;
    }

    /** 冲压机主控内部消耗水；返回实际扣掉的 mB。 */
    public int consumeWater(int amount) {
        if (amount <= 0 || fluid.isEmpty()) {
            return 0;
        }
        int taken = Math.min(amount, fluid.getAmount());
        if (taken > 0) {
            if (fluid.getAmount() > taken) {
                fluid.shrink(taken);
            } else {
                fluid = FluidStack.EMPTY;
            }
            setChanged();
        }
        return taken;
    }

    // ---------------- 存档 / 同步 ----------------

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putInt("Amount", fluid.getAmount());
        output.putString("Fluid", fluid.isEmpty() ? "" : BuiltInRegistries.FLUID.getKey(fluid.getFluid()).toString());
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        int amount = input.getIntOr("Amount", 0);
        String id = input.getStringOr("Fluid", "");
        fluid = FluidStack.EMPTY;
        if (amount > 0 && !id.isEmpty()) {
            Identifier key = Identifier.tryParse(id);
            if (key != null) {
                Fluid f = BuiltInRegistries.FLUID.getValue(key);
                if (f != null && isWater(f)) {
                    fluid = new FluidStack(f, Math.min(amount, capacity()));
                }
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return this.saveCustomOnly(registries);
    }
}
