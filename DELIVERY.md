# 矿物工业（mineralindustry）1.0.0 — 初步完成交付记录

日期：2027-01-01
适用：Minecraft 1.21.11 / NeoForge 21.11.48

## 交付物

| 内容 | 路径 |
|---|---|
| 模组 jar | `build/out/mineralindustry-1.0.0.jar`（380,166 bytes，463 entries） |
| 已安装副本 | `E:\CKTools\.minecraft\versions\1.21.11-neoforge-21.11.48\mods\mineralindustry-1.0.0.jar`（与 build/out SHA256 一致） |
| 源码 | `src/main/java/com/toolkit/mineralindustry/` |
| 资源（贴图/模型/数据） | `src/main/resources/`，共 384 个资源文件 |
| 构建脚本 | `python tools\build.py` |
| 静态校验 | `python tools\validate.py` |
| 游戏内自测 | `python tools\launch_client_selftest.py`（自动复制存档、启动客户端、收集 `[MI_SELFTEST]`、清理现场） |
| 美术交接 | `README_assets.md`、`tools_assets/` |

## 实现范围（对照 IMPLEMENTATION_GUIDE_mineral_industry.md）

- 注册 35 个方块、53 个物品、3 种熔融流体（铁/铜/金，含桶与流体块）。
- 电弧炉：3×3（h=1，容量 10000 mB）与 5×5（h=2，容量 180000 mB）多方块、结构校验、配方/燃料/红石控制/液体仓/输出仓、菜单与数据槽。
- 流体计量：**1000 mB = 1 锭、9000 mB = 1 块、1 桶 = 10000 mB**；配方 `amount/metal/water`、机器读数（电弧炉/热管/压机导流槽/水槽/桶交互/拆炉掉桶）与矿脉产出估算全部按此单位，非流体量（EU、进度 tick、循环次数）不变。
- 压机：多方块、15 个压铸配方、模具（mold_base/mold_ingot/mold_block）、压力管道（hot_pipe）联动。
- 采矿机（borer）：前/后层多方块、9 格逐格开采、平移、铁轨/路基消耗、受阻检测、状态码、菜单快速移动。
- 世界生成：自定义采样器/特征、矿脉生成、勘探锤、指引提示。
- 美术资源：85 个物品/方块贴图 + 5 张叠加层，已通过 `tools/check_art.py`。

## 验证结果

- `python tools\build.py`：成功。
- `python tools\validate.py`：`PROBLEMS: 0` / `ALL STATIC CHECKS PASSED`（3 条可解释 WARNING：熔融桶注册在 `MineralFluids` 而校验脚本只扫 `MineralItems`；`arc_furnace_electrode` 与 `molten_*_flow` 贴图为 BER/流体动态使用；`prospector` 由专门分支检查）。
- 最终 jar 客户端实机自测（2027-01-01 19:12，单位 ×10 改造后）：`SUMMARY: 243 PASS, 0 FAIL; done=True`。
  - worldgen 全部通过（含新单位换算断言）
  - smeltery 21 passed / 0 failed
  - press 118 passed / 0 failed（含 1 桶=10000 mB=10 锭整机断言）
  - pipe-core 静默通过
  - press-pipe 5 passed / 0 failed
  - borer 86 passed / 0 failed
- 最终日志无 `mineralindustry` 相关 ERROR / `Couldn't load` / `Failed to`。

## 有意偏差

1. `arc_furnace_arc` 合成：指南总表为 12 件无序（铁板×4、铜板×2、铜棒×2、红石×4），但原版 shapeless 配方上限 9 个 ingredient，12 件无法加载。实现改为 9 件无序：铁板×4、铜板×2、铜棒×2、红石×1（仅红石 4→1，保留主材成本结构），`tools/validate.py` 期望表已同步并注明原因。
2. 自测入口：因"进入游戏验证可能因内存太大无法打开"，采用 `--quickPlaySingleplayer` 快速单人 + `-Dmineralindustry.selftest=1` 自动跑全量自测，自动退出并清理临时存档副本，不改动原存档。
3. 旧配置迁移：`config/mineralindustry-common.toml` 若保留旧默认值（fluidPerBlock=1000、hotPipeRate=200、moltenCapacity=4000 等）会覆盖新默认单位；删除或改名该配置文件让游戏重新生成，旧文件已备份为 `mineralindustry-common.toml.stale-1802`。

## 复现

```
cd E:\ATX AI Work\2026-12-31-12-22-16\mineralindustry
python tools\build.py
python tools\validate.py
python tools\launch_client_selftest.py
```

正常游玩：用启动器启动 `1.21.11-neoforge-21.11.48` 版本即可（mods 目录已放好本模组与 industry 依赖）。
