package com.toolkit.mineralindustry.block;

import javax.annotation.Nullable;

import com.toolkit.industry.energy.EnergyEndpoint;
import com.toolkit.industry.energy.EnergyEndpointProxy;
import com.toolkit.industry.energy.FluidHolder;
import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralConfig;
import com.toolkit.mineralindustry.MineralFluids;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 电弧冶炼炉端口（input / output / power）的方块实体：自身无状态，委托给所属主控。
 * 输出口实现 {@link FluidHolder}（tank0 = 主控最底层金属液）；电源口实现 {@link EnergyEndpointProxy}。
 */
public class ArcFurnacePartBlockEntity extends BlockEntity implements EnergyEndpointProxy, FluidHolder {
    @Nullable
    private BlockPos cachedCore;

    public ArcFurnacePartBlockEntity(BlockPos pos, BlockState state) {
        super(MineralBlockEntities.ARC_FURNACE_PART.get(), pos, state);
    }

    /** 找到并校验拥有本端口的主控；找不到返回 null（结构无效）。 */
    @Nullable
    public ArcFurnaceBlockEntity resolveCore() {
        if (!(level instanceof ServerLevel sl)) {
            return null;
        }
        if (cachedCore != null) {
            if (sl.getBlockEntity(cachedCore) instanceof ArcFurnaceBlockEntity core && core.containsRingPos(worldPosition)) {
                return core;
            }
            cachedCore = null;
        }
        int maxH = Math.max(1, MineralConfig.SMELTERY_MAX_WALL_HEIGHT.get());
        // 主控必在炉壁环上，端口也在环上：水平距离 ≤ 4，垂直距离 ≤ maxH+1（含端口正上方/正下方的情况）
        for (int dy = -(maxH + 1); dy <= maxH + 1; dy++) {
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    BlockPos p = worldPosition.offset(dx, dy, dz);
                    if (sl.getBlockState(p).getBlock() != com.toolkit.mineralindustry.MineralBlocks.ARC_FURNACE_ARC.get()) continue;
                    if (sl.getBlockEntity(p) instanceof ArcFurnaceBlockEntity core) {
                        if (core.refreshStructure(sl) && core.containsRingPos(worldPosition)) {
                            cachedCore = p;
                            return core;
                        }
                    }
                }
            }
        }
        return null;
    }

    public void invalidateCore() {
        cachedCore = null;
    }

    @Override
    public EnergyEndpoint resolveEndpoint() {
        return resolveCore();
    }

    // ---------------- FluidHolder（仅输出口有意义，其余端口委托同样安全） ----------------

    @Override
    public int getTankCount() {
        return 1;
    }

    @Override
    public FluidStack getFluid(int tank) {
        ArcFurnaceBlockEntity core = resolveCore();
        return core == null ? FluidStack.EMPTY : core.getFluid(tank);
    }

    @Override
    public int getCapacity(int tank) {
        ArcFurnaceBlockEntity core = resolveCore();
        return core == null ? 0 : core.getCapacity(tank);
    }

    @Override
    public boolean canFill(int tank, FluidStack resource) {
        return false;
    }

    @Override
    public boolean canDrain(int tank) {
        ArcFurnaceBlockEntity core = resolveCore();
        return core != null && core.canDrain(tank);
    }

    @Override
    public int fill(int tank, FluidStack resource, boolean simulate) {
        return 0;
    }

    @Override
    public FluidStack drain(int tank, int maxAmount, boolean simulate) {
        ArcFurnaceBlockEntity core = resolveCore();
        return core == null ? FluidStack.EMPTY : core.drain(tank, maxAmount, simulate);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return this.saveCustomOnly(registries);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (cachedCore != null) {
            output.putLong("CorePos", cachedCore.asLong());
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        long l = input.getLongOr("CorePos", Long.MIN_VALUE);
        if (l != Long.MIN_VALUE) {
            cachedCore = BlockPos.of(l);
        }
    }

    /** 端口相邻方向（用于 GUI/测试查询）。 */
    public static Direction[] allDirections() {
        return Direction.values();
    }

    /** 便于测试：判断该端口类型是否提供流体抽取。 */
    public boolean isOutputPort() {
        return getBlockState().getBlock() == com.toolkit.mineralindustry.MineralBlocks.ARC_FURNACE_OUTPUT.get();
    }

    /** 便于测试：当前主控底层液体对应的桶物品名。 */
    public static boolean isKnownMolten(FluidStack stack) {
        return stack != null && !stack.isEmpty() && (stack.getFluid().isSame(MineralFluids.MOLTEN_IRON.get())
                || stack.getFluid().isSame(MineralFluids.MOLTEN_COPPER.get())
                || stack.getFluid().isSame(MineralFluids.MOLTEN_GOLD.get()));
    }
}
