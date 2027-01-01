# 转盘钻头 Borer — 美术资源交付说明

多方块机器 **转盘钻头（borer）** 的全部美术资源：贴图、3D 方块/物品模型、blockstate、物品定义、GUI 素材、预览图与生成脚本。

> 设计要点（回应「不要做成一个大方块，正面是转盘钻头」）：整机是 3×3×2 的装甲机身，
> **四角做 45° 立体切角、上/下/前/后边缘全部倒角**，正面是一整块**凸出机身的旋转转盘钻头**：
> 5 叶螺旋刀翼（12 帧动画）+ 内/外齿圈 + 夹爪垫 + 中心导尖；顶面是铜管甲板 + 烟囱，
> 背面是控制核心与检修板。不是平面贴图的方块。

## 1. 目录结构

```
art/
  tex2.py         贴图生成（逐块像素画，调色板/像素工具 + 19 张贴图）
  geo.py          3D 造型生成：深度图 → 模型 JSON → 资源包 → 渲染预览 → 本 README
  gen_art.py      旧版正面/背面设计草稿（参考用，保留）
  pack/           ★ 资源包（datapack/resourcepack 结构，可直接放进 1.21.x 资源包）
    assets/mineralindustry/
      blockstates/borer_casing.json  borer_core.json  roadbed.json
      models/block/borer_casing_0..16.json  borer_core.json  roadbed.json
      models/item/borer_casing.json  borer_core.json  roadbed.json
                  borer_drill_steel.json  borer_drill_tungsten.json
      items/borer_casing.json  borer_core.json  roadbed.json
            borer_drill_steel.json  borer_drill_tungsten.json      (1.21.4+ item definition)
      textures/block/  borer_cutterhead.png (+.mcmeta)  borer_rear.png
                        borer_top.png  borer_bottom.png  borer_left.png  borer_right.png
                        borer_trim.png  borer_stack_side.png
                        borer_core_front.png  borer_core_side.png  borer_core_top.png
                        borer_roadbed.png
      textures/item/   borer_drill_steel.png  borer_drill_tungsten.png
      textures/gui/container/  borer.png  borer_arrow_empty.png  borer_arrow_full.png
                               borer_flame_empty.png  borer_flame_full.png
  preview/        预览图（见 §6）
  _wip/           中间调试脚本与过程图（可删）
```

## 2. 重新生成

```powershell
cd mineralindustry\art
python geo.py          # 贴图 → 模型 → pack/ → preview/ → README_assets.md
```

依赖：Python 3 + Pillow + numpy；GBK 控制台下中文日志可能乱码，重定向到文件看 `PYTHONIOENCODING=utf-8`。
全流程约 5 秒；渲染用自写 numpy 正交 z-buffer 光栅化（2× 超采样，最近邻采样贴图 + 面法线明暗 + 地面软阴影）。

## 3. 造型：怎么做到「不是大方块」

整机机空间：x 0..48（西→东）、y 0..48（下→上）、z 0..32（前→后），3×3×2 个 16³ 方块格。

| 部位 | 造型做法 |
|---|---|
| 机身剪影 | 体素雕刻（`geo._carved`）：四角沿整机深度做 **45° 立体切角 C1=6px**（前/后视图四角、顶/底视图四角、侧视图上下角同步收进去）；顶缘/底缘 C2=C3=4px、前缘/后缘 C4=4px 倒角 → 形成装甲倒角轮廓，不是完整立方体 |
| 正面转盘钻头 | `macro_front()`：中心圆盘 r≤20.4 **整体凸出机面 3.4~4.2px**（叶面随半径略收），5 条螺旋刀翼（sweep 0.98rad，翼脊凸、翼间深槽 0.6）、槽内硬质合金齿（3 圈×5 处小凸包）、内轮毂（±6.0）与外齿圈（r 20.4~24.1，12 齿，2.5~3.0）、机架环（r 24.1~29.2，+1.2）、4 个对角夹爪垫（+2.8）。正面最高点为中心导尖（+7.2）→ 侧看是一根凸出的转盘钻头 |
| 背面 | 后视贴图（检修板 / 格栅 / 铜管 / 红灯 / 警示条）做 0.5px 级浅浮雕；中央 (c=1,r=1,w=1) 格上叠装 **16×16 控制核心面**（屏幕、红 LED、铜拉杆、旋钮、按钮），核心高出后板 0.88px；顶后中央是烟囱（独立 16³ 格，`stack_quads` 叠在 part 10 上，伸出机顶） |
| 顶面 | 甲板浅浮雕（铜管、格栅、警示条）+ 四周低边缘；烟囱格子 16×16 |
| 左右侧面 | 左：护罩侧板/散热格栅/铜管/红灯/提耳/警示带；右：检修舱盖/油罐/液压杆/铜软管/散热槽 |
| 底面 | 横向肋条、接缝、中央轨道槽、后层驱动齿轮、前缘/后缘警示条（与路基贴合） |

动画：`borer_cutterhead.png` 为 48×576 竖向 12 帧（每帧 48×48），`.mcmeta` = `{"animation":{"frametime":2}}` → 每帧 2 tick，0.1s/帧，5 叶转盘每帧转 6°、10 帧回正（另 2 帧过渡）；第 0 帧即静帧。
正面贴图与 `macro_front` 同公式（r0=6.9, r1=20.4, sweep=0.98），所以转起来刀翼与浮雕始终对齐。

