# Mineral Industry 模块实现契约（所有 teammate 必读）

项目根：`E:\ATX AI Work\2026-12-31-12-22-16\mineralindustry`
唯一权威规格：`E:\ATX AI Work\2026-12-31-12-22-16\IMPLEMENTATION_GUIDE_mineral_industry.md`（先读自己模块的章节！数值、结构、GUI、状态文案、同步字段都以它为准）
美术资产规则：`E:\ATX AI Work\2026-12-31-12-22-16\mineralindustry\README_assets.md`；贴图已在 `src/main/resources/assets/mineralindustry/textures/**`（不要改贴图）。
Java 根：`src/main/java/com/toolkit/mineralindustry`；资源根：`src/main/resources`。
编译：`cd` 到项目根后运行 `C:\Users\10589\miniconda3\python.exe tools\build.py`（javac 用 JDK `C:\Users\10589\AppData\Roaming\.minecraft\runtime\java-runtime-delta\bin\javac.exe`，classpath 自动含 industry 1.0.0 与本机 MC 21.11.48；**不要运行 Minecraft 客户端/服务端**，内存不够，lead 统一处理）。javap 路径：`C:\Users\10589\AppData\Roaming\.minecraft\runtime\java-runtime-delta\bin\javap.exe`；MC 类 jar：`E:\CKTools\.minecraft\libraries\net\neoforged\minecraft-client-patched\21.11.48\minecraft-client-patched-21.11.48.jar`；industry 源码可参考 `E:\ATX AI Work\2026-12-31-12-22-16\industry\src\main\java\com\toolkit\industry\`（含 `energy/EnergyEndpoint.java`、`energy/EnergyEndpoints.java`、`energy/EnergyEndpointProxy.java`、`energy/FluidHolder.java`、菜单/BE/GUI 范例）。
当前脚手架（stub）已通过编译；你们覆盖自己名下的 stub 文件。**只改自己写入范围内的文件**，不要改别人的文件、不要改根包 `Mineral*.java`、不要改 `tools/`、不要改 png。

## 已固定的 lead API（不要改签名/名字）
- `MineralIndustryMod.MODID` = `mineralindustry`，`LOGGER`。
- `MineralConfig` 字段（`get()` 取值）：`VEIN_DENSITY_PERCENT`、`PROSPECTOR_SEARCH_RADIUS`、`PROSPECTOR_COOLDOWN_TICKS`、`SMELTERY_FLUID_PER_BLOCK`、`SMELTERY_MAX_WALL_HEIGHT`、`SMELTERY_POWER`、`SMELTERY_BUFFER`、`SMELTERY_PAUSE_ON_REDSTONE`、`SMELTERY_AUTO_PUSH_INTERVAL`、`SMELTERY_MAX_PUSH_PER_INTERVAL`、`SMELTERY_GANTRY_ENABLED`、`SMELTERY_ARC_ENABLED`、`HOT_PIPE_RATE`、`HOT_PIPE_MAX_LENGTH`、`PRESS_POWER`、`PRESS_BUFFER`、`PRESS_MOLTEN_CAPACITY`、`PRESS_WATER_CAPACITY`、`PRESS_PAUSE_ON_REDSTONE`、`PRESS_STEAM_PARTICLES`、`BORER_BASE_TICKS_PER_HARDNESS`、`BORER_MIN_TICKS_PER_BLOCK`、`BORER_MOVE_TICKS`、`BORER_PAUSE_ON_REDSTONE`、`BORER_HARDCORE_RAILS`。
- `MineralBlocks` 常量（字段=id 大写）：17 矿 `IRON_ORE_POOR/LIMONITE/HEMATITE/MAGNETITE`、`COPPER_ORE_MALACHITE/CHALCOPYRITE/CHALCOCITE/CUPRITE`、`GOLD_ORE_PLACER/ELECTRUM/CALAVERITE/NATIVE`、`COAL_ORE_LIGNITE/BITUMINOUS/ANTHRACITE/COKING`、`PYRITE_ORE`；`ARC_FURNACE_BASE/WALL/ARC/INPUT/OUTPUT/POWER`；`PRESS_CASING/POWER/LAUNDER/WATER/MOLD`；`HOT_PIPE`；`BORER_CASING/CORE`、`ROADBED`。
- `MineralItems` 常量：32 方块物品；`PROSPECTOR`、`BORER_DRILL_STEEL`、`BORER_DRILL_TUNGSTEN`；`{IRON,COPPER,GOLD}_{PLATE,ROD,GEAR}`；`MOLD_{BASE,INGOT,BLOCK,PLATE,ROD,GEAR}`。
- `MineralFluids`：`MOLTEN_IRON`/`MOLTEN_COPPER`/`MOLTEN_GOLD`（源流体）、`MOLTEN_IRON_FLOWING` 等、`MOLTEN_IRON_BUCKET` 等、`MOLTEN_IRON_BLOCK` 等。
- `MineralBlockEntities`：`ARC_FURNACE`、`ARC_FURNACE_PART`、`PRESS_POWER`、`PRESS_LAUNDER`、`PRESS_WATER`、`PRESS_MOLD`、`HOT_PIPE`、`BORER_CORE`。
- `MineralMenus`：`ARC_FURNACE`、`PRESS_POWER`、`BORER_CORE`。
- `MineralRecipes`：`ARC_SMELTING`、`PRESSING`；`recipe/ArcSmeltingRecipe`（`ingredient()/fluid()/amount()/ticks()/euPerTick()`）；`recipe/PressingRecipe`（`fluid()/metal()/water()/mold()/ticks()/euPerTick()/result()`，`mold()` 为 `Item`）。
- `MineralFeatures.VEIN`。
- `block/HorizontalFacingBlock`：4 向 facing 基类（`FACING` 继承自 `HorizontalDirectionalBlock`，默认 NORTH；子类构造器 `super(properties)`，必须实现 `protected MapCodec<? extends HorizontalFacingBlock> codec()`，用 `simpleCodec(X::new)`）。facing 模型约定：front 贴图在 `north`，blockstate 按 y 旋转（assets agent 负责 JSON）。
- `block/MoltenMetalBlock`（液体方块）。
- 协作接口（本契约定义）：
  - 熔融金属容量：`ArcFurnaceBlockEntity implements com.toolkit.industry.energy.FluidHolder`：`getTankCount()=1`（tank0=最底层金属液），`getFluid(0)`=底层 FluidStack（无则空），`getCapacity(0)`=内部总容量（足够大），`canFill(...)=false`，`canDrain(0)=true`，`fill(...)=0`，`drain(0,max,simulate)` 从底层抽并同步。`ArcFurnacePartBlockEntity` 在 **output 部件**时也 `implements FluidHolder`（其余部件不必），全部委托 `resolveCore()`；非 output/核心无效时返回 0/空/false。
  - `PressLaunderBlockEntity implements FluidHolder`：tank0 熔融金属，容量 `PRESS_MOLTEN_CAPACITY`，只收 3 种熔融金属（`MineralFluids.MOLTEN_*`），空或同种才收，`canDrain=false`，`fill` 饱和填充。`PressWaterBlockEntity implements FluidHolder`：tank0 水，容量 `PRESS_WATER_CAPACITY`，只收 `Fluids.WATER`，`canDrain=false`。
  - 高温管道只用 `FluidHolder` 接口 + `MineralBlocks.HOT_PIPE/ARC_FURNACE_OUTPUT/PRESS_LAUNDER` 判断相邻方块，不依赖 smeltery/press 具体 BE 类。
  - 能源：`ArcFurnaceBlockEntity implements EnergyEndpoint`（也可以 `implements Generator`，但 `Generator.getPullRequest()=0/acceptEnergy()=0` 默认；实现 `getEnergyStored/getMaxEnergyStored/getPullRequest/acceptEnergy` 即可）；`ArcFurnacePartBlockEntity` 实现 `EnergyEndpointProxy.resolveEndpoint()`，仅 power 部件返回 core；`PressPowerBlockEntity implements EnergyEndpoint`；`BorerCoreBlockEntity` 不需要能源接口。
- 自测契约（headless、服务端执行）：`selftest` 包下 `ArcSelfTest`、`PressSelfTest`、`BorerSelfTest`、`WorldgenSelfTest`（已在 stub 中）。
  - `WorldgenSelfTest.run(ServerLevel level, int x, int y, int z)`
  - `ArcSelfTest.run(ServerLevel level, int x, int y, int z)`
  - `PressSelfTest.run(ServerLevel level, int x, int y, int z)` 和 `PressSelfTest.runPipe(ServerLevel level, int x, int y, int z)`
  - `BorerSelfTest.run(ServerLevel level, int x, int y, int z)`
  - 触发：`MineralSelfTest`（lead）在 JVM `-Dmineralindustry.selftest=1` 时延迟 100 tick 依次调用：worldgen@(8,200,8)；smeltery@(8,160,8)；press@(28,160,8)；pipe@(28,180,8)；borer@(8,180,28)。测试区域约 x∈[-16..80], z∈[-16..80], y∈[130..220]，区块已强制加载；测试自己清空/搭建，不要依赖玩家或客户端；**不允许抛异常**（自测方法内部 try/catch 并把失败原因 log 出来）。日志统一 `MineralIndustryMod.LOGGER.info("[MI_SELFTEST] PASS <name>")` / `[MI_SELFTEST] FAIL <name>: <detail>`。
  - 自测内容是该模块的核心行为（至少：多方块结构识别/失效、配方与流体/能源逻辑、产物、状态文案键、GUI 数据槽范围、管道吞吐/方向/长度限制、掘进机 18 格结构/挖矿/移动/状态）。建议把结构搭在 y 较高的平整区域并手动 `level.setBlock`，然后直接调 BE 的 `tick`/公共方法若干次验证。用 `minecraft:stone`/`minecraft:air` 等原版方块填充。
- 翻译键约定（assets agent 会扫描所有 `Component.translatable("...")` 并补全 en_us/zh_cn；模块作者只用 `mineralindustry.*` 前缀）：
  - 状态/提示：`mineralindustry.message.<status>`（如 `idle`、`running`、`no_fuel`、`no_drill`、`no_rail`、`no_roadbed`、`obstructed`、`storage_full`、`invalid`、`no_power`、`no_water`、`no_metal`、`no_mold`、`paused_admin`、`unknown` 等，具体按 guide）。
  - GUI 标题：`mineralindustry.container.arc_furnace` / `press_power` / `borer_core`；通用 `mineralindustry.label.energy`/`fluid`/`water`/`mold`/`progress` 等。
  - 物品 tooltip：`mineralindustry.tooltip.*`。
  - 方块/物品/流体名由 assets agent 按 id 生成（`block.mineralindustry.<id>`、`item.mineralindustry.<id>`、`fluid_type.mineralindustry.<id>`、`itemGroup.mineralindustry`），模块代码不要硬编码名称。

## 文件所有权（写范围）
| 模块 | 负责人 | 文件 |
|---|---|---|
| worldgen | worldgen | `worldgen/**`（含 `VeinFeature`、`VeinTable`、`VeinSampler`、`VeinPlacement` 等）、`item/ProspectorItem.java`、`selftest/WorldgenSelfTest.java` |
| smeltery | smeltery | `block/ArcFurnaceArcBlock.java`、`block/ArcFurnaceInputBlock.java`、`block/ArcFurnaceOutputBlock.java`、`block/ArcFurnacePowerBlock.java`、`block/ArcFurnaceBlockEntity.java`、`block/ArcFurnacePartBlockEntity.java`、`menu/ArcFurnaceMenu.java`、`client/ArcFurnaceScreen.java`、`client/ArcFurnaceRenderer.java`、`selftest/ArcSelfTest.java` |
| press | press | `block/PressPowerBlock.java`、`block/PressWaterBlock.java`、`block/PressMoldBlock.java`、`block/PressLaunderBlock.java`、`block/PressPowerBlockEntity.java`、`block/PressWaterBlockEntity.java`、`block/PressMoldBlockEntity.java`、`block/PressLaunderBlockEntity.java`、`menu/PressPowerMenu.java`、`client/PressPowerScreen.java`、`selftest/PressSelfTest.java` |
| pipe | pipe | `block/HotPipeBlock.java`、`block/HotPipeBlockEntity.java` |
| borer | borer | `block/BorerCoreBlock.java`、`block/BorerCasingBlock.java`、`block/BorerCoreBlockEntity.java`、`item/BorerDrillItem.java`、`menu/BorerCoreMenu.java`、`client/BorerCoreScreen.java`、`selftest/BorerSelfTest.java` |
| assets | assets | `src/main/resources/**` 下除已有 png 外的全部 JSON（blockstates、models/block、models/item、items、lang、loot_table、tags、recipes、worldgen、neoforge/biome_modifier）——不要动 java、不要动 png |
| lead | lead | 根包、`tools`、启动脚本、最终整合与静态校验 |

## 各模块要点（细则以 guide 为准，这里只是分工提示）
### worldgen
- guide §3（原版矿保留 30% 的 biome_modifier、矿脉表 17 种参数、VeinSampler/VeinFeature、勘探镐、深层/下界？以 guide 表为准）、§2.2 `prospector`。
- 矿脉数据用 Java 静态表 `VeinTable.ALL`；放置用自定义 `VeinFeature`（`MineralFeatures.VEIN`）；`MineralBlocks` 的 17 个矿脉方块即矿脉方块。`ProspectorItem`：`use` 冷却与消息（键 `mineralindustry.message.prospector_*`），用 `VeinSampler.nearestVein` 按 guide 规则输出方向/距离/深度/类型。需要给 assets agent 提供你新增的翻译键。
- 自测：矿脉确定性（同 seed 两次取样一致）、最近矿脉距离正确性（用固定 seed 与公式核对）、`VeinTable` 数量/范围/总概率、放置函数在测试区域生成方块且只替换石头/深板岩等到矿脉方块（可构造坐标点直接调 `place` 或手动生成）。
### smeltery（电弧冶炼炉）
- guide §5（结构 n=3/5 + 外圈炉壁 h 层 + 顶部敞口；`arc_furnace_arc` 唯一且在环最顶层；`base` 底座；内部空气）、§5 的配方/输入队列 9 格、燃料、EU、分层液体、自动推液到相邻输出、GUI 布局与 `ContainerData` 字段、状态机（`IDLE`/`NO_FUEL`/`NO_INPUT`/`NO_SPACE`/`PAUSED`? 以 guide 为准）。
- `ArcFurnaceBlockEntity` 核心逻辑 + `ArcFurnacePartBlockEntity`（input/output/power 代理：核心校验、右键交互、能量/流体/输入队列转发、`resolveCore()`）。`ArcFurnaceArcBlock` 右键打开菜单；`ArcFurnaceInputBlock` 右键把手中可熔物品入队；`ArcFurnaceOutputBlock` 右键抽出金属液桶（若有）或提示；`ArcFurnacePowerBlock` 只作能量端口。
- BER `ArcFurnaceRenderer`：实现 `BlockEntityRenderer`（先完成最小方块模型渲染即可；gantry 电极杆可做简单长方体）。GUI `ArcFurnaceScreen`：按 guide 176x166 布局（用已有 `textures/gui/container/arc_furnace.png` 等）。`@EventBusSubscriber(modid = MineralIndustryMod.MODID, value = Dist.CLIENT)` 注册 `RegisterMenuScreensEvent`。
- 自测：3x3 与 5x5 结构识别（正确/缺块/多 arc/非顶层 arc/内部有方块 → INVALID）；加料→电弧熔炼→产出对应金属液 mB；耗电与红石暂停；输入队列可混金属、出液按完成顺序分层；输出口桶抽取/管道接口（`FluidHolder`）；GUI 数据槽。
### press（冲压机）
- guide §6.2（2x2x2 结构、facing、主控=press_power、导流槽唯一进液口、水、模具、输出、状态机、GUI 176x166、`ContainerData` 字段）。
- `PressPowerBlockEntity` 负责结构校验 + 配方匹配（`PressingRecipe`：金属液类型、金属 mB、水 mB、模具、产物、ticks、eu/t）+ 产物输出 + 自动从导流槽抽液；`PressLaunderBlockEntity` 有 FluidHolder 和右键桶/管接口；`PressWaterBlockEntity` 桶加水；`PressMoldBlockEntity` 装/换/取模具容器。各部件通过结构校验找主控（可参照 industry 的 `MachinePartBlockEntity` 或主控扫描）。
- 自测：结构正确/错误；launder 注液（同种可、不同种拒绝、canDrain=false）；水注入；模具槽只收 `mold_*`；冲压流程消耗液体/水/电并产出 `{metal}_{plate,rod,gear}`（配方见 guide：铁/铜/金 → 板/棒/齿轮对应的模具与金属量、水、tick、EU）；产物槽满/断电/缺液状态。
### pipe（高温管道）
- guide §6.1：6 向连接（blockstate `north/east/south/west/up/down`；相邻同类管道/`arc_furnace_output`/`press_launder` 才连）、`HotPipeBlockEntity` 网络 tick、只搬 3 种熔融金属、吞吐 `hotPipeRate`、最大长度 `hotPipeMaxLength`、源=出料口可抽、汇=导流槽可注、直连也生效（无需管道）。
- `HotPipeBlock` 需 `createBlockStateDefinition` 加 6 个 `BooleanProperty`（`BlockStateProperties.NORTH/EAST/SOUTH/WEST/UP/DOWN`），`getStateForPlacement` 按邻居设置，`updateShape` 更新连接。需要给 assets agent 提供 blockstate 键（6 bool）与 multipart 模型约定：模型可只做中心 cube（`hot_pipe.png`），blockstate 用 multipart 6 个臂 + 中心；assets 负责。
- 自测：连接状态更新；管道网络从 source 到 sink 的传输速率/种类/长度上限；直连 source→sink；不同种液体不混；无源/无汇不传。
### borer（掘进采矿机）
- guide §6.3：18 格结构（后层 3x3：中心 `borer_core` + 8 `borer_casing`，前层 9 `borer_casing`，facing 水平）、27 格产物仓、4 槽（钻头/燃料/铁轨/路基）、挖前层 9 格（虚拟镐、不吃时运、液/机器/结构/超硬阻挡、`borer_blocked` 标签、tick=`max(minTicks, ceil(hardness*baseTicksPerHardness/drill.speed))`）、phase1 前进（需铁轨槽/路基槽、铺 rail/roadbed、旧后层清空、核心数据搬到 C'、外壳保留）、钻头耐久、状态机（`IDLE/NO_FUEL/NO_DRILL/OBSTRUCTED/STORAGE_FULL/NO_RAIL/NO_ROADBED/INVALID/...` 按 guide）、GUI 176x196 与 `ContainerData` 字段、红石暂停、钻头物品 `BorerDrillItem(maxHardness, speed)` 已注册（`BORER_DRILL_STEEL`/`BORER_DRILL_TUNGSTEN` 来自 `MineralItems`）。
- 自测：结构校验（18 格各种错误）；挖 9 格石/矿并进产物仓；缺燃料/缺钻头/阻挡/仓满状态；一次完整 phase1 移动（移到 C'、核心数据迁移、旧后层清空、铁轨/路基铺设与消耗）；钻头耐久到上限清槽；红石暂停。测试可用 `minecraft:stone`、`minecraft:iron_ore` 等原版方块。
### assets（JSON/资源）
- 依据 guide §3.4 worldgen JSON、§5/§6 block models/blockstates、§7 配方、§8 掉落/标签/lang 生成全部 JSON。已存在：全部 png（block/item/gui/overlay/font?）、已有 `README_assets.md` 约定贴图命名。
- blockstates：`facing` 方块 front 在 north（y=0/90/180/270）；`arc_furnace_wall` 用 `"render_type": "minecraft:translucent"` 的 model；`hot_pipe` 6 bool multipart（中心 cube + 6 臂，贴图 `hot_pipe.png`；臂可复用同贴图不同元素尺寸：中心 [4,4,4]-[12,12,12]，north 臂 [4,4,0]-[12,12,4] 等）；`borer_casing`/`borer_core`/`press_*` 按 README 贴图命名对应 front/side/top/bottom。
- items：`assets/mineralindustry/items/<id>.json`（1.21.11 item definition 格式：`{"model":{"type":"minecraft:model","model":"mineralindustry:item/<id>"}}`；方块物品由 blockstate 模型自动？——所有 32 方块物品也要有 items json 或使用 `minecraft:block` 的 parent 模型？稳妥做法：每个物品写 items/<id>.json 指向 `mineralindustry:block/<id>`（方块）或 `mineralindustry:item/<id>`（普通物品）；参考 industry 的 items 目录）。先看 industry 的 `assets/industry/items/*.json` 与 `models/item/*.json` 格式照抄。
- lang：`en_us.json`/`zh_cn.json` 覆盖 block/item/fluid_type/fluid?/itemGroup/container/tooltip/message 全部键（中文名按 guide 与设计稿；英文自拟合理名）。**扫描全部 java 里的 `Component.translatable("mineralindustry.` 键补全**（脚本可放 `tools/` 你自己目录外的临时文件？用项目根 `tools/gen_lang.py` 不行——tools 归 lead；请写到 `src/main/resources` 之外的临时路径或直接在 `mineralindustry/tools_assets/` 下，勿动 lead 的 tools）。
- recipes：按 guide §7 全部配方（工作台/冲压/电弧）；`type` 用 `mineralindustry:arc_smelting`、`mineralindustry:pressing`，字段名匹配 `ArcSmeltingRecipe`/`PressingRecipe`（`ingredient`/`fluid`/`amount`/`ticks`/`eu_per_tick`；`fluid`/`metal`/`water`/`mold`/`result`/`ticks`/`eu_per_tick`）。注意 `result` 是 `ItemStack` codec 形式（`{"id":"...","count":1}`）。
- loot_table：32 实心方块；矿脉掉自身（`requiresCorrectToolForDrops`），`pyrite_ore` 掉 `industry:sulfur_dust` 1 + 50% 额外 1；机器掉自身。
- tags：`data/minecraft/tags/block/mineable/pickaxe.json`（`replace:false`，自己的全部实心方块 id）、`data/minecraft/tags/block/needs_stone_tool.json`、`needs_iron_tool.json`、`data/mineralindustry/tags/block/borer_blocked.json`（自己机器/结构方块 + industry 机器/结构类方块实际 id，查 industry 的 tags 或 guide）。
- worldgen JSON：`data/mineralindustry/neoforge/biome_modifier/remove_vanilla_ores.json`、`add_veins.json`（或 guide 命名）、`data/mineralindustry/worldgen/configured_feature/veins.json`（`type: mineralindustry:vein`，config `{}`）、`placed_feature/veins.json`（`feature`、`placement` count:1 等按 guide）。worldgen agent 若调整 id 会消息你/lead。
- 校验：自己写 JSON 语法校验（Python json.load 全部文件）；核对每个 blockstate/model 引用的贴图存在；每个 items json 的 model 存在；lang 键与 java 扫描一致。

## 流程
1. 读本契约 + guide 对应章节 + 参考 industry 源码；2. claim 自己的共享任务；3. 实现（覆盖 stub）；4. 编译 `tools/build.py` 到大体通过（别人未完成导致的错误忽略但记录，自己文件零错误）；5. 完成自测代码（自测随模块一起写，不需你运行游戏）；6. 如发现契约/接口需调整，先消息 lead（不要擅自改 lead 文件或别人文件）；7. 任务完成标记 + 给 lead 发简短汇报：改了哪些文件、关键实现决策、未完成/风险点、暴露给 assets agent 的新翻译键/JSON 约定。
