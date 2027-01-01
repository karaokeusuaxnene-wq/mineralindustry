package com.toolkit.mineralindustry.block;

import com.toolkit.industry.energy.FluidHolder;
import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralConfig;
import com.toolkit.mineralindustry.MineralFluids;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 冲压机导流槽（唯一进液口）：单罐只收 3 种熔融金属，空或同种才收；只进不出（canDrain=false / drain 恒 EMPTY）。
 * 冲压机主控通过 {@link #consumeMolten(int)} 内部消耗金属液；外部（桶/管道）只能注入。
 */
public class PressLaunderBlockEntity extends BlockEntity implements FluidHolder {
    public static final int TANK = 0;

    public FluidStack fluid = FluidStack.EMPTY;

    public PressLaunderBlockEntity(BlockPos pos, BlockState state) {
        super(MineralBlockEntities.PRESS_LAUNDER.get(), pos, state);
    }

    public static boolean isMoltenMetal(Fluid fluid) {
        return fluid == MineralFluids.MOLTEN_IRON.get()
                || fluid == MineralFluids.MOLTEN_COPPER.get()
                || fluid == MineralFluids.MOLTEN_GOLD.get();
    }

    public int capacity() {
        return MineralConfig.PRESS_MOLTEN_CAPACITY.get();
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
        if (tank != TANK || resource.isEmpty()) {
            return false;
        }
        if (!isMoltenMetal(resource.getFluid())) {
            return false;
        }
        return fluid.isEmpty() || FluidStack.isSameFluidSameComponents(fluid, resource);
    }

    /** 设计：导流槽只进不出，管道/外部不得抽液。 */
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
            updateLit();
        }
        return filled;
    }

    @Override
    public FluidStack drain(int tank, int maxAmount, boolean simulate) {
        // 只进不出：无论 canDrain 如何，这里都返回空；冲压机内部消耗走 consumeMolten。
        return FluidStack.EMPTY;
    }

    /** 冲压机主控内部消耗金属液；返回实际扣掉的 mB。 */
    public int consumeMolten(int amount) {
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
            updateLit();
        }
        return taken;
    }

    /** 有液 → lit=true（发光+贴图），空 → lit=false。 */
    private void updateLit() {
        Level lvl = this.level;
        if (lvl == null || lvl.isClientSide()) {
            return;
        }
        BlockState state = getBlockState();
        if (!(state.getBlock() instanceof PressLaunderBlock)) {
            return;
        }
        boolean lit = !fluid.isEmpty();
        if (state.getValue(PressLaunderBlock.LIT) != lit) {
            lvl.setBlock(worldPosition, state.setValue(PressLaunderBlock.LIT, lit), 3);
        }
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
                if (f != null && isMoltenMetal(f)) {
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
