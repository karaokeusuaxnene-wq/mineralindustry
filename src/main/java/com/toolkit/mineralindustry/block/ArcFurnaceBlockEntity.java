package com.toolkit.mineralindustry.block;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.annotation.Nullable;

import com.toolkit.industry.energy.EnergyEndpoint;
import com.toolkit.industry.energy.FluidHolder;
import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralBlocks;
import com.toolkit.mineralindustry.MineralConfig;
import com.toolkit.mineralindustry.MineralFluids;
import com.toolkit.mineralindustry.MineralMenus;
import com.toolkit.mineralindustry.MineralRecipes;
import com.toolkit.mineralindustry.menu.ArcFurnaceMenu;
import com.toolkit.mineralindustry.recipe.ArcSmeltingRecipe;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 电弧冶炼炉主控（arc_furnace_arc 所在格）方块实体。
 *
 * <p>结构：底座 n×n（n∈{5,3}）+ 外圈炉壁环 h 层（1..maxWallHeight）+ 顶部敞口；
 * 环格 = wall 或任一端口或 arc；arc 恰 1 个且在环最顶层；内部 (n-2)²×h 全空气。
 * 本 BE 同时是多方块核心：能源端点、流体持有者（tank0 = 最底层金属液）、菜单提供者、GUI 数据源。</p>
 */
public class ArcFurnaceBlockEntity extends BlockEntity implements EnergyEndpoint, FluidHolder, MenuProvider, ContainerData {
    public static final int QUEUE_SIZE = 9;
    public static final int SLOT_FUEL = 0;

    public static final int STATUS_IDLE = 0;
    public static final int STATUS_WORKING = 1;
    public static final int STATUS_NO_POWER = 2;
    public static final int STATUS_TANK_FULL = 3;
    public static final int STATUS_PAUSED = 4;
    public static final int STATUS_INVALID = 5;

    // ContainerData 索引
    public static final int DATA_PROGRESS = 0;
    public static final int DATA_RECIPE_TICKS = 1;
    public static final int DATA_ENERGY = 2;
    public static final int DATA_ENERGY_CAP = 3;
    public static final int DATA_FLUID_TOTAL = 4;
    public static final int DATA_FLUID_CAP = 5;
    public static final int DATA_LAYER_COUNT = 6;
    public static final int DATA_LAYER0_FLUID = 7;
    public static final int DATA_LAYER0_AMOUNT = 8;
    public static final int DATA_LAYER1_FLUID = 9;
    public static final int DATA_LAYER1_AMOUNT = 10;
    public static final int DATA_LAYER2_FLUID = 11;
    public static final int DATA_LAYER2_AMOUNT = 12;
    public static final int DATA_BURN_TIME = 13;
    public static final int DATA_BURN_TOTAL = 14;
    public static final int DATA_STATUS = 15;
    public static final int DATA_QUEUE_COUNT = 16;
    public static final int DATA_COUNT = 17;

    /** 一层金属液（下标 0 = 最底层）。同一流体只会出现一层（同种合并）。 */
    public static final class Layer {
        public final Fluid fluid;
        public int amount;

        public Layer(Fluid fluid, int amount) {
            this.fluid = fluid;
            this.amount = amount;
        }
    }

    private final NonNullList<ItemStack> queue = NonNullList.withSize(QUEUE_SIZE, ItemStack.EMPTY);
    private final NonNullList<ItemStack> fuel = NonNullList.withSize(1, ItemStack.EMPTY);
    private final List<Layer> layers = new ArrayList<>();

    private int energy;
    private int progress;
    private int recipeTicks;
    private int recipeEuPerTick;
    private int recipeAmount;
    @Nullable
    private Fluid recipeFluid;
    private ItemStack activeItem = ItemStack.EMPTY;
    private int burnTime;
    private int burnTotal;
    private int status = STATUS_IDLE;

    // 结构缓存
    private boolean valid;
    private int x0;
    private int y0;
    private int z0;
    private int n;
    private int h;
    private int capacity;
    private boolean structureDirty = true;
    private int recheckTimer;

    private int pushTimer;
    private int syncTimer;
    private int lastSyncSig = -1;
    private boolean pendingChanged;

