package com.toolkit.mineralindustry.block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.toolkit.industry.energy.FluidHolder;
import com.toolkit.mineralindustry.MineralBlockEntities;
import com.toolkit.mineralindustry.MineralBlocks;
import com.toolkit.mineralindustry.MineralConfig;
import com.toolkit.mineralindustry.MineralFluids;
import com.toolkit.mineralindustry.MineralIndustryMod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 高温管道方块实体。
 *
 * <p>无库存、无持久化 NBT：只保存一个临时的发光计时器 {@link #litTimer}（服务端用，不进存档）。
 * 所有搬运逻辑都在静态方法里，便于 headless 自测（{@code PressSelfTest.runPipe}）直接调用。</p>
 *
 * <h2>网络规则（guide §6.1）</h2>
 * <ul>
 *   <li>管道网络 = 正交相邻的 {@link HotPipeBlock} 连通块；BFS 统计管道数量，超过
 *       {@code MineralConfig.HOT_PIPE_MAX_LENGTH}（默认 64）则整条网络不工作。</li>
 *   <li>每个游戏 tick 只有网络内 {@link BlockPos} 最小的一段真正执行（{@link #tickAt(ServerLevel, BlockPos)}）。</li>
 *   <li>源 = 与网络内任一管道正交相邻的 {@link FluidHolder} 方块实体中，{@code canDrain(tank)==true} 且罐内是
 *       {@code MOLTEN_IRON/COPPER/GOLD} 且非空的罐；汇 = 相邻 {@link FluidHolder} 中 {@code canDrain(tank)==false}
 *       且 {@code canFill(tank, 熔融金属)} 为 true 的罐。</li>
 *   <li>每 tick 每条网络最多搬 {@code MineralConfig.HOT_PIPE_RATE}（默认 2000）mB 总量；同一 tick 只搬一种熔融金属
 *       （按"按源顺序首个存在可接受汇的液体"选定），不混液，最终由汇的 {@code canFill} 判定。</li>
 *   <li>发生转移后网络内所有管道 {@link #litTimer} 置为 {@link #LIT_TICKS}（20t），归零后熄灭；光照等级
 *       {@link #LIGHT_LEVEL}（7），由 {@link HotPipeBlock#getLightEmission} 动态读取。</li>
 *   <li>源/汇只在管道网络之外的相邻方块查找；出料口与导流槽直接相邻（中间无管道）时由出料口自己推送，不经过管道。</li>
 * </ul>
 */
public class HotPipeBlockEntity extends BlockEntity {
    /** 发生转移后保持点亮的 tick 数（guide：停 20t 回 false）。 */
    public static final int LIT_TICKS = 20;
    /** 点亮时的光照等级。 */
    public static final int LIGHT_LEVEL = 7;

    private static final Direction[] DIRECTIONS = Direction.values();

    /**
     * 仅无头自测使用：在指定方块位置挂一个内存里的源/汇 {@link FluidHolder}（优先于该位置的真实方块实体）。
     * 正常游戏不会写入，留空即零影响。{@code PressSelfTest.runPipe} 若不想依赖别的模块的 BE，可用这两个注入点。
     */
    private static final Map<BlockPos, FluidHolder> TEST_SOURCES = new ConcurrentHashMap<>();
    private static final Map<BlockPos, FluidHolder> TEST_SINKS = new ConcurrentHashMap<>();

    /** 仅服务端运行期使用的临时计时器：>0 表示点亮（对应 guide 里的 lit=true），不写入存档。 */
    private int litTimer;

    public HotPipeBlockEntity(BlockPos pos, BlockState state) {
        super(MineralBlockEntities.HOT_PIPE.get(), pos, state);
    }

    /** 当前是否处于"点亮"状态（对应 guide 的 lit=true）。 */
    public boolean isLit() {
        return this.litTimer > 0;
    }

    /** 剩余点亮 tick 数（0 表示熄灭）。 */
    public int getLitTimer() {
        return this.litTimer;
    }

    // ------------------------------------------------------------------
    // 自测注入点（仅 PressSelfTest.runPipe 等无头测试使用）
    // ------------------------------------------------------------------

    /** 在 {@code pos} 注入一个测试源：只把该 holder 中 {@code canDrain(tank)==true} 且含熔融金属的罐当源罐。 */
    public static void injectTestSource(BlockPos pos, FluidHolder holder) {
        if (pos != null && holder != null) {
            TEST_SOURCES.put(pos.immutable(), holder);
        }
    }

    /** 在 {@code pos} 注入一个测试汇（其 canDrain(tank)==false 的罐会被当作汇罐，能否收仍由 canFill 判定）。 */
    public static void injectTestSink(BlockPos pos, FluidHolder holder) {
        if (pos != null && holder != null) {
            TEST_SINKS.put(pos.immutable(), holder);
        }
    }

    /** 清空所有自测注入源/汇（runPipe 开始与结束时各调一次）。 */
    public static void clearTestHolders() {
        TEST_SOURCES.clear();
        TEST_SINKS.clear();
    }

    // ------------------------------------------------------------------
    // tick 入口
    // ------------------------------------------------------------------

    /**
     * {@link HotPipeBlock#getTicker} 使用的 ticker 入口；客户端、未加载区块、非管道方块安全早退，内部异常不会抛出到 tick 循环。
     */
    public static void serverTick(Level level, BlockPos pos, BlockState state, HotPipeBlockEntity be) {
        if (level == null || level.isClientSide() || pos == null) {
            return;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        try {
            tickAt(serverLevel, pos);
        } catch (RuntimeException e) {
            MineralIndustryMod.LOGGER.warn("[hot_pipe] tick failed at {}: {}", pos, e.toString());
        }
    }

    /**
     * 严格"单管 tick"：仅当 {@code pipePos} 是该管道网络内 {@link BlockPos} 最小的一段时才执行网络搬运，否则返回 0。
     * 供 ticker 与 headless 自测循环调用（对网络内每根管道各调用一次，网络只会被执行一次）。
     *
     * @return 本次实际搬运的熔融金属量（mB）
     */
    public static int tickAt(ServerLevel level, BlockPos pipePos) {
        if (level == null || pipePos == null || !level.hasChunkAt(pipePos)) {
            return 0;
        }
        if (!(level.getBlockState(pipePos).getBlock() instanceof HotPipeBlock)) {
            return 0;
        }
        List<BlockPos> network = collectNetwork(level, pipePos, maxLength());
        if (network == null || network.isEmpty()) {
            // 超长网络（> HOT_PIPE_MAX_LENGTH）或非管道：不工作
            return 0;
        }
        if (!Collections.min(network).equals(pipePos)) {
            return 0;
        }
        try {
            return runNetworkTick(level, network);
        } catch (RuntimeException e) {
            MineralIndustryMod.LOGGER.warn("[hot_pipe] network tick failed at {}: {}", pipePos, e.toString());
            return 0;
        }
    }

    /**
     * 便捷入口：以任意一根管道坐标定位所在网络，并强制以该网络（按最小管道的一次 tick 语义）执行一次搬运。
     * 不要求传入的是最小坐标；同一 tick 内对同一网络多次调用会多次搬运。
     *
     * @return 本次实际搬运的熔融金属量（mB）
     */
    public static int tickNetwork(ServerLevel level, BlockPos anyPipePos) {
        if (level == null || anyPipePos == null || !level.hasChunkAt(anyPipePos)) {
            return 0;
        }
        if (!(level.getBlockState(anyPipePos).getBlock() instanceof HotPipeBlock)) {
            return 0;
        }
        List<BlockPos> network = collectNetwork(level, anyPipePos, maxLength());
        if (network == null || network.isEmpty()) {
            return 0;
        }
        try {
            return runNetworkTick(level, network);
        } catch (RuntimeException e) {
            MineralIndustryMod.LOGGER.warn("[hot_pipe] network tick failed at {}: {}", anyPipePos, e.toString());
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // 网络 tick 与发光
    // ------------------------------------------------------------------

    private static int runNetworkTick(ServerLevel level, List<BlockPos> network) {
        // 1) 先消耗上一步的点亮计时
        boolean turnedOff = false;
        for (BlockPos pos : network) {
            HotPipeBlockEntity be = pipeAt(level, pos);
            if (be != null && be.litTimer > 0) {
                be.litTimer--;
                if (be.litTimer == 0) {
                    turnedOff = true;
                }
            }
        }
        if (turnedOff) {
            refreshLight(level, network);
        }

        // 2) 搬运
        int moved = transfer(level, network);
        if (moved > 0) {
            boolean turnedOn = false;
            for (BlockPos pos : network) {
                HotPipeBlockEntity be = pipeAt(level, pos);
                if (be != null) {
                    if (be.litTimer <= 0) {
                        turnedOn = true;
                    }
                    be.litTimer = LIT_TICKS;
                }
            }
            if (turnedOn) {
                refreshLight(level, network);
            }
        }
        return moved;
    }

    /** 让服务端光照引擎重新计算这些管道位置的动态发光（并会同步光照包给客户端）。 */
    private static void refreshLight(ServerLevel level, List<BlockPos> network) {
        var lightEngine = level.getLightEngine();
        for (BlockPos pos : network) {
            if (level.hasChunkAt(pos)) {
                lightEngine.checkBlock(pos);
            }
        }
    }

    // ------------------------------------------------------------------
    // 搬运逻辑
    // ------------------------------------------------------------------

    /** 只搬 3 种熔融金属（含对应流动变体，便于异常状态下也能识别）。 */
    public static boolean isMoltenMetal(Fluid fluid) {
        if (fluid == null) {
            return false;
        }
        return fluid == MineralFluids.MOLTEN_IRON.get()
                || fluid == MineralFluids.MOLTEN_IRON_FLOWING.get()
                || fluid == MineralFluids.MOLTEN_COPPER.get()
                || fluid == MineralFluids.MOLTEN_COPPER_FLOWING.get()
                || fluid == MineralFluids.MOLTEN_GOLD.get()
                || fluid == MineralFluids.MOLTEN_GOLD_FLOWING.get();
    }

    /** 网络搬运：按 guide §6.1 从相邻源罐抽、注入相邻汇罐，总量上限 HOT_PIPE_RATE/网络/tick。 */
    public static int transfer(ServerLevel level, List<BlockPos> network) {
        if (level == null || network == null || network.isEmpty()) {
            return 0;
        }
        int maxRate = rate();
        List<Endpoint> sources = new ArrayList<>();
        List<Endpoint> sinks = new ArrayList<>();
        collectEndpoints(level, network, sources, sinks);
        if (sources.isEmpty() || sinks.isEmpty()) {
            return 0;
        }
        // 模板保留源液的 components，报价/比对都按 isSameFluidSameComponents，避免把带组分的液体当不同液体或写坏 NBT。
        FluidStack template = pickFluid(sources, sinks);
        if (template == null) {
            return 0;
        }

        int moved = 0;
        for (Endpoint src : sources) {
            if (moved >= maxRate) {
                break;
            }
            FluidStack content = safeGetFluid(src.holder, src.tank);
            if (content == null || content.isEmpty() || !sameLiquid(content, template)) {
                continue;
            }
            try {
                if (!src.holder.canDrain(src.tank)) {
                    continue;
                }
                int remaining = maxRate - moved;
                int want = Math.min(remaining, content.getAmount());
                if (want <= 0) {
                    continue;
                }
                FluidStack simulatedDrain = src.holder.drain(src.tank, want, true);
                if (simulatedDrain == null || simulatedDrain.isEmpty() || !sameLiquid(simulatedDrain, template)) {
                    continue;
                }
                int available = Math.min(want, simulatedDrain.getAmount());
                for (Endpoint sink : sinks) {
                    if (available <= 0) {
                        break;
                    }
                    try {
                        FluidStack offer = drainedCopy(simulatedDrain, available);
                        if (!sink.holder.canFill(sink.tank, offer)) {
                            continue;
                        }
                        int simulated = sink.holder.fill(sink.tank, offer, true);
                        int accept = Math.min(available, Math.max(0, simulated));
                        if (accept <= 0) {
                            continue;
                        }
                        FluidStack drained = src.holder.drain(src.tank, accept, false);
                        if (drained == null || drained.isEmpty()) {
                            break;
                        }
                        if (!sameLiquid(drained, template)) {
                            // 异常实现：退回源罐，本 tick 不搬
                            safeFill(src.holder, src.tank, drained.copy());
                            continue;
                        }
                        int filled = sink.holder.fill(sink.tank, drained.copy(), false);
                        if (filled <= 0) {
                            safeFill(src.holder, src.tank, drained.copy());
                            continue;
                        }
                        if (filled < drained.getAmount()) {
                            safeFill(src.holder, src.tank, drained.copyWithAmount(drained.getAmount() - filled));
                        }
                        moved += filled;
                        available -= filled;
                    } catch (RuntimeException e) {
                        // 单个汇罐出错不影响其它汇/源
                    }
                }
            } catch (RuntimeException e) {
                // 单个源罐出错不影响其它源/汇
            }
        }
        return moved;
    }

    /** 选取本 tick 要搬的液体：按源罐顺序，第一个"存在可接受汇"的熔融金属；返回保留 components 的模板。 */
    private static FluidStack pickFluid(List<Endpoint> sources, List<Endpoint> sinks) {
        List<FluidStack> tried = new ArrayList<>();
        for (Endpoint src : sources) {
            FluidStack content = safeGetFluid(src.holder, src.tank);
            if (content == null || content.isEmpty()) {
                continue;
            }
            Fluid fluid = content.getFluid();
            if (!isMoltenMetal(fluid)) {
                continue;
            }
            FluidStack template = content.copyWithAmount(1);
            boolean alreadyTried = false;
            for (FluidStack triedTemplate : tried) {
                if (sameLiquid(triedTemplate, template)) {
                    alreadyTried = true;
                    break;
                }
            }
            if (alreadyTried) {
                continue;
            }
            tried.add(template);
            for (Endpoint sink : sinks) {
                if (accepts(sink.holder, sink.tank, template)) {
                    return template;
                }
            }
        }
        return null;
    }

    /** 同种液体（含 components）比较；任一为 null 视为不同。 */
    public static boolean sameLiquid(FluidStack a, FluidStack b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return false;
        }
        return FluidStack.isSameFluidSameComponents(a, b);
    }

    private static boolean accepts(FluidHolder holder, int tank, FluidStack template) {
        if (holder == null || template == null || template.isEmpty()) {
            return false;
        }
        try {
            FluidStack offer = template.copyWithAmount(1);
            if (!holder.canFill(tank, offer)) {
                return false;
            }
            return holder.fill(tank, offer, true) > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static void collectEndpoints(ServerLevel level, List<BlockPos> network, List<Endpoint> sources, List<Endpoint> sinks) {
        Set<BlockPos> visitedHolders = new HashSet<>();
        for (BlockPos pipe : network) {
            for (Direction direction : DIRECTIONS) {
                BlockPos neighbor = pipe.relative(direction);
                if (visitedHolders.contains(neighbor) || !level.hasChunkAt(neighbor)) {
                    continue;
                }
                BlockPos holderPos = neighbor.immutable();
                FluidHolder forcedSource = TEST_SOURCES.get(holderPos);
                if (forcedSource != null) {
                    visitedHolders.add(holderPos);
                    collectTanks(holderPos, forcedSource, sources, sinks, true);
                    continue;
                }
                FluidHolder forcedSink = TEST_SINKS.get(holderPos);
                if (forcedSink != null) {
                    visitedHolders.add(holderPos);
                    collectTanks(holderPos, forcedSink, sources, sinks, false);
                    continue;
                }
                BlockEntity be = level.getBlockEntity(neighbor);
                if (!(be instanceof FluidHolder holder)) {
                    continue;
                }
                visitedHolders.add(holderPos);
                collectTanks(holderPos, holder, sources, sinks, false);
            }
        }
    }

    /**
     * 扫描一个 holder 的罐：{@code forcedSource=true} 时全部按源处理（仍要求 canDrain 且含熔融金属），
     * 否则按真实规则：canDrain → 源（含熔融金属），canDrain==false → 汇候选。
     */
    private static void collectTanks(BlockPos holderPos, FluidHolder holder, List<Endpoint> sources, List<Endpoint> sinks, boolean forcedSource) {
        int tanks;
        try {
            tanks = holder.getTankCount();
        } catch (RuntimeException e) {
            return;
        }
        for (int tank = 0; tank < tanks; tank++) {
            try {
                if (holder.canDrain(tank)) {
                    FluidStack content = holder.getFluid(tank);
                    if (content != null && !content.isEmpty() && isMoltenMetal(content.getFluid())) {
                        sources.add(new Endpoint(holderPos, holder, tank));
                    }
                } else if (!forcedSource) {
                    // 汇候选；实际能否收由 canFill(熔融金属) 每次判定
                    sinks.add(new Endpoint(holderPos, holder, tank));
                }
            } catch (RuntimeException e) {
                // 跳过异常罐
            }
        }
    }

    private static FluidStack safeGetFluid(FluidHolder holder, int tank) {
        try {
            return holder.getFluid(tank);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int safeFill(FluidHolder holder, int tank, FluidStack stack) {
        try {
            return holder.fill(tank, stack, false);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static FluidStack drainedCopy(FluidStack like, int amount) {
        return like.copyWithAmount(amount);
    }

    // ------------------------------------------------------------------
    // 网络收集
    // ------------------------------------------------------------------

    /**
     * BFS 收集 {@code start} 所在的管道连通块（正交相邻的 HotPipeBlock）。
     * 超过 {@code maxLen} 根管道时返回 {@code null}（超长网络不工作）。
     */
    private static List<BlockPos> collectNetwork(ServerLevel level, BlockPos start, int maxLen) {
        if (level == null || start == null || !level.hasChunkAt(start)) {
            return null;
        }
        if (!(level.getBlockState(start).getBlock() instanceof HotPipeBlock)) {
            return null;
        }
        int limit = Math.max(1, maxLen);
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        BlockPos origin = start.immutable();
        seen.add(origin);
        queue.add(origin);
        while (!queue.isEmpty()) {
            BlockPos current = queue.poll();
            for (Direction direction : DIRECTIONS) {
                BlockPos neighbor = current.relative(direction);
                if (seen.contains(neighbor) || !level.hasChunkAt(neighbor)) {
                    continue;
                }
                if (!(level.getBlockState(neighbor).getBlock() instanceof HotPipeBlock)) {
                    continue;
                }
                if (seen.size() >= limit) {
                    // 再加入这根就超过最大管长
                    return null;
                }
                BlockPos immutable = neighbor.immutable();
                seen.add(immutable);
                queue.add(immutable);
            }
        }
        List<BlockPos> result = new ArrayList<>(seen);
        Collections.sort(result);
        return result;
    }

    private static HotPipeBlockEntity pipeAt(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) {
            return null;
        }
        return level.getBlockEntity(pos) instanceof HotPipeBlockEntity pipe ? pipe : null;
    }

    private static int rate() {
        try {
            return Math.max(1, MineralConfig.HOT_PIPE_RATE.get());
        } catch (RuntimeException e) {
            return 2000;
        }
    }

    private static int maxLength() {
        try {
            return Math.max(1, MineralConfig.HOT_PIPE_MAX_LENGTH.get());
        } catch (RuntimeException e) {
            return 64;
        }
    }

    // ------------------------------------------------------------------
    // 无头自测
    // ------------------------------------------------------------------

    /**
     * 自包含无头自测（不依赖其它模块的 BE）：从 {@code (x,y,z)} 起沿 +Z 放 3 根管道，在两端相邻空位注入
     * {@link TestFluidHolder} 源/汇，验证：6 向连接状态更新、严格单管 tick（非最小管不搬运）、
     * {@code HOT_PIPE_RATE}/t 限速、只搬 3 种熔融金属、不混液、点亮 20t 后熄灭、超长网络（> HOT_PIPE_MAX_LENGTH）
     * 不工作。所有放置的方块与注入点在结束时清理；断言失败抛 {@link AssertionError}。
     * 需要 (x,y,z) 周围约 {@code maxLen+8} 格沿 +Z、+X 为可放置空位（lead 的 MineralSelfTest 在 y+20 处调 runPipe，空间足够）。
     */
    public static void selfTest(ServerLevel level, int x, int y, int z) {
        if (level == null) {
            throw new AssertionError("level is null");
        }
        BlockPos p0 = new BlockPos(x, y, z);
        BlockPos p1 = p0.south();
        BlockPos p2 = p1.south();
        BlockPos srcPos = p0.north();
        BlockPos sinkPos = p2.south();
        List<BlockPos> placed = new ArrayList<>();
        clearTestHolders();
        try {
            placePipe(level, placed, p0);
            placePipe(level, placed, p1);
            placePipe(level, placed, p2);
            check(level.getBlockState(p0).getValue(HotPipeBlock.SOUTH), "p0 south should connect");
            check(!level.getBlockState(p0).getValue(HotPipeBlock.NORTH), "p0 north should stay open (air)");
            check(level.getBlockState(p1).getValue(HotPipeBlock.NORTH) && level.getBlockState(p1).getValue(HotPipeBlock.SOUTH),
                    "p1 should connect north and south");
            check(level.getBlockState(p2).getValue(HotPipeBlock.NORTH) && !level.getBlockState(p2).getValue(HotPipeBlock.SOUTH),
                    "p2 should connect north only");

            int rate = rate();
            TestFluidHolder src = new TestFluidHolder(new FluidStack(MineralFluids.MOLTEN_IRON.get(), 10000), true, 40000);
            TestFluidHolder sink = new TestFluidHolder(FluidStack.EMPTY, false, 40000);
            injectTestSource(srcPos, src);
            injectTestSink(sinkPos, sink);

            check(tickAt(level, p1) == 0 && src.getFluid(0).getAmount() == 10000,
                    "non-min pipe must not drive the network");
            int expectedFirst = Math.min(rate, 10000);
            int movedFirst = tickAt(level, p0);
            check(movedFirst == expectedFirst, "first tick moved " + movedFirst + " expected " + expectedFirst);
            check(sink.getFluid(0).getAmount() == expectedFirst, "sink should hold first tick amount");
            HotPipeBlockEntity be0 = pipeAt(level, p0);
            check(be0 != null && be0.isLit(), "pipe should be lit after a transfer");

            int guard = 0;
            while (!src.getFluid(0).isEmpty() && guard++ < 1000) {
                int moved = tickAt(level, p0);
                check(moved <= rate, "per-tick amount " + moved + " exceeds rate " + rate);
            }
            check(sink.getFluid(0).getAmount() == 10000, "sink total " + sink.getFluid(0).getAmount());
            check(sink.getFluid(0).getFluid() == MineralFluids.MOLTEN_IRON.get(), "sink fluid should be molten iron");
            check(tickAt(level, p0) == 0, "empty source must move nothing");

            for (int i = 0; i < LIT_TICKS; i++) {
                tickAt(level, p0);
            }
            check(be0 != null && !be0.isLit(), "pipe should turn off after " + LIT_TICKS + " ticks without transfer");

            // 不混液：汇已有铜，源是铁 → 不搬
            TestFluidHolder copperSink = new TestFluidHolder(new FluidStack(MineralFluids.MOLTEN_COPPER.get(), 1000), false, 40000);
            injectTestSink(sinkPos, copperSink);
            injectTestSource(srcPos, new TestFluidHolder(new FluidStack(MineralFluids.MOLTEN_IRON.get(), 1000), true, 10000));
            check(tickAt(level, p0) == 0 && copperSink.getFluid(0).getAmount() == 1000,
                    "iron must not be mixed into a copper-filled sink");

            // 非熔融金属（水）不搬
            injectTestSource(srcPos, new TestFluidHolder(new FluidStack(Fluids.WATER, 1000), true, 10000));
            TestFluidHolder emptySink = new TestFluidHolder(FluidStack.EMPTY, false, 40000);
            injectTestSink(sinkPos, emptySink);
            check(tickAt(level, p0) == 0 && emptySink.getFluid(0).isEmpty(), "water must not be moved by hot pipe");

            // 最大管长：maxLen+1 根 → 不工作；去掉一根（= maxLen）→ 工作
            int maxLen = maxLength();
            BlockPos longBase = new BlockPos(x, y, z + 6);
            List<BlockPos> longLine = new ArrayList<>();
            for (int i = 0; i <= maxLen; i++) {
                BlockPos pos = longBase.south(i);
                placePipe(level, placed, pos);
                longLine.add(pos);
            }
            TestFluidHolder longSrc = new TestFluidHolder(new FluidStack(MineralFluids.MOLTEN_GOLD.get(), 10000), true, 40000);
            TestFluidHolder longSink = new TestFluidHolder(FluidStack.EMPTY, false, 40000);
            injectTestSource(longBase.north(), longSrc);
            injectTestSink(longLine.get(longLine.size() - 1).south(), longSink);
            check(tickAt(level, longBase) == 0 && longSink.getFluid(0).isEmpty(),
                    "network longer than " + maxLen + " must not work");
            BlockPos removed = longLine.remove(longLine.size() - 1);
            level.setBlock(removed, Blocks.AIR.defaultBlockState(), 3);
            placed.remove(removed);
            injectTestSink(longLine.get(longLine.size() - 1).south(), longSink);
            int longMoved = tickAt(level, longBase);
            check(longMoved == Math.min(rate, 10000), "network of exactly " + maxLen + " pipes moved " + longMoved);
        } finally {
            for (BlockPos pos : placed) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
            clearTestHolders();
        }
    }

    private static void placePipe(ServerLevel level, List<BlockPos> placed, BlockPos pos) {
        level.setBlock(pos, HotPipeBlock.withConnections(MineralBlocks.HOT_PIPE.get().defaultBlockState(), level, pos), 3);
        placed.add(pos);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("pipe selfTest: " + message);
        }
    }

    /**
     * 仅无头自测用的内存 {@link FluidHolder}：单罐。{@code source=true} 时只出不进（canDrain=true），
     * 否则只进不出（canDrain=false，只接受与已有液体同种同 components 的液体）。
     * {@code PressSelfTest.runPipe} 可直接用它在 {@link #injectTestSource}/{@link #injectTestSink} 挂源/汇。
     */
    public static final class TestFluidHolder implements FluidHolder {
        private FluidStack fluid;
        private final boolean source;
        private final int capacity;

        public TestFluidHolder(FluidStack fluid, boolean source, int capacity) {
            this.fluid = fluid == null ? FluidStack.EMPTY : fluid.copy();
            this.source = source;
            this.capacity = Math.max(1, capacity);
        }

        @Override
        public int getTankCount() {
            return 1;
        }

        @Override
        public FluidStack getFluid(int tank) {
            return tank == 0 ? this.fluid : FluidStack.EMPTY;
        }

        @Override
        public int getCapacity(int tank) {
            return tank == 0 ? this.capacity : 0;
        }

        @Override
        public boolean canFill(int tank, FluidStack resource) {
            if (tank != 0 || this.source || resource == null || resource.isEmpty()) {
                return false;
            }
            if (this.fluid.isEmpty()) {
                return true;
            }
            return FluidStack.isSameFluidSameComponents(this.fluid, resource) && this.fluid.getAmount() < this.capacity;
        }

        @Override
        public int fill(int tank, FluidStack resource, boolean simulate) {
            if (!canFill(tank, resource)) {
                return 0;
            }
            int accept = Math.min(resource.getAmount(), this.capacity - this.fluid.getAmount());
            if (accept <= 0) {
                return 0;
            }
            if (!simulate) {
                this.fluid = this.fluid.isEmpty()
                        ? resource.copyWithAmount(accept)
                        : this.fluid.copyWithAmount(this.fluid.getAmount() + accept);
            }
            return accept;
        }

        @Override
        public boolean canDrain(int tank) {
            return this.source && tank == 0 && !this.fluid.isEmpty();
        }

        @Override
        public FluidStack drain(int tank, int maxDrain, boolean simulate) {
            if (!canDrain(tank) || maxDrain <= 0) {
                return FluidStack.EMPTY;
            }
            int amount = Math.min(maxDrain, this.fluid.getAmount());
            FluidStack out = this.fluid.copyWithAmount(amount);
            if (!simulate) {
                this.fluid = amount >= this.fluid.getAmount()
                        ? FluidStack.EMPTY
                        : this.fluid.copyWithAmount(this.fluid.getAmount() - amount);
            }
            return out;
        }
    }

    /** 一个相邻流体容器的某个罐：源或汇。 */
    private record Endpoint(BlockPos pos, FluidHolder holder, int tank) {
    }
}
