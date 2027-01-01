package com.toolkit.mineralindustry.block;

import java.util.Objects;

import com.toolkit.industry.energy.EnergyEndpoint;
import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralBlocks;
import com.toolkit.mineralindustry.MineralConfig;
import com.toolkit.mineralindustry.MineralFluids;
import com.toolkit.mineralindustry.menu.PressPowerMenu;
import com.toolkit.mineralindustry.recipe.PressingRecipe;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 冲压机主控（press_power，2×2×2 结构中的主方块）。
 *
 * <p>职责：结构校验（缓存导流槽/水槽/模板槽坐标，10 tick 周期自查 + 邻块变化即失效）、
 * 配方匹配（{@link PressingRecipe}，按“模具物品 + 导流槽里的金属种类”动态筛 3 金属 × 5 模具 = 15 条）、
 * 从导流槽/水槽扣液、EU 缓冲（{@link EnergyEndpoint}）、红石暂停、进度/状态、1 格输出槽（64）与产物输出、
 * 比较器信号、GUI {@link ContainerData}。</p>
 */
public class PressPowerBlockEntity extends BlockEntity implements EnergyEndpoint, Container, MenuProvider, ContainerData {
    public static final int SIZE = 1;
    public static final int SLOT_OUTPUT = 0;

    /** 结构自查间隔（tick）。 */
    public static final int STRUCTURE_CHECK_INTERVAL = 10;

    // ---- 状态（与 Screen 对应 mineralindustry.message.<key>） ----
    public static final int STATUS_IDLE = 0;
    public static final int STATUS_RUNNING = 1;
    public static final int STATUS_NO_MOLD = 2;
    public static final int STATUS_NO_METAL = 3;
    public static final int STATUS_NO_WATER = 4;
    public static final int STATUS_NO_POWER = 5;
    public static final int STATUS_OUTPUT_FULL = 6;
    public static final int STATUS_PAUSED = 7;
    public static final int STATUS_INVALID = 8;

    // ---- ContainerData 槽位 ----
    public static final int DATA_STATUS = 0;
    public static final int DATA_PROGRESS = 1;
    public static final int DATA_MAX_PROGRESS = 2;
    public static final int DATA_ENERGY = 3;
    public static final int DATA_BUFFER = 4;
    public static final int DATA_MOLTEN = 5;
    public static final int DATA_MOLTEN_CAP = 6;
    public static final int DATA_MOLTEN_KIND = 7; // 0 无 / 1 铁 / 2 铜 / 3 金
    public static final int DATA_WATER = 8;
    public static final int DATA_WATER_CAP = 9;
    public static final int DATA_VALID = 10;
    public static final int DATA_COUNT = 11;

