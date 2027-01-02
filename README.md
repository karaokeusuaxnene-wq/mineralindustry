# 矿物工业 (Mineral Industry)

Minecraft **1.21.11 / NeoForge 21.11.48** 的工业向附属模组（mod id: `mineralindustry`），依赖 [industrial-toolkit](https://github.com/karaokeusuaxnene-wq/industrial-toolkit)（工业动力 `industry`）。

巨型矿脉、电弧冶炼炉、高温管道、冲压机与掘进采矿机。

## 内容概览

- **35 个方块、53 个物品、3 种熔融流体**（铁 / 铜 / 金，含桶与流体方块）
- **矿脉世界生成**：12 条金属矿脉（铁、铜、金共 12 种矿石变体），配合勘探锤使用
- **电弧冶炼炉**：3×3（h=1，容量 10000 mB）与 5×5（h=2，容量 180000 mB）多方块，配方/燃料/红石控制/液体仓/输出仓，支持层状液体存储
- **高温管道**：把熔融金属从冶炼炉输送到下游机器
- **冲压机**：导流槽、水槽、模具（锭/块/板/棒/齿轮）与压力管道联动，共 15 个压铸配方
- **掘进采矿机（borer）**：前/后层多方块、9 格逐格开采、自动平移、铁轨/路基消耗、受阻检测

### 流体单位约定

**1000 mB = 1 锭，9000 mB = 1 块，1 桶 = 10000 mB。**

配方 `amount / metal / water`、机器读数（电弧炉 / 热管 / 压机导流槽 / 水槽 / 桶交互 / 拆炉掉桶）与矿脉产出估算全部按此单位；非流体量（EU、进度 tick、循环次数）不变。旧配置文件中若保留 `fluidPerBlock=1000`、`hotPipeRate=200` 等旧默认值会覆盖新单位，请删除或更新 `config/mineralindustry-common.toml` 让游戏重新生成。

## 安装

1. 需要 Minecraft 1.21.11 与 NeoForge 21.11.48。
2. 把 `mods/mineralindustry-1.0.0.jar` 和依赖 `industry-1.0.0.jar`（industrial-toolkit 构建产物）放入实例的 `mods/` 目录。
3. 启动游戏即可。

预构建 jar 位于 `mods/mineralindustry-1.0.0.jar`（380,166 bytes，463 entries）。

## 构建（无需 Gradle）

```powershell
python tools\build.py      # 用本机 JDK 21 + Minecraft/NeoForge patched jar 编译打包到 build/out/
python tools\validate.py   # 静态验收：注册 id / 配方 / 模型 / 掉落 / 世界生成等
python tools\launch_client_selftest.py   # 实机自测：自动复制存档、启动客户端、收集 [MI_SELFTEST]、清理现场
```

`tools/build.py` 顶部有本机路径常量（作者机器上的 Minecraft 实例目录 / JDK），换机器按注释修改即可。脚本不含第三方构建依赖。

## 验证结果

- `tools/validate.py`：`PROBLEMS: 0` / `ALL STATIC CHECKS PASSED`（3 条可解释 WARNING）
- 客户端实机自测（2027-01-01）：**243 PASS, 0 FAIL**（worldgen 全过、smeltery 21/0、press 118/0、press-pipe 5/0、borer 86/0）

## 文档

- `DELIVERY.md`：交付记录、验证结果与有意偏差
- `AGENT_CONTRACT.md`：开发约定
- `README_assets.md`：美术资源说明

## 许可

MIT（见 `neoforge.mods.toml`）。

## 掘进采矿机改为「单物品整机」（2027-01-01 晚）

- `mineralindustry:borer_core` 物品改名为 **掘进采矿机**：右键地面一次性摆出 3 宽 × 3 高 × 2 深（18 格）整机，正面为 3×3 钻头面；空间不足提示 `mineralindustry.message.borer_no_space` 且不消耗。
- 整机锚点 = 后层底部正中（放在地面/铁轨上），朝向 = 玩家水平面向的方向；18 格全部为 `borer_casing`，后层中心为 `borer_core`（核心）。
- 挖任意一格（核心或外壳）→ 整机拆掉并在被挖处掉出 1 个掘进采矿机（创造不掉）；4 槽消耗品 + 27 格产物仓内容物一起掉出。
- 右键任意一格（含外壳）→ 打开主控界面（`BorerCasingBlock.useWithoutItem`）。
- `borer_casing` 不再有物品、配方、掉落表；`borer_core` 掉落表也移除（掉落由 `BorerStructure.dismantle` 代码给出），两者方块均为 `noLootTable()`。
- 新增 `block/BorerStructure.java`、`item/BorerPlacerItem.java`；`BorerSelfTest` 增加 `borer/place-dismantle`（单物品摆放 18 格 / 任意格反查核心 / 空间不足 / 拆除掉 1 个物品与内容物）。
- 已通过 `tools/build.py` 与 `tools/validate.py`（0 problems）；实机自测因内存未跑完，待有内存后再验证。

## 新美术资源合入 + 掘进机 GUI 修复（2027-01-01 深夜）

- 来源：`E:/ATX AI Work\2026-12-31-11-34-39\mineralindustry\art`（DSH 会话产出的「转盘钻头」资源包；已整包复制到本工程 `mineralindustry/art/` 保留生成脚本与预览）。
- **GUI 错位根因**：旧 `textures/gui/container/borer.png` 是 176×196，而 `BorerCoreScreen` 用 `256×256` 纹理尺寸绘制 → 贴图被按 256 画布拉伸 1.45 倍，视觉槽位与实际槽位错位、物品栏标签压到格子上。
  - 新包 `borer.png` 是 **256×256** 画布（左上 176×196 面板 + 右侧素材区），槽位坐标与 `BorerCoreMenu` 常量完全一致（4 槽 20/44/96/120,18；产物 8,48；背包 8,112；快捷栏 8,170；箭头 68,22；火苗 46,38）。
  - `BorerCoreScreen` 改用新包的 `borer_arrow_empty/full.png` 与 `borer_flame_empty/full.png`：先画空底，再按进度/燃烧时间裁剪叠加满图。
- **整机外观**：`borer_casing` 新增 `part` 属性（0..16），对应新包的 17 个整机拼装模型 `borer_casing_0..16` + `borer_core`（68 个 blockstate variants）；`BorerCasingBlock` 加 `PART = IntegerProperty(0..16)`。
  - `BorerStructure.partFor(forward, side, height)`：前层（钻头面 forward=1，w=0）part 0..8；后层（核心层 forward=0，w=1，中心为核心位）part 9..16；`r=2-height, c=side+1`。
  - `BorerStructure.place` 摆放时直接写入正确 part；`BorerCoreBlockEntity.tick` 对有效结构调用 `syncParts` 自动校正旧存档/旧搭建/平移后的 part；`performMove` 平移时重算新前层 9 格与新后层 8 格的 part。
  - 旧的整块模型 `borer_casing.json` 与 `borer_casing_*` 旧贴图、`roadbed.png` 已删除；物品/模型/方块状态全部改用新包：`borer_core`（核心 16³ 模型 + 后置控制面板）、`roadbed`（`borer_roadbed` 贴图）、钻头物品模型。
  - `items/borer_casing.json`、`models/item/borer_casing.json` 未拷入（外壳无物品，单物品整机仍是 `borer_core`）。
- 校验：`tools/build.py` 通过（518,822 字节）；`tools/validate.py` 0 problems；新 jar 已覆盖同步 `mods/` 与实例 `mods/`。本轮仍未启动游戏实机验证。

## 掘进机底部白斑修复 + 平移滑动动画（2027-01-01 23:20）

- **正下方「虚空」/白斑**：新美术 `borer_cutterhead.png`（48×576 12 帧）与 `borer_rear.png` 的四角有 alpha=0 像素（圆形倒角裁切），模型未声明 `render_type`，solid 渲染把透明像素的白色 RGB 直接画出来 → 底部/边角出现白色空洞。处理：
  1. 把所有 transparent 像素改成深色不透明（RGB 12,15,20，alpha 255），重刷 PNG；
  2. 所有 `borer_casing_0..16` 与 `borer_core` 模型加 `"render_type": "minecraft:cutout"`；
  3. 模型底部 4px 切角倒角（下缘内凹）会让机身看起来离地：把所有整机模型元素整体下沉 4px（`from/to.y -= 4.0`），外轮廓直接贴地；`borer_core` 物品图标改用未下沉的 `models/item/borer_core_icon.json`，保持背包图标居中。
- **前进由瞬移改为平滑滑动**：
  - `BorerCoreBlock` / `BorerCasingBlock` 新增 `moving` 布尔属性；`borer_casing.json` 136 variants、`borer_core.json` 8 variants（moving=true 指向空模型 `borer_hidden.json`）。
  - 平移开始（phase 1 第 1 tick）服务器把 18 格切到 `moving=true`（真实方块隐藏），并同步 `MoveAnim` 进度；新增 `client/BorerCoreRenderer` BER 挂在主控上，用 `submitBlock` 把 18 格整机模型按进度从旧位平移 1 格画出；每 tick `moveAnimProgress = progress / moveTicks` 同步给客户端，所以红石暂停时动画冻结在半路，继续后接着滑。
  - 平移结束 `performMove` 一次性落位并恢复 `moving=false`；`BorerStructure.syncParts` 每 tick 会清掉残留的 moving（旧存档/中断恢复），并负责 part 校正。
  - 移动开始后（`moving=true`）不再中途因缺燃料/缺铁轨/红石而停下（只检查「开始平移」那一刻），避免方块卡在隐藏态；红石暂停仍按原逻辑在 tick 开头拦截（暂停时不动、可恢复）。
- 构建：`tools/build.py` 通过（528,189 字节）；`tools/validate.py` 0 problems；jar 已同步到 `mods/` 与实例 `mods/`（SHA-256 `a7105ad1…dc5f`）。按用户要求未启动游戏实机验证。

## 掘进机修复：透明贴图还原、去下沉、底裙接地、getUpdatePacket 同步动画（2027-01-01 23:50）

- **顶部透出体外（绿色天光缝隙）+ 黑角**：上一轮把全部 `borer_casing_0..16` / `borer_core` 模型整体下沉 4px，导致顶行离地顶不到天花板（上缘露出 4px 空隙看到外面地形），同时把 `borer_cutterhead.png` / `borer_rear.png` 的透明像素填成近黑色，角落出现黑斑。已**还原模型几何与原始美术逐元素一致**（y 0..16，与 `art/pack` 原始输出比对相同），贴图恢复原始 alpha，只保留 `render_type: cutout`（透明角真正透明）。
- **底部切角导致的接地缝隙**：给底排 6 个外壳（part 6/7/8/14/15/16）追加一块 `[-0.05, -0.05, -0.05]..[16.05, 4, 16.05]` 的**底裙**（`#trim` 贴图），封死 45° 下切角，机器底边直接贴地。
- **补 `particle` 贴图引用**：所有 18 个 borer 模型加 `"particle": "mineralindustry:block/borer_trim"`，消除日志 `Missing texture references ... particle` 警告。
- **前进仍像瞬移的真正原因**：`BlockEntity.getUpdatePacket()` 原版默认返回 `null`，`ChunkHolder.broadcastBlockEntity` 拿到 null 什么都不发 → 客户端永远收不到 `MoveAnim` 进度，BER 一直把机器画在旧位置，10 tick 后 `performMove` 一次性写新方块 = 看起来瞬移。已在 `BorerCoreBlockEntity` 覆写 `getUpdatePacket()` 返回 `ClientboundBlockEntityDataPacket.create(this)`。
- 运动节奏（按设计不变）：挖完前方 3×3 → 滑 1 格（`moveTicks` 默认 10 tick = 0.5s，可在 `config/mineralindustry-common.toml` 调大）→ 再挖 → 再滑。
- `tools/build.py` 通过（528,337 字节）；`tools/validate.py` 0 problems；jar 已同步 `mods/` 与实例 `mods/`。

## 掘进机「透视」修复：noOcclusion + 透明角回填金属板（2027-01-02 00:06）

- **透视根因（主因）**：`BORER_CASING` / `BORER_CORE` 注册时没有 `.noOcclusion()`。模型不是完整立方体（四角切角、正面转盘外凸、表面凹凸），而方块默认 `canOcclude = true` → 相邻方块朝向机器的那一面被面剔除，只要机器模型轮廓有缺口/透明处，就直接看到方块内部与背后（"旁边的方块直接透视"）。已在 `MineralBlocks` 给两种方块加 `.noOcclusion()`。
- **透明角回填**：`borer_cutterhead.png`（12 帧 48×48）与前/后板 `borer_rear.png` 的四角原本是 alpha=0（圆盘/圆角外），`cutout` 下就是真实破洞。已用 `borer_trim` 的深蓝钢板贴图按 16×16 平铺回填这些像素（不透明），正面 3×3 外圈与背面圆角变成平整金属板，不再穿透。
- `tools/build.py` 通过（528,789 字节，含 noOcclusion）；`tools/validate.py` 0 problems；jar 已同步 `mods/` 与实例 `mods/`（SHA-256 `f87551d3…2685`）。运动滑动动画上一轮 `getUpdatePacket` 修复已生效（用户确认运动问题解决）。

## 小修：物品模型 borer_core 缺失 particle 引用（2027-01-02 12:10）

- 日志 `Missing texture references in model mineralindustry:item/borer_core: particle`：物品图标模型 `models/item/borer_core_icon.json`（`borer_core.json` 的 parent）缺少 `particle` 贴图键。已补 `"particle": "mineralindustry:block/borer_trim"`。

## 小修：物品模型 borer_core 缺失 particle 引用（2027-01-02 12:10）

- 日志 `Missing texture references in model mineralindustry:item/borer_core: particle`：物品图标模型 `models/item/borer_core_icon.json`（`borer_core.json` 的 parent）缺少 `particle` 贴图键。已补 `"particle": "mineralindustry:block/borer_trim"`。
