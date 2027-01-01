package com.toolkit.mineralindustry.block;

import java.util.ArrayList;
import java.util.List;

import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralBlocks;
import com.toolkit.mineralindustry.MineralConfig;
import com.toolkit.mineralindustry.MineralIndustryMod;
import com.toolkit.mineralindustry.MineralItems;
import com.toolkit.mineralindustry.item.BorerDrillItem;
import com.toolkit.mineralindustry.menu.BorerCoreMenu;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * 掘进采矿机主控方块实体。
 *
 * 结构（水平 facing f，r = f.getClockWise()，C = 后层中心）：
 *  - 后层 3x3：C + r*i + up*k（i,k ∈ {-1,0,1}），中心 borer_core[facing=f]，其余 8 个 borer_casing；
 *  - 前层 3x3：C + f + r*i + up*k，9 个 borer_casing[facing=f]。
 * 挖掘/移动目标：T(i,k) = C + 2f + r*i + up*k。
 *
 * 槽位（共 31 格）：0 钻头、1 燃料、2 铁轨（minecraft:rail）、3 路基、4..30 产物仓（只出不进）。
 */
public class BorerCoreBlockEntity extends BlockEntity implements Container, MenuProvider {
    // ---------- 容量 / 槽位 ----------
    public static final int SLOT_DRILL = 0;
    public static final int SLOT_FUEL = 1;
    public static final int SLOT_RAIL = 2;
    public static final int SLOT_ROADBED = 3;
    public static final int OUTPUT_START = 4;
    public static final int OUTPUT_COUNT = 27;
    public static final int SIZE = 31;

    // ---------- 状态码 ----------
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

    /** 挖掘顺序：k 从 +1 到 -1（上→下），i 从 -1 到 +1（左→右）。 */
    private static final int[] K_ORDER = {1, 0, -1};
    private static final int[] I_ORDER = {-1, 0, 1};