    private final NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);

    /** EU 缓冲（0..PRESS_BUFFER）。 */
    public long energy;
    /** 当前配方进度（已消耗的 EU 工作 tick 数，0..ticks）。 */
    public int progress;
    /** 最近一次 tick 的状态码。 */
    public int status = STATUS_INVALID;

    // ---- 结构缓存（仅服务端） ----
    private boolean structureValid;
    private boolean structureDirty = true;
    private long lastStructureCheck = -1000L;
    private BlockPos launderPos;
    private BlockPos waterPos;
    private BlockPos moldPos;

    /** 红石暂停（最近一次刷新）。 */
    private boolean paused;

    // ---- 当前配方 ----
    private PressingRecipe activeRecipe;
    private ResourceKey<Recipe<?>> activeRecipeKey;

    public PressPowerBlockEntity(BlockPos pos, BlockState state) {
        super(MineralBlockEntities.PRESS_POWER.get(), pos, state);
    }

    // ============================================================ Tick

    public static void serverTick(Level level, BlockPos pos, BlockState state, PressPowerBlockEntity be) {
        if (level instanceof ServerLevel serverLevel) {
            be.tick(serverLevel);
        }
    }

    public void tick(ServerLevel level) {
        ensureStructure(level);
        this.paused = MineralConfig.PRESS_PAUSE_ON_REDSTONE.get() && level.hasNeighborSignal(worldPosition);

        if (!structureValid) {
            setStatus(STATUS_INVALID);
            return;
        }
        if (paused) {
            setStatus(STATUS_PAUSED);
            return;
        }

        // 读档后惰性恢复当前配方
        if (activeRecipe == null && activeRecipeKey != null) {
            resolveActiveRecipe(level);
        }

        if (activeRecipe != null) {
            work(level);
            return;
        }
        tryStart(level);
    }

    /** 正在加工：每 tick 扣 euPerTick、progress++；满 ticks 后尝试产出。 */
    private void work(ServerLevel level) {
        PressingRecipe recipe = activeRecipe;
        int total = Math.max(1, recipe.ticks());
        if (progress >= total) {
            // 进度已满但上次因输出满没产出：不扣电不涨进度，等输出有位置
            if (tryFinish(recipe)) {
                setStatus(STATUS_RUNNING);
            } else {
                setStatus(STATUS_OUTPUT_FULL);
            }
            return;
        }
        int eu = Math.max(0, recipe.euPerTick());
        if (energy < eu) {
            setStatus(STATUS_NO_POWER);
            return;
        }
        energy -= eu;
        progress++;
        if (progress >= total) {
            if (!tryFinish(recipe)) {
                setStatus(STATUS_OUTPUT_FULL);
                setChanged();
                return;
            }
        }
        setStatus(STATUS_RUNNING);
        setChanged();
        spawnSteam(level);
    }

    private boolean tryFinish(PressingRecipe recipe) {
        ItemStack result = recipe.result();
        if (!canAcceptOutput(result)) {
            return false;
        }
        addOutput(result);
        activeRecipe = null;
        activeRecipeKey = null;
        progress = 0;
        setChanged();
        return true;
    }

    /** 待机：检查模具 → 金属液 → 配方 → 用量 → 水 → 输出空间，全满足则扣液并开始（当 tick 不计电）。 */
    private void tryStart(ServerLevel level) {
        PressMoldBlockEntity mold = mold(level);
        ItemStack moldStack = mold == null ? ItemStack.EMPTY : mold.getItem(PressMoldBlockEntity.SLOT_MOLD);
        if (!PressMoldBlockEntity.isMoldItem(moldStack)) {
            setStatus(STATUS_NO_MOLD);
            return;
        }
        PressLaunderBlockEntity launder = launder(level);
        FluidStack molten = launder == null ? FluidStack.EMPTY : launder.getFluid(PressLaunderBlockEntity.TANK);
        if (molten.isEmpty()) {
            setStatus(STATUS_NO_METAL);
            return;
        }
        RecipeHolder<?> holder = findRecipe(level, moldStack, molten.getFluid());
        if (holder == null || !(holder.value() instanceof PressingRecipe recipe)) {
            setStatus(STATUS_IDLE);
            return;
        }
        if (molten.getAmount() < recipe.metal()) {
            setStatus(STATUS_NO_METAL);
            return;
        }
        PressWaterBlockEntity water = water(level);
        FluidStack waterFluid = water == null ? FluidStack.EMPTY : water.getFluid(PressWaterBlockEntity.TANK);
        if (waterFluid.isEmpty() || waterFluid.getAmount() < recipe.water()) {
            setStatus(STATUS_NO_WATER);
            return;
        }
        if (!canAcceptOutput(recipe.result())) {
            setStatus(STATUS_OUTPUT_FULL);
            return;
        }
        // 扣导流槽 metal mB、扣水槽 water mB（模具不扣）
        if (launder.consumeMolten(recipe.metal()) != recipe.metal()) {
            setStatus(STATUS_NO_METAL);
            return;
        }
        if (water.consumeWater(recipe.water()) != recipe.water()) {
            setStatus(STATUS_NO_WATER);
            return;
        }
        activeRecipe = recipe;
        activeRecipeKey = holder.id();
        progress = 0;
        setStatus(STATUS_RUNNING);
        setChanged();
    }

    private void resolveActiveRecipe(ServerLevel level) {
        if (activeRecipeKey == null) {
            return;
        }
        RecipeHolder<?> holder = level.recipeAccess().byKey(activeRecipeKey).orElse(null);
        if (holder != null && holder.value() instanceof PressingRecipe recipe) {
            activeRecipe = recipe;
        } else {
            activeRecipe = null;
            activeRecipeKey = null;
            progress = 0;
        }
    }

    /** 按“模具物品 + 金属液种类”在 pressing 配方里找匹配（15 条量级，线性扫描足够）。 */
    private static RecipeHolder<?> findRecipe(ServerLevel level, ItemStack moldStack, Fluid fluid) {
        RecipeManager manager = level.recipeAccess();
        for (RecipeHolder<?> holder : manager.getRecipes()) {
            if (holder.value() instanceof PressingRecipe recipe
                    && recipe.mold() == moldStack.getItem()
                    && recipe.fluid() == fluid) {
                return holder;
            }
        }
        return null;
    }

    private void spawnSteam(ServerLevel level) {
        if (!MineralConfig.PRESS_STEAM_PARTICLES.get()) {
            return;
        }
        if ((level.getGameTime() & 1L) != 0L) {
            return;
        }
        // 结构顶面（主控正上方那一列的顶部）中心
        double x = worldPosition.getX() + 0.5;
        double y = worldPosition.getY() + 2.05;
        double z = worldPosition.getZ() + 0.5;
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, y, z, 2, 0.12, 0.08, 0.12, 0.01);
    }

    private void setStatus(int newStatus) {
        if (status != newStatus) {
            status = newStatus;
            setChanged();
        }
    }

    // ============================================================ 结构校验

    /** 邻近方块变化时由各方块调用：找到 ±1 范围内的主控并标脏。 */
    public static void invalidateAround(Level level, BlockPos pos) {
        if (level == null || level.isClientSide()) {
            return;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos p = pos.offset(dx, dy, dz);
                    if (level.getBlockEntity(p) instanceof PressPowerBlockEntity be) {
                        be.markStructureDirty();
                    }
                }
            }
        }
    }

    public void markStructureDirty() {
        this.structureDirty = true;
        this.lastStructureCheck = -1000L;
    }

    public boolean isStructureDirty() {
        return structureDirty;
    }

    public boolean isStructureValid() {
        return structureValid;
    }

    /** 服务端：至多每 {@link #STRUCTURE_CHECK_INTERVAL} tick 自查一次；dirty 时立刻重查。 */
    public void ensureStructure(ServerLevel level) {
        long now = level.getGameTime();
        if (!structureDirty && now - lastStructureCheck < STRUCTURE_CHECK_INTERVAL) {
            return;
        }
        lastStructureCheck = now;
        structureDirty = false;

        Block pressPower = MineralBlocks.PRESS_POWER.get();
        Block pressLaunder = MineralBlocks.PRESS_LAUNDER.get();
        Block pressWater = MineralBlocks.PRESS_WATER.get();
        Block pressMold = MineralBlocks.PRESS_MOLD.get();
        Block pressCasing = MineralBlocks.PRESS_CASING.get();

        // 主控可位于 2×2×2 的任意角：尝试 8 个包含它的候选框（框原点 = worldPosition + (ax,ay,az)，ax/ay/az ∈ {0,-1}）
        for (int ax = 0; ax >= -1; ax--) {
            for (int ay = 0; ay >= -1; ay--) {
                for (int az = 0; az >= -1; az--) {
                    BlockPos origin = worldPosition.offset(ax, ay, az);
                    if (tryBox(level, origin, pressPower, pressLaunder, pressWater, pressMold, pressCasing)) {
                        return;
                    }
                }
            }
        }
        applyStructure(false, null, null, null);
    }

    /**
     * 校验一个候选 2×2×2 框：8 格必须全是 press_* 五类且数量 1/1/1/1/4；合格则缓存三个部件位置并返回 true。
     * 出现异物 / 空气 / 未加载区块 → 该候选框不合格。
     */
    private boolean tryBox(ServerLevel level, BlockPos origin, Block pressPower, Block pressLaunder, Block pressWater,
            Block pressMold, Block pressCasing) {
        int power = 0;
        int launder = 0;
        int water = 0;
        int mold = 0;
        int casing = 0;
        BlockPos foundLaunder = null;
        BlockPos foundWater = null;
        BlockPos foundMold = null;
        for (int dx = 0; dx < 2; dx++) {
            for (int dy = 0; dy < 2; dy++) {
                for (int dz = 0; dz < 2; dz++) {
                    BlockPos p = origin.offset(dx, dy, dz);
                    if (!level.isLoaded(p)) {
                        return false;
                    }
                    Block b = level.getBlockState(p).getBlock();
                    if (b == pressPower) {
                        power++;
                    } else if (b == pressLaunder) {
                        launder++;
                        foundLaunder = p;
                    } else if (b == pressWater) {
                        water++;
                        foundWater = p;
                    } else if (b == pressMold) {
                        mold++;
                        foundMold = p;
                    } else if (b == pressCasing) {
                        casing++;
                    } else {
                        return false;
                    }
                }
            }
        }
        if (power == 1 && launder == 1 && water == 1 && mold == 1 && casing == 4
                && foundLaunder != null && foundWater != null && foundMold != null) {
            applyStructure(true, foundLaunder.immutable(), foundWater.immutable(), foundMold.immutable());
            return true;
        }
        return false;
    }

    private void applyStructure(boolean valid, BlockPos launder, BlockPos water, BlockPos mold) {
        boolean changed = this.structureValid != valid
                || !Objects.equals(this.launderPos, launder)
                || !Objects.equals(this.waterPos, water)
                || !Objects.equals(this.moldPos, mold);
        this.structureValid = valid;
        this.launderPos = launder;
        this.waterPos = water;
        this.moldPos = mold;
        if (changed) {
            setChanged();
        }
    }

    private PressLaunderBlockEntity launder(ServerLevel level) {
        return launderPos != null && level.getBlockEntity(launderPos) instanceof PressLaunderBlockEntity be ? be : null;
    }

    private PressWaterBlockEntity water(ServerLevel level) {
        return waterPos != null && level.getBlockEntity(waterPos) instanceof PressWaterBlockEntity be ? be : null;
    }

    private PressMoldBlockEntity mold(ServerLevel level) {
        return moldPos != null && level.getBlockEntity(moldPos) instanceof PressMoldBlockEntity be ? be : null;
    }

    // ============================================================ 外部只读访问

    /** 模板槽里的模具（供 GUI 只读显示）；结构无效时返回空。 */
    public ItemStack getMoldStack() {
        if (level instanceof ServerLevel sl) {
            ensureStructure(sl);
            PressMoldBlockEntity m = mold(sl);
            if (m != null) {
                return m.getItem(PressMoldBlockEntity.SLOT_MOLD);
            }
        }
        return ItemStack.EMPTY;
    }

    public boolean hasActiveRecipe() {
        return activeRecipe != null;
    }

    /** 当前配方的总 tick；无配方时 0。 */
    public int activeTicks() {
        return activeRecipe == null ? 0 : activeRecipe.ticks();
    }

    /** 当前配方产物（只读副本）；无配方时空。 */
    public ItemStack activeResult() {
        return activeRecipe == null ? ItemStack.EMPTY : activeRecipe.result();
    }

    public ResourceKey<Recipe<?>> activeRecipeKey() {
        return activeRecipeKey;
    }

    public boolean isPaused() {
        return paused;
    }

    /** 比较器信号 = (导流槽占比 + 水槽占比 + EU 占比) / 3 * 15，四舍五入 0..15。 */
    public int comparatorSignal() {
        if (!(level instanceof ServerLevel sl)) {
            return 0;
        }
        ensureStructure(sl);
        if (!structureValid) {
            return 0;
        }
        double molten = 0.0;
        PressLaunderBlockEntity lb = launder(sl);
        if (lb != null) {
            int cap = Math.max(1, lb.capacity());
            molten = Math.min(1.0, (double) lb.getFluid(PressLaunderBlockEntity.TANK).getAmount() / cap);
        }
        double water = 0.0;
        PressWaterBlockEntity wb = water(sl);
        if (wb != null) {
            int cap = Math.max(1, wb.capacity());
            water = Math.min(1.0, (double) wb.getFluid(PressWaterBlockEntity.TANK).getAmount() / cap);
        }
        double buf = Math.max(1L, maxBuffer());
        double eu = Math.min(1.0, (double) energy / buf);
        int signal = (int) Math.round((molten + water + eu) / 3.0 * 15.0);
        return Math.max(0, Math.min(15, signal));
    }

    private long maxBuffer() {
        return Math.max(0L, MineralConfig.PRESS_BUFFER.get().longValue());
    }

    // ============================================================ EnergyEndpoint

    @Override
    public long getEnergyStored() {
        return energy;
    }

    @Override
    public long getMaxEnergyStored() {
        return maxBuffer();
    }

    /** 结构无效 / 红石暂停 / 缓冲满 时不再请求 EU。 */
    @Override
    public long getPullRequest() {
        if (level instanceof ServerLevel sl) {
            ensureStructure(sl);
            paused = MineralConfig.PRESS_PAUSE_ON_REDSTONE.get() && sl.hasNeighborSignal(worldPosition);
        }
        if (!structureValid || paused) {
            return 0L;
        }
        long room = Math.max(0L, maxBuffer() - energy);
        long power = Math.max(0L, MineralConfig.PRESS_POWER.get().longValue());
        return Math.min(power, room);
    }

    @Override
    public long acceptEnergy(long amount) {
        if (amount <= 0L) {
            return 0L;
        }
        long room = Math.max(0L, maxBuffer() - energy);
        long accepted = Math.min(room, amount);
        if (accepted > 0L) {
            energy += accepted;
            setChanged();
        }
        return accepted;
    }

    // ============================================================ Container（1 格输出，64）

    public boolean canAcceptOutput(ItemStack result) {
        if (result.isEmpty()) {
            return false;
        }
        ItemStack out = items.get(SLOT_OUTPUT);
        if (out.isEmpty()) {
            return result.getCount() <= getMaxStackSize();
        }
        if (!ItemStack.isSameItemSameComponents(out, result)) {
            return false;
        }
        return out.getCount() + result.getCount() <= Math.min(getMaxStackSize(), out.getMaxStackSize());
    }

    private void addOutput(ItemStack result) {
        ItemStack out = items.get(SLOT_OUTPUT);
        if (out.isEmpty()) {
            items.set(SLOT_OUTPUT, result.copy());
        } else {
            out.grow(result.getCount());
        }
    }

    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    public boolean isEmpty() {
        return items.get(SLOT_OUTPUT).isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot == SLOT_OUTPUT ? items.get(SLOT_OUTPUT) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot != SLOT_OUTPUT || amount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = ContainerHelper.removeItem(items, SLOT_OUTPUT, amount);
        if (!removed.isEmpty()) {
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot != SLOT_OUTPUT) {
            return ItemStack.EMPTY;
        }
        return ContainerHelper.takeItem(items, SLOT_OUTPUT);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot != SLOT_OUTPUT) {
            return;
        }
        items.set(SLOT_OUTPUT, stack);
        setChanged();
    }

    /** 产物只能由冲压机自己写入；漏斗等外部容器不能塞入。 */
    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return false;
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

    // ============================================================ ContainerData（GUI 同步）

    @Override
    public int getCount() {
        return DATA_COUNT;
    }

    @Override
    public int get(int index) {
        ServerLevel sl = level instanceof ServerLevel s ? s : null;
        return switch (index) {
            case DATA_STATUS -> status;
            case DATA_PROGRESS -> progress;
            case DATA_MAX_PROGRESS -> activeTicks();
            case DATA_ENERGY -> (int) Math.min(Integer.MAX_VALUE, Math.max(0L, energy));
            case DATA_BUFFER -> (int) Math.min(Integer.MAX_VALUE, maxBuffer());
            case DATA_MOLTEN -> {
                PressLaunderBlockEntity lb = sl == null ? null : launder(sl);
                yield lb == null ? 0 : lb.getFluid(PressLaunderBlockEntity.TANK).getAmount();
            }
            case DATA_MOLTEN_CAP -> MineralConfig.PRESS_MOLTEN_CAPACITY.get();
            case DATA_MOLTEN_KIND -> {
                PressLaunderBlockEntity lb = sl == null ? null : launder(sl);
                yield lb == null ? 0 : moltenKind(lb.getFluid(PressLaunderBlockEntity.TANK));
            }
            case DATA_WATER -> {
                PressWaterBlockEntity wb = sl == null ? null : water(sl);
                yield wb == null ? 0 : wb.getFluid(PressWaterBlockEntity.TANK).getAmount();
            }
            case DATA_WATER_CAP -> MineralConfig.PRESS_WATER_CAPACITY.get();
            case DATA_VALID -> structureValid ? 1 : 0;
            default -> 0;
        };
    }

    @Override
    public void set(int index, int value) {
        // 客户端只读显示，不回写服务端状态
    }

    public static int moltenKind(FluidStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        Fluid f = stack.getFluid();
        if (f == MineralFluids.MOLTEN_IRON.get()) {
            return 1;
        }
        if (f == MineralFluids.MOLTEN_COPPER.get()) {
            return 2;
        }
        if (f == MineralFluids.MOLTEN_GOLD.get()) {
            return 3;
        }
        return 0;
    }

    // ============================================================ MenuProvider

    @Override
    public Component getDisplayName() {
        return Component.translatable("mineralindustry.container.press_power");
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        if (level instanceof ServerLevel sl) {
            ensureStructure(sl);
        }
        return new PressPowerMenu(containerId, inventory, this);
    }

    // ============================================================ 存档 / 同步

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        ContainerHelper.saveAllItems(output, items);
        output.putLong("Energy", energy);
        output.putInt("Progress", progress);
        output.putString("ActiveRecipe", activeRecipeKey == null ? "" : activeRecipeKey.identifier().toString());
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        items.clear();
        ContainerHelper.loadAllItems(input, items);
        energy = Math.max(0L, Math.min(maxBuffer(), input.getLongOr("Energy", 0L)));
        progress = Math.max(0, input.getIntOr("Progress", 0));
        activeRecipe = null;
        activeRecipeKey = null;
        String recipeId = input.getStringOr("ActiveRecipe", "");
        if (!recipeId.isEmpty()) {
            Identifier id = Identifier.tryParse(recipeId);
            if (id != null) {
                activeRecipeKey = ResourceKey.create(Registries.RECIPE, id);
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return this.saveCustomOnly(registries);
    }
}