## 4. 资源约定

- **方块 `mineralindustry:borer_casing`**：`facing` ∈ north/east/south/west × `part` 0..16（17 个模型 `borer_casing_0..16`）。
  - part 编号：前层 w=0：`p = r*3 + c`（r=0 顶排..2 底排，c=0 正视左..2 右）→ 0..8；后层 w=1：`idx = r*3+c`，`p = 9 + idx - (1 if idx > 4 else 0)` → idx=4（即 r=1,c=1，背面中央）是**核心位**，由 `borer_core` 方块占位，后层其余 8 块为 part 9..16。
  - 模型内部坐标以**朝北（facing=north）**为基准，blockstate 用 `y` = 0/90/180/270 旋转；`borer_casing.json` 有 4×17=68 个 variant。
  - 每块模型面朝外露出、内部面剔除（同一整机各块之间无缝拼合，整机包围盒 48×48×32，正面钻头再前凸 ~7px、烟囱顶再高出 16px）。
- **方块 `mineralindustry:borer_core`**：`facing` 4 向；16³ 模型 = 背面控制面板（core_front，朝后）+ core_side/core_top + trim 底面；放置在后层中央格，与整机 `facing` 对齐。
- **方块 `mineralindustry:roadbed`**：`cube_all`，16×16 无缝路基贴图（3×3 拼接预览见 preview_roadbed.png）；实际机器为 3×3×2，机器贴地一层是 bottom 面，路基铺在机器下面。
- **物品**：`borer_casing`（block item，模型继承 `borer_casing_0`，即正面左下那块，自定义 display 旋转）、`borer_core`、`roadbed`、`borer_drill_steel`、`borer_drill_tungsten`（handheld）。1.21.4+ 的 `items/*.json` 使用 `minecraft:model` item definition。
- **GUI**：`borer.png` 256×256（左 176×196 为面板：深蓝钢框 + 标题槽 + 输入/输出/燃料槽 + 凹槽；右上进度箭头两帧 22×12、燃烧火苗两帧 10×12；右侧素材区）；槽位内底色/描边遵循 1.20 风格（凹槽内 24,24,28、上/左 50,50,54、下/右 235,235,235）。

## 5. 贴图清单（19）

| 文件 | 尺寸 | 用途 |
|---|---|---|
| borer_cutterhead.png (+mcmeta) | 48×576（12 帧 ×48×48） | 正面 3×3 旋转转盘钻头（动画） |
| borer_rear.png | 48×48 | 背面 3×3 |
| borer_top.png | 48×32 | 顶面 3 宽×2 深 |
| borer_bottom.png | 48×32 | 底面 3×2 |
| borer_left.png / borer_right.png | 32×48 | 西侧 / 东侧 |
| borer_trim.png | 16×16 | 切角/切面/核心底面 |
| borer_stack_side.png | 16×16 | 烟囱侧面 |
| borer_core_front.png | 16×16 | 控制核心面板（屏幕/红灯/拉杆/按钮） |
| borer_core_side.png / borer_core_top.png | 16×16 | 核心侧面 / 顶面 |
| borer_roadbed.png | 16×16 | 路基 |
| borer_drill_steel.png / borer_drill_tungsten.png | 16×16 | 钢钻头 / 钨钢钻头（物品） |
| borer.png | 256×256 | 机器 GUI |
| borer_arrow_empty/full.png | 22×12 | 进度箭头 |
| borer_flame_empty/full.png | 10×12 | 燃烧指示 |

## 6. 预览图（preview/）

| 文件 | 内容 |
|---|---|
| showcase.png | 组合体前/后 3/4 渲染（主预览） |
| preview_views.png | 六视图正交渲染（正/右/背/左/顶/底） |
| preview_roadbed.png | 路基 3×3 拼接 |
| preview_gui.png | GUI 背景 + 箭头/火苗/钻具图标 |
| preview_textures.png | 全部 19 张贴图一览 |
| palette.png | 调色板 |

## 7. 校验

- 模型：17 个 casing 模型 + core（+roadbed cube_all）；JSON 全部 `elements` 结构（每面 uv 均 0..16 归一化、rotation 未用，朝向统一按原版 `EnumFaceDirection` 面序 TL/BL/BR/TR）。
- 贴图：所有 PNG 尺寸与约定一致；`.mcmeta` 为帧动画（frametime=2）。
- 渲染自检：`assembled_scene()` 无孔洞、无明显错位（六视图 + 两张 3/4）；正面 5 叶螺旋 + 齿圈 + 夹爪垫可读，切角与倒角在 3/4 视角可见。
- 详细数值见 `python geo.py` 日志（元素数、各 part 元素数）。

## 8. 备注

- 用自定义方块模型做整机拼装：每个 part 的几何按整机连续面构造（面与面在整机坐标下对齐），所以 68 个 blockstate 变体的面看起来是一台连续机器而不是 18 个方块。
- 若后续改贴图，只需改 `tex2.py` 并重跑 `geo.py`（模型元素/UV 会随贴图尺寸约定自动适配 48×48、48×32、32×48、16×16）。
- 18 个方块格（17 casing + 1 core）中，`part` 4 号留给 core；`borer_casing_4.json` 仍会生成（备用/占位模型）。