    private final Container fuelContainer = new Container() {
        @Override
        public int getContainerSize() {
            return 1;
        }

        @Override
        public boolean isEmpty() {
            return fuel.get(0).isEmpty();
        }

        @Override
        public ItemStack getItem(int slot) {
            return slot == 0 ? fuel.get(0) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            if (slot != 0) return ItemStack.EMPTY;
            return ContainerHelper.removeItem(fuel, slot, amount);
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            if (slot != 0) return ItemStack.EMPTY;
            return ContainerHelper.takeItem(fuel, slot);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (slot == 0) {
                fuel.set(0, stack);
                ArcFurnaceBlockEntity.this.setChanged();
            }
        }

        @Override
        public void setChanged() {
            ArcFurnaceBlockEntity.this.setChanged();
        }

        @Override
        public boolean stillValid(Player player) {
            return Container.stillValidBlockEntity(ArcFurnaceBlockEntity.this, player);
        }

        @Override
        public void clearContent() {
            fuel.set(0, ItemStack.EMPTY);
        }
    };

    public ArcFurnaceBlockEntity(BlockPos pos, BlockState state) {
        super(MineralBlockEntities.ARC_FURNACE.get(), pos, state);
    }

    // ------------------------------------------------------------------
    // tick
    // ------------------------------------------------------------------

