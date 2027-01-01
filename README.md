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