    public static final TagKey<Block> BORER_BLOCKED =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(MineralIndustryMod.MODID, "borer_blocked"));

    private static final int MAX_BLOCKS = 9;
    private static final int DROP_RECURSION = 512;

    private final NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);

    // 运行状态
    private int status = STATUS_IDLE;
    private int phase = 0;
    private int blockIndex = 0;
    private int progress = 0;
    private int currentTicks = 0;
    private int fuelTime = 0;
    private int burnTotal = 0;
    private int blocksDone = 0;
    /** 平移进行中：跳过结构自检，并抑制旧主控被移除时的掉落。 */
    private boolean moving = false;
    /** 平移滑动动画的已同步进度 0..1（客户端 BER 按它平移整机模型；红石暂停时保持不动）。 */
    private float moveAnimProgress = 0.0F;
    /** 本次平移开始时是否需要铺路基（动画期间保留，落位时使用）。 */
    private boolean moveNeedRoadbed = false;

    private final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int index) {
            switch (index) {
                case 0:
                    return status;
                case 1:
                    return progressScaled();
                case 2:
                    return blocksDone;
                case 3:
                    return phase;
                case 4:
                    return fuelTime;
                case 5:
                    return burnTotal;
                case 6:
                    return drillDamage();
                case 7:
                    return drillMax();
                default:
                    return 0;
            }
        }

        @Override
        public void set(int index, int value) {
            // 服务端驱动，客户端只读
        }

        @Override
        public int getCount() {
            return 8;
        }
    };

    public BorerCoreBlockEntity(BlockPos pos, BlockState state) {
        super(MineralBlockEntities.BORER_CORE.get(), pos, state);
    }

    // =====================================================================
    // 对外数据访问
    // =====================================================================
    public ContainerData getData() {
        return dataAccess;
    }

    public int getStatus() {
        return status;
    }

    public int getPhase() {
        return phase;
    }

    public int getBlockIndex() {
        return blockIndex;
    }

    public int getBlocksDone() {
        return blocksDone;
    }

    public int getProgress() {
        return progress;
    }

    public int getCurrentTicks() {
        return currentTicks;
    }

    public int getFuelTime() {
        return fuelTime;
    }

    public int getBurnTotal() {
        return burnTotal;
    }

    public boolean isMoving() {
        return moving;
    }

    private int progressScaled() {
        if (phase == 0) {
            if (currentTicks <= 0) {
                return progress > 0 ? 1000 : 0;
            }
            return clamp1000((long) progress * 1000L / currentTicks);
        }
        int moveTicks = Math.max(1, MineralConfig.BORER_MOVE_TICKS.get());
        return clamp1000((long) progress * 1000L / moveTicks);
    }

    private static int clamp1000(long value) {
        if (value <= 0L) {
            return 0;
        }
        if (value >= 1000L) {
            return 1000;
        }
        return (int) value;
    }

    private int drillDamage() {
        ItemStack drill = items.get(SLOT_DRILL);
        return drill.getItem() instanceof BorerDrillItem ? drill.getDamageValue() : 0;
    }

    private int drillMax() {
        ItemStack drill = items.get(SLOT_DRILL);
        return drill.getItem() instanceof BorerDrillItem ? drill.getMaxDamage() : 0;
    }

    // =====================================================================
    // Container
    // =====================================================================
    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    public boolean isEmpty() {
        for (int i = 0; i < SIZE; i++) {
            if (!items.get(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        if (slot < 0 || slot >= SIZE) {
            return ItemStack.EMPTY;
        }
        return items.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot < 0 || slot >= SIZE || amount <= 0) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = ContainerHelper.removeItem(items, slot, amount);
        if (!removed.isEmpty()) {
            setChanged();
        }
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot < 0 || slot >= SIZE) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = items.get(slot);
        items.set(slot, ItemStack.EMPTY);
        return stack;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot < 0 || slot >= SIZE) {
            return;
        }
        items.set(slot, stack);
        if (stack.getCount() > getMaxStackSize()) {
            stack.setCount(getMaxStackSize());
        }
        setChanged();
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
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return isAllowedInSlot(this.level, slot, stack);
    }

    /** 槽位过滤；level 可能为空（客户端兜底），此时燃料槽宽松放行。 */
    public static boolean isAllowedInSlot(Level level, int slot, ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        switch (slot) {
            case SLOT_DRILL:
                return stack.getItem() instanceof BorerDrillItem;
            case SLOT_FUEL:
                if (level != null) {
                    return level.fuelValues().isFuel(stack);
                }
                return stack.is(Items.COAL) || stack.is(Items.CHARCOAL) || stack.is(Items.LAVA_BUCKET);
            case SLOT_RAIL:
                return stack.is(Items.RAIL);
            case SLOT_ROADBED:
                return stack.is(MineralItems.ROADBED.get());
            default:
                return false;
        }
    }

    @Override
    public boolean canTakeItem(Container target, int slot, ItemStack stack) {
        // 漏斗/管道只能从产物仓抽走；输入槽不可被自动化抽取
        return slot >= OUTPUT_START && slot < SIZE;
    }

    @Override
    public void clearContent() {
        items.clear();
        setChanged();
    }

    // =====================================================================
    // 序列化
    // =====================================================================
    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        ContainerHelper.saveAllItems(out, items);
        out.putInt("Status", status);
        out.putInt("Phase", phase);
        out.putInt("BlockIndex", blockIndex);
        out.putInt("Progress", progress);
        out.putInt("CurrentTicks", currentTicks);
        out.putInt("FuelTime", fuelTime);
        out.putInt("BurnTotal", burnTotal);
        out.putInt("BlocksDone", blocksDone);
        out.putFloat("MoveAnim", moveAnimProgress);
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        ContainerHelper.loadAllItems(in, items);
        status = in.getIntOr("Status", STATUS_IDLE);
        phase = in.getIntOr("Phase", 0) == 1 ? 1 : 0;
        blockIndex = Math.max(0, Math.min(MAX_BLOCKS, in.getIntOr("BlockIndex", 0)));
        progress = Math.max(0, in.getIntOr("Progress", 0));
        currentTicks = Math.max(0, in.getIntOr("CurrentTicks", 0));
        fuelTime = Math.max(0, in.getIntOr("FuelTime", 0));
        burnTotal = Math.max(0, in.getIntOr("BurnTotal", 0));
        blocksDone = Math.max(0, in.getIntOr("BlocksDone", 0));
        moveAnimProgress = Math.max(0.0F, Math.min(1.0F, in.getFloatOr("MoveAnim", 0.0F)));
        moving = false;
        if (status < STATUS_IDLE || status > STATUS_INVALID) {
            status = STATUS_IDLE;
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return this.saveCustomOnly(registries);
    }

    /**
     * 必须显式返回数据包：原版默认 getUpdatePacket() 返回 null，ChunkHolder.broadcastBlockEntity
     * 拿到 null 就什么都不发 → 客户端永远收不到 MoveAnim 进度，平移时整机会停在原位，
     * 落位那一 tick 才突然出现在前一格（看起来是瞬移）。返回 create(this) 后，
     * 每个 tick 的 sendBlockUpdated 才会把进度同步给客户端 BER。
     */
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** 平移滑动动画进度 0..1（服务端每 tick 同步，客户端 BER 用）。 */
    public float getMoveAnimProgress() {
        return moveAnimProgress;
    }

    /** 整机拆除/平移前调用：让随后的方块移除不重复掉落内容物。 */
    public void suppressRemovalDrops() {
        this.moving = true;
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        // 平移时旧主控被移除：内容物已迁移到新主控，不能刷掉落
        if (moving) {
            return;
        }
        super.preRemoveSideEffects(pos, state);
    }

    // =====================================================================
    // MenuProvider
    // =====================================================================
    @Override
    public Component getDisplayName() {
        return Component.translatable("mineralindustry.container.borer_core");
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new BorerCoreMenu(containerId, inventory, this);
    }

    // =====================================================================
    // 结构
    // =====================================================================
    private Direction facing() {
        return this.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
    }

    public boolean isStructureValid() {
        Level l = this.level;
        return l instanceof ServerLevel sl && isStructureValid(sl);
    }

    private boolean isStructureValid(ServerLevel sl) {
        return BorerStructure.isValid(sl, worldPosition);
    }

    /** 前层目标格：T(i,k) = C + 2f + r*i + up*k。 */
    private static BlockPos targetPos(int index, BlockPos corePos, Direction f) {
        Direction r = f.getClockWise();
        int k = K_ORDER[index / 3];
        int i = I_ORDER[index % 3];
        return corePos.offset(
                f.getStepX() * 2 + r.getStepX() * i,
                k,
                f.getStepZ() * 2 + r.getStepZ() * i);
    }

    private static boolean isBlockedBlock(BlockState state) {
        if (state.is(BORER_BLOCKED)) {
            return true;
        }
        if (state.hasBlockEntity()) {
            return true;
        }
        Block block = state.getBlock();
        return block instanceof BorerCoreBlock || block instanceof BorerCasingBlock
                || block == MineralBlocks.ROADBED.get();
    }

    // =====================================================================
    // 服务端 tick
    // =====================================================================
    public static void serverTick(Level level, BlockPos pos, BlockState state, BorerCoreBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) {
            return;
        }
        // 已搬家/被替换的旧主控不再参与 tick
        if (sl.getBlockEntity(pos) != be) {
            return;
        }
        be.tick(sl);
    }

    private void tick(ServerLevel sl) {
        if (!moving) {
            if (!isStructureValid(sl)) {
                status = STATUS_INVALID;
                return;
            }
            // 旧存档 / 旧版手动搭的机器 / 平移后：把 17 格外壳的 part 校正到当前整机坐标（新美术 17 模型拼装）
            BorerStructure.syncParts(sl, worldPosition);
        }
        if (MineralConfig.BORER_PAUSE_ON_REDSTONE.get() && sl.hasNeighborSignal(worldPosition)) {
            status = STATUS_PAUSED;
            return;
        }
        if (phase == 0) {
            tickMining(sl);
        } else {
            tickMoving(sl);
        }
    }

    // ------------------------- 挖掘阶段 -------------------------
    private void tickMining(ServerLevel sl) {
        ItemStack drillStack = items.get(SLOT_DRILL);
        if (!(drillStack.getItem() instanceof BorerDrillItem drill)) {
            status = STATUS_NO_DRILL;
            return;
        }
        Direction f = facing();
        BlockPos target = targetPos(blockIndex, worldPosition, f);
        BlockState ts = sl.getBlockState(target);
        if (ts.isAir()) {
            // 空气格直接跳过，不耗燃料
            blockIndex++;
            progress = 0;
            currentTicks = 0;
            if (blockIndex >= MAX_BLOCKS) {
                blockIndex = MAX_BLOCKS;
                phase = 1;
                status = STATUS_IDLE;
            } else {
                status = STATUS_WORKING;
            }
            setChanged();
            return;
        }
        float hardness = ts.getDestroySpeed(sl, target);
        if (ts.liquid() || ts.hasBlockEntity() || isBlockedBlock(ts)
                || hardness < 0.0F || hardness > drill.maxHardness()) {
            status = STATUS_OBSTRUCTED;
            return;
        }
        if (currentTicks <= 0) {
            currentTicks = ticksForBlock(hardness, drill);
            progress = 0;
        }
        // 尚未到点：消耗一个工作 tick（需要燃料）
        if (progress < currentTicks) {
            if (!ensureFuel(sl)) {
                status = STATUS_NO_FUEL;
                return;
            }
            progress++;
            consumeFuelTick();
            if (progress < currentTicks) {
                status = STATUS_WORKING;
                setChanged();
                return;
            }
        }
        // 到点（progress == currentTicks）：先取掉落并模拟能否放进产物仓，放不下就整格不动（不额外耗燃料）
        List<ItemStack> drops = Block.getDrops(ts, sl, target, null, null, new ItemStack(virtualPick(drillStack.getItem())));
        if (!canFitDrops(drops)) {
            status = STATUS_STORAGE_FULL;
            setChanged();
            return;
        }
        insertDrops(drops);
        sl.destroyBlock(target, false, null, DROP_RECURSION);
        // 钻头耐久 +1，到上限清空钻头槽
        int damage = drillStack.getDamageValue() + 1;
        int maxDamage = drillStack.getMaxDamage();
        if (maxDamage > 0 && damage >= maxDamage) {
            items.set(SLOT_DRILL, ItemStack.EMPTY);
        } else {
            drillStack.setDamageValue(damage);
        }
        blocksDone++;
        blockIndex++;
        progress = 0;
        currentTicks = 0;
        if (blockIndex >= MAX_BLOCKS) {
            blockIndex = MAX_BLOCKS;
            phase = 1;
        }
        status = STATUS_WORKING;
        setChanged();
    }

    private int ticksForBlock(float hardness, BorerDrillItem drill) {
        int baseTicks = Math.max(1, MineralConfig.BORER_BASE_TICKS_PER_HARDNESS.get());
        int minTicks = Math.max(1, MineralConfig.BORER_MIN_TICKS_PER_BLOCK.get());
        double speed = Math.max(0.01D, drill.speed());
        int ticks = (int) Math.ceil((double) hardness * baseTicks / speed);
        return Math.max(minTicks, ticks);
    }

    private static Item virtualPick(Item drillItem) {
        return drillItem == MineralItems.BORER_DRILL_TUNGSTEN.get() ? Items.NETHERITE_PICKAXE : Items.DIAMOND_PICKAXE;
    }

    // ------------------------- 燃料 -------------------------
    private boolean ensureFuel(ServerLevel sl) {
        if (fuelTime > 0) {
            return true;
        }
        ItemStack fuel = items.get(SLOT_FUEL);
        if (fuel.isEmpty()) {
            return false;
        }
        int duration = sl.fuelValues().burnDuration(fuel);
        if (duration <= 0) {
            return false;
        }
        boolean lavaBucket = fuel.is(Items.LAVA_BUCKET);
        fuel.shrink(1);
        if (lavaBucket && fuel.isEmpty()) {
            items.set(SLOT_FUEL, new ItemStack(Items.BUCKET));
        }
        fuelTime = duration;
        burnTotal = duration;
        setChanged();
        return true;
    }

    private void consumeFuelTick() {
        if (fuelTime > 0) {
            fuelTime--;
            if (fuelTime <= 0) {
                fuelTime = 0;
                burnTotal = 0;
            }
        }
    }

    // ------------------------- 产物仓 -------------------------
    private List<ItemStack> copyOutputs() {
        List<ItemStack> copy = new ArrayList<>(OUTPUT_COUNT);
        for (int i = 0; i < OUTPUT_COUNT; i++) {
            copy.add(items.get(OUTPUT_START + i).copy());
        }
        return copy;
    }

    /** 把 stack 合并进 slots；返回放不下的剩余部分（可能为 EMPTY）。 */
    private static ItemStack mergeInto(List<ItemStack> slots, ItemStack stack) {
        ItemStack remaining = stack.copy();
        if (remaining.isEmpty()) {
            return remaining;
        }
        int limit = remaining.getMaxStackSize();
        for (int i = 0; i < slots.size() && !remaining.isEmpty(); i++) {
            ItemStack existing = slots.get(i);
            if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, remaining)
                    && existing.getCount() < Math.min(existing.getMaxStackSize(), limit)) {
                int room = Math.min(existing.getMaxStackSize(), limit) - existing.getCount();
                int moved = Math.min(room, remaining.getCount());
                existing.grow(moved);
                remaining.shrink(moved);
            }
        }
        for (int i = 0; i < slots.size() && !remaining.isEmpty(); i++) {
            if (slots.get(i).isEmpty()) {
                int moved = Math.min(limit, remaining.getCount());
                slots.set(i, remaining.copyWithCount(moved));
                remaining.shrink(moved);
            }
        }
        return remaining;
    }

    private boolean canFitDrops(List<ItemStack> drops) {
        List<ItemStack> simulation = copyOutputs();
        for (ItemStack drop : drops) {
            if (drop.isEmpty()) {
                continue;
            }
            if (!mergeInto(simulation, drop).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private void insertDrops(List<ItemStack> drops) {
        List<ItemStack> view = items.subList(OUTPUT_START, SIZE);
        for (ItemStack drop : drops) {
            if (drop.isEmpty()) {
                continue;
            }
            mergeInto(view, drop);
        }
    }

    // ------------------------- 平移阶段 -------------------------
    private void tickMoving(ServerLevel sl) {
        Direction f = facing();
        BlockPos origin = worldPosition;
        BlockPos railPos = origin.below();
        BlockPos supportPos = origin.below(2);
        boolean hardcore = MineralConfig.BORER_HARDCORE_RAILS.get();
        int moveTicks = Math.max(1, MineralConfig.BORER_MOVE_TICKS.get());
        if (!moving) {
            // 只有「开始平移」这一 tick 检查铁轨/路基/燃料；一旦开始动画，必须完整走完，不能中途停住（否则方块停在隐藏态）
            if (hardcore) {
                if (!items.get(SLOT_RAIL).is(Items.RAIL)) {
                    status = STATUS_NO_RAIL;
                    return;
                }
                BlockState supportState = sl.getBlockState(supportPos);
                moveNeedRoadbed = false;
                if (!supportState.isFaceSturdy(sl, supportPos, Direction.UP)) {
                    if (!items.get(SLOT_ROADBED).is(MineralItems.ROADBED.get())) {
                        status = STATUS_NO_ROADBED;
                        return;
                    }
                    if (!supportState.canBeReplaced()) {
                        status = STATUS_OBSTRUCTED;
                        return;
                    }
                    moveNeedRoadbed = true;
                }
            } else {
                moveNeedRoadbed = false;
            }
            if (!ensureFuel(sl)) {
                status = STATUS_NO_FUEL;
                return;
            }
            moving = true;
            progress = 0;
            moveAnimProgress = 0.0F;
            // 开始平滑移动动画：18 格实际方块进入 moving 隐藏态，核心 BER 负责画整机从旧位滑到新位
            BorerStructure.setMoving(sl, worldPosition, true);
            BlockState shown = sl.getBlockState(worldPosition);
            sl.sendBlockUpdated(worldPosition, shown, shown, 3);
        }
        progress++;
        consumeFuelTick();
        // 把动画进度同步给客户端 BER（每 tick 一次，最多 10 tick；暂停时 tickMoving 不会被调用，进度自然冻结）
        moveAnimProgress = Math.max(0.0F, Math.min(1.0F, (float) progress / (float) moveTicks));
        BlockState animState = sl.getBlockState(worldPosition);
        sl.sendBlockUpdated(worldPosition, animState, animState, 3);
        if (progress < moveTicks) {
            status = STATUS_WORKING;
            setChanged();
            return;
        }
        performMove(sl, f, origin, railPos, supportPos, moveNeedRoadbed, hardcore);
    }

    /**
     * 完成一次平移：旧后层 9 格清空气（不刷掉落）→ 新核心 C'=C+f 并迁移数据 →
     * 新前层 9 格放外壳 → 必要时 S 铺路基、R 铺铁轨（各耗 1）→ 旧前层其余 8 外壳自然成为新后层。
     * 完成后旧主控被移除，新主控在下一 tick 重新自检结构。
     */
    private void performMove(ServerLevel sl, Direction f, BlockPos origin, BlockPos railPos, BlockPos supportPos,
            boolean needRoadbed, boolean hardcore) {
        Direction r = f.getClockWise();
        BlockPos newCorePos = origin.relative(f);
        BlockState coreState = MineralBlocks.BORER_CORE.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, f);

        // 1) 旧后层 3x3（含旧主控 C）清成空气；moving=true 使旧主控不掉落内容物
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) {
                BlockPos p = origin.offset(r.getStepX() * i, k, r.getStepZ() * i);
                sl.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }

        // 2) 旧前层中心 C' 放新主控，并整体迁移 4 槽 + 27 格产物仓 + 燃料 + 钻头；进度清零
        sl.setBlock(newCorePos, coreState, Block.UPDATE_ALL);
        BlockEntity created = sl.getBlockEntity(newCorePos);
        BorerCoreBlockEntity newBe = created instanceof BorerCoreBlockEntity b ? b : null;
        if (newBe != null) {
            for (int i = 0; i < SIZE; i++) {
                newBe.items.set(i, items.get(i));
                items.set(i, ItemStack.EMPTY);
            }
            newBe.fuelTime = fuelTime;
            newBe.burnTotal = burnTotal;
            newBe.blocksDone = blocksDone;
            newBe.status = STATUS_IDLE;
            newBe.phase = 0;
            newBe.blockIndex = 0;
            newBe.progress = 0;
            newBe.currentTicks = 0;
            newBe.moving = false;
            newBe.moveAnimProgress = 0.0F;
            newBe.setChanged();
        }

        // 3) 新前层 9 格外壳（位于旧前层再往前的 9 格）：新坐标系下 forward=1，part 0..8
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) {
                BlockPos p = origin.offset(
                        f.getStepX() * 2 + r.getStepX() * i, k, f.getStepZ() * 2 + r.getStepZ() * i);
                sl.setBlock(p, BorerStructure.casingState(f, 1, i, k + 1), Block.UPDATE_ALL);
            }
        }

        // 3b) 旧前层其余 8 格外壳原地成为新后层：part 由前层 0..8 改为后层 9..16（中心已是新主控）
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) {
                if (i == 0 && k == 0) {
                    continue;
                }
                BlockPos p = newCorePos.offset(r.getStepX() * i, k, r.getStepZ() * i);
                sl.setBlock(p, BorerStructure.casingState(f, 0, i, k + 1), Block.UPDATE_ALL);
            }
        }

        // 4) 需要时 S 铺路基（耗 1），然后 R 铺铁轨（耗 1）；从承接数据的槽位里扣除（迁移后旧槽已清空）
        NonNullList<ItemStack> carrier = newBe != null ? newBe.items : items;
        if (hardcore && needRoadbed) {
            sl.setBlock(supportPos, MineralBlocks.ROADBED.get().defaultBlockState(), Block.UPDATE_ALL);
            consumeOne(carrier, SLOT_ROADBED);
        }
        if (hardcore) {
            sl.setBlock(railPos, Blocks.RAIL.defaultBlockState(), Block.UPDATE_ALL);
            consumeOne(carrier, SLOT_RAIL);
        }
        if (newBe != null) {
            newBe.setChanged();
        }
        // 5) 旧主控对象此后不再被 tick（serverTick 守卫）
    }

    private static void consumeOne(NonNullList<ItemStack> list, int slot) {
        ItemStack stack = list.get(slot);
        if (!stack.isEmpty()) {
            stack.shrink(1);
            if (stack.isEmpty()) {
                list.set(slot, ItemStack.EMPTY);
            }
        }
    }
}