    public static void serverTick(Level level, BlockPos pos, BlockState state, ArcFurnaceBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) {
            return;
        }
        be.tickServer(sl);
    }

    /** 服务端每 tick 逻辑（自测也直接调这个）。 */
    public void tickServer(ServerLevel sl) {
        pendingChanged = false;
        try {
            tickInner(sl);
        } finally {
            if (pendingChanged) {
                pendingChanged = false;
                setChanged();
            }
            maybeSync(sl);
        }
    }

    private void markChanged() {
        pendingChanged = true;
    }

    private void tickInner(ServerLevel sl) {
        if (structureDirty || ++recheckTimer >= 10) {
            recheckTimer = 0;
            structureDirty = false;
            revalidate(sl);
        }
        if (!valid) {
            status = STATUS_INVALID;
            return;
        }
        if (MineralConfig.SMELTERY_PAUSE_ON_REDSTONE.get() && sl.hasNeighborSignal(worldPosition)) {
            status = STATUS_PAUSED;
            return;
        }

        // 自动推液（每 autoPushInterval tick，最多 maxPushPerInterval mB 到每个出料口相邻的 FluidHolder）
        pushTimer++;
        if (pushTimer >= Math.max(1, MineralConfig.SMELTERY_AUTO_PUSH_INTERVAL.get())) {
            pushTimer = 0;
            if (pushToAdjacent(sl, Math.max(1, MineralConfig.SMELTERY_MAX_PUSH_PER_INTERVAL.get()))) {
                markChanged();
            }
        }

        // 取队首可熔物开熔
        if (activeItem.isEmpty()) {
            int idx = -1;
            ArcSmeltingRecipe rec = null;
            for (int i = 0; i < QUEUE_SIZE; i++) {
                ItemStack st = queue.get(i);
                if (st.isEmpty()) continue;
                rec = findRecipe(sl, st);
                if (rec != null) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0 || rec == null) {
                status = STATUS_IDLE;
                return;
            }
            if ((long) totalFluid() + recipeFluidAmount(rec) > capacity) {
                status = STATUS_TANK_FULL;
                return;
            }
            ItemStack st = queue.get(idx);
            ItemStack consumed = st.copyWithCount(1);
            st.shrink(1);
            if (st.isEmpty()) {
                queue.set(idx, ItemStack.EMPTY);
            }
            activeItem = consumed;
            recipeFluid = rec.fluid();
            recipeAmount = recipeFluidAmount(rec);
            recipeTicks = Math.max(1, rec.ticks());
            recipeEuPerTick = rec.euPerTick() > 0 ? rec.euPerTick() : MineralConfig.SMELTERY_POWER.get();
            progress = 0;
            markChanged();
        }

        // 容量收缩保护：总量 + 本炉产物 > 容量则暂停熔炼（保留进度/液体）
        if ((long) totalFluid() + recipeAmount > capacity) {
            status = STATUS_TANK_FULL;
            return;
        }

        // 双能源顺序：EU → 燃烧中燃料 → 点燃新燃料 → NO_POWER
        int euNeed = Math.max(0, recipeEuPerTick);
        boolean powered = false;
        if (energy >= euNeed) {
            if (euNeed > 0) {
                energy -= euNeed;
                markChanged();
            }
            powered = true;
        } else if (burnTime > 0) {
            burnTime--;
            markChanged();
            powered = true;
        } else if (!fuel.get(0).isEmpty()) {
            int dur = sl.fuelValues().burnDuration(fuel.get(0));
            if (dur > 0) {
                ItemStack fs = fuel.get(0);
                fs.shrink(1);
                if (fs.isEmpty()) {
                    fuel.set(0, ItemStack.EMPTY);
                }
                burnTotal = dur;
                burnTime = Math.max(0, dur - 1);
                markChanged();
                powered = true;
            }
        }
        if (!powered) {
            status = STATUS_NO_POWER;
            return;
        }

        progress++;
        if (progress >= recipeTicks) {
            if (recipeFluid != null) {
                addLayer(recipeFluid, recipeAmount);
            }
            activeItem = ItemStack.EMPTY;
            recipeFluid = null;
            recipeAmount = 0;
            recipeTicks = 0;
            recipeEuPerTick = 0;
            progress = 0;
            markChanged();
        }
        status = STATUS_WORKING;
    }

    // ------------------------------------------------------------------
    // 配方 / 队列 / 液体
    // ------------------------------------------------------------------

    @Nullable
    public ArcSmeltingRecipe findRecipe(ServerLevel sl, ItemStack stack) {
        if (stack.isEmpty()) return null;
        Optional<RecipeHolder<ArcSmeltingRecipe>> holder = sl.recipeAccess()
                .getRecipeFor(MineralRecipes.ARC_SMELTING.get(), new SingleRecipeInput(stack), sl);
        return holder.map(RecipeHolder::value).orElse(null);
    }

    /** 一份电弧熔炼配方在流体槽内的产出 mB：配方 json 以新单位（1000 mB = 1 锭）编写，直接取 amount。 */
    public static int recipeFluidAmount(ArcSmeltingRecipe rec) {
        return Math.max(1, rec.amount());
    }

    public boolean isSmeltable(ServerLevel sl, ItemStack stack) {
        return findRecipe(sl, stack) != null;
    }

    /**
     * 向 9 格队列塞入可熔物品（从 stack 中直接扣除）。返回实际塞入数量；-1 表示不可熔炼；0 表示队列已满。
     */
    public int insertQueue(ServerLevel sl, ItemStack stack) {
        if (stack.isEmpty()) {
            return -1;
        }
        if (findRecipe(sl, stack) == null) {
            return -1;
        }
        int remaining = stack.getCount();
        int inserted = 0;
        // 先并到同类未满格
        for (int i = 0; i < QUEUE_SIZE && remaining > 0; i++) {
            ItemStack q = queue.get(i);
            if (!q.isEmpty() && ItemStack.isSameItemSameComponents(q, stack) && q.getCount() < q.getMaxStackSize()) {
                int room = Math.min(q.getMaxStackSize(), 64) - q.getCount();
                int move = Math.min(room, remaining);
                if (move > 0) {
                    q.grow(move);
                    remaining -= move;
                    inserted += move;
                }
            }
        }
        // 再放空格
        for (int i = 0; i < QUEUE_SIZE && remaining > 0; i++) {
            if (queue.get(i).isEmpty()) {
                int move = Math.min(64, remaining);
                queue.set(i, stack.copyWithCount(move));
                remaining -= move;
                inserted += move;
            }
        }
        if (inserted > 0) {
            stack.shrink(inserted);
            markChanged();
        }
        return inserted;
    }

    public int countQueue() {
        int c = 0;
        for (ItemStack s : queue) {
            if (!s.isEmpty()) c++;
        }
        return c;
    }

    public int totalFluid() {
        int t = 0;
        for (Layer l : layers) t += l.amount;
        return t;
    }

    /** 加入金属液：已有同种层则加进去，否则追加到末尾（最顶）。 */
    public void addLayer(Fluid fluid, int amount) {
        if (fluid == null || amount <= 0) return;
        for (Layer l : layers) {
            if (l.fluid.isSame(fluid)) {
                l.amount += amount;
                markChanged();
                return;
            }
        }
        layers.add(new Layer(fluid, amount));
        markChanged();
    }

    /** 从底层（下标 0）抽液。 */
    public FluidStack drainBottom(int maxAmount, boolean simulate) {
        if (maxAmount <= 0 || layers.isEmpty()) return FluidStack.EMPTY;
        Layer bottom = layers.get(0);
        int amt = Math.min(maxAmount, bottom.amount);
        if (amt <= 0) return FluidStack.EMPTY;
        FluidStack out = new FluidStack(bottom.fluid, amt);
        if (!simulate) {
            bottom.amount -= amt;
            if (bottom.amount <= 0) {
                layers.remove(0);
            }
            markChanged();
            if (level != null && !level.isClientSide()) {
                setChanged();
            }
        }
        return out;
    }

    public FluidStack getBottomFluid() {
        if (layers.isEmpty()) return FluidStack.EMPTY;
        Layer l = layers.get(0);
        return new FluidStack(l.fluid, l.amount);
    }

    public int getLayerCount() {
        return layers.size();
    }

    public int layerFluidId(int i) {
        if (i < 0 || i >= layers.size()) return -1;
        return BuiltInRegistries.FLUID.getId(layers.get(i).fluid);
    }

    public int layerAmount(int i) {
        if (i < 0 || i >= layers.size()) return 0;
        return layers.get(i).amount;
    }

    @Nullable
    public Fluid getLayerFluid(int i) {
        if (i < 0 || i >= layers.size()) return null;
        return layers.get(i).fluid;
    }

    /** 该方块位置是否在当前有效结构的炉壁环上。 */
    public boolean containsRingPos(BlockPos p) {
        if (!valid || n <= 0 || h <= 0) return false;
        int dx = p.getX() - x0;
        int dz = p.getZ() - z0;
        int dy = p.getY() - y0;
        if (dx < 0 || dx >= n || dz < 0 || dz >= n) return false;
        if (dy < 1 || dy > h) return false;
        return dx == 0 || dx == n - 1 || dz == 0 || dz == n - 1;
    }

    public boolean containsInteriorPos(BlockPos p) {
        if (!valid || n <= 0 || h <= 0) return false;
        int dx = p.getX() - x0;
        int dz = p.getZ() - z0;
        int dy = p.getY() - y0;
        return dx >= 1 && dx <= n - 2 && dz >= 1 && dz <= n - 2 && dy >= 1 && dy <= h;
    }

    // ------------------------------------------------------------------
    // 结构校验
    // ------------------------------------------------------------------

    public static boolean isBase(BlockState s) {
        return s.getBlock() == MineralBlocks.ARC_FURNACE_BASE.get();
    }

    public static boolean isRingBlock(BlockState s) {
        Block b = s.getBlock();
        return b == MineralBlocks.ARC_FURNACE_WALL.get() || b == MineralBlocks.ARC_FURNACE_ARC.get()
                || b == MineralBlocks.ARC_FURNACE_INPUT.get() || b == MineralBlocks.ARC_FURNACE_OUTPUT.get()
                || b == MineralBlocks.ARC_FURNACE_POWER.get();
    }

    public static boolean isArcBlock(BlockState s) {
        return s.getBlock() == MineralBlocks.ARC_FURNACE_ARC.get();
    }

    public static void notifyNearby(Level level, BlockPos changed) {
        if (!(level instanceof ServerLevel sl)) return;
        int maxH = Math.max(1, MineralConfig.SMELTERY_MAX_WALL_HEIGHT.get());
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                for (int dy = -(maxH + 1); dy <= (maxH + 1); dy++) {
                    BlockPos p = changed.offset(dx, dy, dz);
                    if (isArcBlock(sl.getBlockState(p))) {
                        if (sl.getBlockEntity(p) instanceof ArcFurnaceBlockEntity core) {
                            core.structureDirty = true;
                        }
                    }
                }
            }
        }
    }

    /** 立即重算结构（右键/端口解析/自测时用）。 */
    public boolean refreshStructure(ServerLevel sl) {
        structureDirty = false;
        recheckTimer = 0;
        revalidate(sl);
        return valid;
    }

    private void revalidate(ServerLevel sl) {
        boolean oldValid = valid;
        int ox0 = x0, oy0 = y0, oz0 = z0, on = n, oh = h, ocap = capacity;
        boolean ok = computeStructure(sl);
        if (ok) {
            capacity = (n - 2) * (n - 2) * h * MineralConfig.SMELTERY_FLUID_PER_BLOCK.get();
        } else {
            capacity = 0;
        }
        if (oldValid != valid || ox0 != x0 || oy0 != y0 || oz0 != z0 || on != n || oh != h || ocap != capacity) {
            markChanged();
        }
    }

    private boolean computeStructure(ServerLevel sl) {
        BlockPos core = worldPosition;
        if (!isArcBlock(sl.getBlockState(core))) return false;
        int cx = core.getX(), cy = core.getY(), cz = core.getZ();
        int maxH = Math.max(1, MineralConfig.SMELTERY_MAX_WALL_HEIGHT.get());
        // 从主控沿本列向下跳过环方块，脚下须为底座
        int yy = cy - 1;
        int guard = 0;
        while (guard++ <= maxH + 2 && isRingBlock(sl.getBlockState(new BlockPos(cx, yy, cz)))) {
            yy--;
        }
        if (!isBase(sl.getBlockState(new BlockPos(cx, yy, cz)))) return false;
        int baseY = yy;
        // 候选 n：5×5 优先
        int[] sizes = {5, 3};
        for (int nn : sizes) {
            for (int dx = 0; dx < nn; dx++) {
                for (int dz = 0; dz < nn; dz++) {
                    if (dx != 0 && dx != nn - 1 && dz != 0 && dz != nn - 1) continue;
                    int tx0 = cx - dx;
                    int tz0 = cz - dz;
                    if (validateCandidate(sl, tx0, baseY, tz0, nn, core)) {
                        x0 = tx0;
                        y0 = baseY;
                        z0 = tz0;
                        n = nn;
                        valid = true;
                        return true;
                    }
                }
            }
        }
        valid = false;
        return false;
    }

    private boolean validateCandidate(ServerLevel sl, int tx0, int baseY, int tz0, int nn, BlockPos core) {
        int maxH = Math.max(1, MineralConfig.SMELTERY_MAX_WALL_HEIGHT.get());
        int cy = core.getY();
        // 底座满铺
        for (int i = 0; i < nn; i++) {
            for (int j = 0; j < nn; j++) {
                if (!isBase(sl.getBlockState(new BlockPos(tx0 + i, baseY, tz0 + j)))) return false;
            }
        }
        // 从底座向上数连续完整环层，得 h
        int hh = 0;
        for (int layer = 1; layer <= maxH; layer++) {
            boolean complete = true;
            for (int i = 0; i < nn && complete; i++) {
                for (int j = 0; j < nn; j++) {
                    if (i != 0 && i != nn - 1 && j != 0 && j != nn - 1) continue;
                    if (!isRingBlock(sl.getBlockState(new BlockPos(tx0 + i, baseY + layer, tz0 + j)))) {
                        complete = false;
                        break;
                    }
                }
            }
            if (!complete) break;
            hh = layer;
        }
        if (hh < 1 || hh > maxH) return false;
        // 主控必须在环最顶层
        if (cy != baseY + hh) return false;
        // 内腔全空气
        for (int layer = 1; layer <= hh; layer++) {
            for (int i = 1; i <= nn - 2; i++) {
                for (int j = 1; j <= nn - 2; j++) {
                    if (!sl.getBlockState(new BlockPos(tx0 + i, baseY + layer, tz0 + j)).isAir()) return false;
                }
            }
        }
        // 全环 arc 恰 1 个且在顶层（即主控自身）
        int arcs = 0;
        for (int layer = 1; layer <= hh; layer++) {
            for (int i = 0; i < nn; i++) {
                for (int j = 0; j < nn; j++) {
                    if (i != 0 && i != nn - 1 && j != 0 && j != nn - 1) continue;
                    BlockPos p = new BlockPos(tx0 + i, baseY + layer, tz0 + j);
                    if (isArcBlock(sl.getBlockState(p))) {
                        arcs++;
                        if (layer != hh || !p.equals(core)) return false;
                    }
                }
            }
        }
        if (arcs == 1) {
            h = hh;
        }
        return arcs == 1;
    }

    // ------------------------------------------------------------------
    // 自动推液
    // ------------------------------------------------------------------

    private boolean pushToAdjacent(ServerLevel sl, int maxPush) {
        if (layers.isEmpty()) return false;
        int budget = maxPush;
        boolean pushedAny = false;
        for (int layer = 1; layer <= h && budget > 0; layer++) {
            for (int i = 0; i < n && budget > 0; i++) {
                for (int j = 0; j < n && budget > 0; j++) {
                    if (i != 0 && i != n - 1 && j != 0 && j != n - 1) continue;
                    BlockPos portPos = new BlockPos(x0 + i, y0 + layer, z0 + j);
                    if (sl.getBlockState(portPos).getBlock() != MineralBlocks.ARC_FURNACE_OUTPUT.get()) continue;
                    for (Direction d : Direction.values()) {
                        if (budget <= 0) break;
                        BlockPos np = portPos.relative(d);
                        // 跳过结构自身（底座/环/内腔）
                        if (np.getX() >= x0 && np.getX() < x0 + n && np.getZ() >= z0 && np.getZ() < z0 + n
                                && np.getY() >= y0 && np.getY() <= y0 + h) {
                            continue;
                        }
                        BlockEntity nbe = sl.getBlockEntity(np);
                        if (!(nbe instanceof FluidHolder holder) || nbe instanceof ArcFurnacePartBlockEntity) continue;
                        if (layers.isEmpty()) break;
                        FluidStack bottom = getBottomFluid();
                        if (bottom.isEmpty()) break;
                        int limit = Math.min(budget, bottom.getAmount());
                        FluidStack offer = bottom.copyWithAmount(limit);
                        for (int tank = 0; tank < holder.getTankCount() && budget > 0; tank++) {
                            if (!holder.canFill(tank, offer)) continue;
                            int accepted = holder.fill(tank, offer, true);
                            if (accepted <= 0) break;
                            accepted = Math.min(accepted, limit);
                            int filled = holder.fill(tank, offer.copyWithAmount(accepted), false);
                            if (filled <= 0) break;
                            drainBottom(filled, false);
                            budget -= filled;
                            pushedAny = true;
                            if (layers.isEmpty()) break;
                            bottom = getBottomFluid();
                            if (bottom.isEmpty()) break;
                            limit = Math.min(budget, bottom.getAmount());
                            offer = bottom.copyWithAmount(limit);
                        }
                    }
                }
            }
        }
        if (pushedAny) {
            setChanged();
        }
        return pushedAny;
    }

    /** 三方块（端口）找主控用：返回能正确包含 partPos 的有效主控。 */
    @Nullable
    public ArcFurnaceBlockEntity refreshAndCheckForPart(ServerLevel sl, BlockPos partPos) {
        if (!refreshStructure(sl)) return null;
        return containsRingPos(partPos) ? this : null;
    }

    // ------------------------------------------------------------------
    // 掉落
    // ------------------------------------------------------------------

    /** 拆主控时掉队列 + 燃料槽 + 正在熔炼的原料 + 各层金属液（每满 10000 mB 掉对应桶，余数丢）。 */
    public void dropContents(ServerLevel sl, BlockPos pos) {
        for (ItemStack s : queue) {
            if (!s.isEmpty()) Block.popResource(sl, pos, s.copy());
        }
        for (ItemStack s : fuel) {
            if (!s.isEmpty()) Block.popResource(sl, pos, s.copy());
        }
        if (!activeItem.isEmpty()) {
            Block.popResource(sl, pos, activeItem.copy());
        }
        for (Layer l : layers) {
            int buckets = l.amount / 10000;
            for (int i = 0; i < buckets; i++) {
                ItemStack bucket = bucketFor(l.fluid);
                if (!bucket.isEmpty()) {
                    Block.popResource(sl, pos, bucket);
                }
            }
        }
        queue.clear();
        fuel.clear();
        layers.clear();
        activeItem = ItemStack.EMPTY;
        recipeFluid = null;
        progress = 0;
        recipeTicks = 0;
        energy = 0;
        burnTime = 0;
        burnTotal = 0;
        if (!sl.isClientSide()) setChanged();
    }

    public static ItemStack bucketFor(Fluid fluid) {
        if (fluid == null) return ItemStack.EMPTY;
        if (fluid.isSame(MineralFluids.MOLTEN_IRON.get())) return new ItemStack(MineralFluids.MOLTEN_IRON_BUCKET.get());
        if (fluid.isSame(MineralFluids.MOLTEN_COPPER.get())) return new ItemStack(MineralFluids.MOLTEN_COPPER_BUCKET.get());
        if (fluid.isSame(MineralFluids.MOLTEN_GOLD.get())) return new ItemStack(MineralFluids.MOLTEN_GOLD_BUCKET.get());
        return ItemStack.EMPTY;
    }

    // ------------------------------------------------------------------
    // EnergyEndpoint
    // ------------------------------------------------------------------

    @Override
    public long getEnergyStored() {
        return energy;
    }

    @Override
    public long getMaxEnergyStored() {
        return MineralConfig.SMELTERY_BUFFER.get();
    }

    @Override
    public long getPullRequest() {
        int cap = MineralConfig.SMELTERY_BUFFER.get();
        return Math.max(0, Math.min(MineralConfig.SMELTERY_POWER.get(), cap - energy));
    }

    @Override
    public long acceptEnergy(long amount) {
        if (amount <= 0) return 0;
        int cap = MineralConfig.SMELTERY_BUFFER.get();
        int room = cap - energy;
        if (room <= 0) return 0;
        int acc = (int) Math.min(room, amount);
        energy += acc;
        markChanged();
        return acc;
    }

    // ------------------------------------------------------------------
    // FluidHolder（tank0 = 最底层金属液）
    // ------------------------------------------------------------------

    @Override
    public int getTankCount() {
        return 1;
    }

    @Override
    public FluidStack getFluid(int tank) {
        if (tank != 0) return FluidStack.EMPTY;
        return getBottomFluid();
    }

    @Override
    public int getCapacity(int tank) {
        return tank == 0 ? capacity : 0;
    }

    @Override
    public boolean canFill(int tank, FluidStack resource) {
        return false;
    }

    @Override
    public boolean canDrain(int tank) {
        return tank == 0 && !layers.isEmpty();
    }

    @Override
    public int fill(int tank, FluidStack resource, boolean simulate) {
        return 0;
    }

    @Override
    public FluidStack drain(int tank, int maxAmount, boolean simulate) {
        if (tank != 0) return FluidStack.EMPTY;
        FluidStack out = drainBottom(maxAmount, simulate);
        if (!simulate && !out.isEmpty()) {
            setChanged();
        }
        return out;
    }

    // ------------------------------------------------------------------
    // ContainerData
    // ------------------------------------------------------------------

    @Override
    public int get(int index) {
        return switch (index) {
            case DATA_PROGRESS -> progress;
            case DATA_RECIPE_TICKS -> recipeTicks;
            case DATA_ENERGY -> energy;
            case DATA_ENERGY_CAP -> MineralConfig.SMELTERY_BUFFER.get();
            case DATA_FLUID_TOTAL -> totalFluid();
            case DATA_FLUID_CAP -> capacity;
            case DATA_LAYER_COUNT -> layers.size();
            case DATA_LAYER0_FLUID -> layerFluidId(0);
            case DATA_LAYER0_AMOUNT -> layerAmount(0);
            case DATA_LAYER1_FLUID -> layerFluidId(1);
            case DATA_LAYER1_AMOUNT -> layerAmount(1);
            case DATA_LAYER2_FLUID -> layerFluidId(2);
            case DATA_LAYER2_AMOUNT -> layerAmount(2);
            case DATA_BURN_TIME -> burnTime;
            case DATA_BURN_TOTAL -> burnTotal;
            case DATA_STATUS -> status;
            case DATA_QUEUE_COUNT -> countQueue();
            default -> 0;
        };
    }

    @Override
    public void set(int index, int value) {
        // 服务端以 BE 字段为准；客户端用 SimpleContainerData 接收同步值。
    }

    @Override
    public int getCount() {
        return DATA_COUNT;
    }

    // ------------------------------------------------------------------
    // MenuProvider
    // ------------------------------------------------------------------

    @Override
    public Component getDisplayName() {
        return Component.translatable("mineralindustry.container.arc_furnace");
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new ArcFurnaceMenu(id, inv, this);
    }

    // ------------------------------------------------------------------
    // 同步 / 存档
    // ------------------------------------------------------------------

    private int syncSignature() {
        int sig = 1;
        sig = 31 * sig + (valid ? 1 : 0);
        sig = 31 * sig + status;
        sig = 31 * sig + x0;
        sig = 31 * sig + y0;
        sig = 31 * sig + z0;
        sig = 31 * sig + n;
        sig = 31 * sig + h;
        sig = 31 * sig + capacity;
        sig = 31 * sig + totalFluid();
        sig = 31 * sig + layers.size();
        for (Layer l : layers) {
            sig = 31 * sig + BuiltInRegistries.FLUID.getId(l.fluid);
            sig = 31 * sig + l.amount;
        }
        return sig;
    }

    private void maybeSync(ServerLevel sl) {
        if (syncTimer > 0) {
            syncTimer--;
        }
        int sig = syncSignature();
        if (sig != lastSyncSig && syncTimer <= 0) {
            lastSyncSig = sig;
            syncTimer = 5;
            sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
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
        ContainerHelper.saveAllItems(output.child("Queue"), queue);
        ContainerHelper.saveAllItems(output.child("Fuel"), fuel);
        output.putInt("Energy", energy);
        output.putInt("Progress", progress);
        output.putInt("RecipeTicks", recipeTicks);
        output.putInt("RecipeAmount", recipeAmount);
        output.putInt("RecipeEu", recipeEuPerTick);
        if (recipeFluid != null) {
            output.putInt("RecipeFluid", BuiltInRegistries.FLUID.getId(recipeFluid));
        }
        output.store("ActiveItem", ItemStack.OPTIONAL_CODEC, activeItem);
        output.putInt("BurnTime", burnTime);
        output.putInt("BurnTotal", burnTotal);
        output.putBoolean("Valid", valid);
        output.putInt("X0", x0);
        output.putInt("Y0", y0);
        output.putInt("Z0", z0);
        output.putInt("N", n);
        output.putInt("H", h);
        output.putInt("Capacity", capacity);
        output.putInt("Status", status);
        int[] ids = new int[layers.size()];
        int[] amts = new int[layers.size()];
        for (int i = 0; i < layers.size(); i++) {
            ids[i] = BuiltInRegistries.FLUID.getId(layers.get(i).fluid);
            amts[i] = layers.get(i).amount;
        }
        output.putIntArray("LayerFluids", ids);
        output.putIntArray("LayerAmounts", amts);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        ContainerHelper.loadAllItems(input.childOrEmpty("Queue"), queue);
        ContainerHelper.loadAllItems(input.childOrEmpty("Fuel"), fuel);
        energy = input.getIntOr("Energy", 0);
        progress = input.getIntOr("Progress", 0);
        recipeTicks = input.getIntOr("RecipeTicks", 0);
        recipeAmount = input.getIntOr("RecipeAmount", 0);
        recipeEuPerTick = input.getIntOr("RecipeEu", 0);
        int rf = input.getIntOr("RecipeFluid", -1);
        recipeFluid = rf >= 0 ? BuiltInRegistries.FLUID.byId(rf) : null;
        activeItem = input.read("ActiveItem", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY);
        burnTime = input.getIntOr("BurnTime", 0);
        burnTotal = input.getIntOr("BurnTotal", 0);
        valid = input.getBooleanOr("Valid", false);
        x0 = input.getIntOr("X0", 0);
        y0 = input.getIntOr("Y0", 0);
        z0 = input.getIntOr("Z0", 0);
        n = input.getIntOr("N", 0);
        h = input.getIntOr("H", 0);
        capacity = input.getIntOr("Capacity", 0);
        status = input.getIntOr("Status", STATUS_IDLE);
        int[] ids = input.getIntArray("LayerFluids").orElse(new int[0]);
        int[] amts = input.getIntArray("LayerAmounts").orElse(new int[0]);
        layers.clear();
        int len = Math.min(ids.length, amts.length);
        for (int i = 0; i < len; i++) {
            Fluid f = BuiltInRegistries.FLUID.byId(ids[i]);
            if (f != null && amts[i] > 0) {
                layers.add(new Layer(f, amts[i]));
            }
        }
    }

    // ------------------------------------------------------------------
    // 公共访问器（菜单 / 渲染 / 自测）
    // ------------------------------------------------------------------

    public boolean isStructureValid() {
        return valid;
    }

    public int getX0() {
        return x0;
    }

    public int getY0() {
        return y0;
    }

    public int getZ0() {
        return z0;
    }

    public int getN() {
        return n;
    }

    public int getH() {
        return h;
    }

    public int getCapacityValue() {
        return capacity;
    }

    public int getStatus() {
        return status;
    }

    public int getEnergy() {
        return energy;
    }

    public int getProgress() {
        return progress;
    }

    public int getRecipeTicks() {
        return recipeTicks;
    }

    public int getBurnTime() {
        return burnTime;
    }

    public int getBurnTotal() {
        return burnTotal;
    }

    public ItemStack getActiveItem() {
        return activeItem;
    }

    public Container getFuelContainer() {
        return fuelContainer;
    }

    public ItemStack getFuelStack() {
        return fuel.get(0);
    }

    public ItemStack getQueueStack(int i) {
        return i >= 0 && i < QUEUE_SIZE ? queue.get(i) : ItemStack.EMPTY;
    }

    public List<Layer> getLayers() {
        return layers;
    }

    /** 自测/调试用：直接设置能量。 */
    public void setEnergyForTest(int eu) {
        energy = Math.max(0, Math.min(MineralConfig.SMELTERY_BUFFER.get(), eu));
        markChanged();
    }

    /** 供自测/端口逻辑使用：底物为满 10000 mB 的对应金属液桶。 */
    public static boolean isBucketFor(Fluid fluid, ItemStack stack) {
        if (fluid == null || stack.isEmpty()) return false;
        return stack.is(bucketFor(fluid).getItem());
    }

    public static boolean isEmptyBucket(ItemStack stack) {
        return !stack.isEmpty() && stack.is(Items.BUCKET);
    }
}
