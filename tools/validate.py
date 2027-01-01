# -*- coding: utf-8 -*-
"""矿物工业模组静态验收脚本（不启动游戏）。

校验：注册 id 与资源/数据包的一致性、配方数量与数值（对照指南 §6.3/§7/§9/§10）、
方块 state/model/贴图引用、掉落表、标签、世界生成、燃料数据映射、语言键。
用法: python tools/validate.py [--verbose]
"""
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "src", "main")
JAVA = os.path.join(SRC, "java", "com", "toolkit", "mineralindustry")
ASSETS = os.path.join(SRC, "resources", "assets", "mineralindustry")
DATA = os.path.join(SRC, "resources", "data")
NS = "mineralindustry"
VERBOSE = "--verbose" in sys.argv

problems = []
warnings = []


def err(msg):
    problems.append(msg)


def warn(msg):
    warnings.append(msg)


def load_json(path):
    try:
        with open(path, "r", encoding="utf-8") as f:
            return json.load(f)
    except Exception as e:
        err("JSON 解析失败 %s: %s" % (os.path.relpath(path, ROOT), e))
        return None


ORES_IRON = ["iron_ore_poor", "iron_ore_limonite", "iron_ore_hematite", "iron_ore_magnetite"]
ORES_COPPER = ["copper_ore_malachite", "copper_ore_chalcopyrite", "copper_ore_chalcocite", "copper_ore_cuprite"]
ORES_GOLD = ["gold_ore_placer", "gold_ore_electrum", "gold_ore_calaverite", "gold_ore_native"]
ORES_COAL = ["coal_ore_lignite", "coal_ore_bituminous", "coal_ore_anthracite", "coal_ore_coking"]
ORE_BLOCKS = ORES_IRON + ORES_COPPER + ORES_GOLD + ORES_COAL + ["pyrite_ore"]
MACHINE_BLOCKS = ["arc_furnace_base", "arc_furnace_wall", "arc_furnace_arc", "arc_furnace_input", "arc_furnace_output",
                  "arc_furnace_power", "press_casing", "press_power", "press_launder", "press_water", "press_mold",
                  "hot_pipe", "borer_casing", "borer_core", "roadbed"]
SOLID_BLOCKS = ORE_BLOCKS + MACHINE_BLOCKS
FLUIDS = ["molten_iron", "molten_copper", "molten_gold"]
ALL_BLOCKS = SOLID_BLOCKS + FLUIDS
NON_BLOCK_ITEMS = (["molten_iron_bucket", "molten_copper_bucket", "molten_gold_bucket", "prospector",
                    "borer_drill_steel", "borer_drill_tungsten", "borer_core"]
                   + [f"{m}_{s}" for m in ("iron", "copper", "gold") for s in ("plate", "rod", "gear")]
                   + ["mold_base", "mold_ingot", "mold_block", "mold_plate", "mold_rod", "mold_gear"])
# 掘进采矿机改为「单物品整机」（同精密制造台）：borer_core 是自定义放置物品、不再是 BlockItem；
# borer_casing 只是结构件，无物品、无掉落表；两者掉落在 BorerStructure.dismantle 里由代码给出 1 个 borer_core。
NO_ITEM_BLOCKS = {"borer_core", "borer_casing"}
NO_LOOT_BLOCKS = {"borer_core", "borer_casing"}
ITEM_BLOCKS = [b for b in SOLID_BLOCKS if b not in NO_ITEM_BLOCKS]
ALL_ITEMS = ITEM_BLOCKS + NON_BLOCK_ITEMS
STONE_TIER = ["iron_ore_poor", "iron_ore_limonite", "copper_ore_malachite", "copper_ore_chalcopyrite",
              "coal_ore_lignite", "coal_ore_bituminous", "pyrite_ore"]
IRON_TIER = ["iron_ore_hematite", "iron_ore_magnetite", "copper_ore_chalcocite", "copper_ore_cuprite",
             "gold_ore_placer", "gold_ore_electrum", "gold_ore_calaverite", "gold_ore_native",
             "coal_ore_anthracite", "coal_ore_coking"]

BLOCK_TEXTURES = set()
ITEM_TEXTURES = set()


def collect_textures():
    for sub, target in (("block", BLOCK_TEXTURES), ("item", ITEM_TEXTURES)):
        d = os.path.join(ASSETS, "textures", sub)
        if os.path.isdir(d):
            for f in os.listdir(d):
                if f.endswith(".png"):
                    target.add(f[:-4])


# ---------------- 1. 资源存在性 ----------------
def check_resource_files():
    bs_dir = os.path.join(ASSETS, "blockstates")
    for b in ALL_BLOCKS:
        p = os.path.join(bs_dir, b + ".json")
        if not os.path.exists(p):
            err("缺少 blockstate: " + b)
    # 额外 blockstate（不应存在未注册的）
    if os.path.isdir(bs_dir):
        for f in os.listdir(bs_dir):
            if f.endswith(".json") and f[:-5] not in ALL_BLOCKS:
                warn("多余 blockstate（未在预期列表）: " + f)

    models_dir = os.path.join(ASSETS, "models")
    texture_refs = set()

    def resolve_model(model_id, where):
        if not isinstance(model_id, str):
            return
        if model_id.startswith("minecraft:"):
            return
        if model_id.startswith(NS + ":"):
            mid = model_id.split(":", 1)[1]
        else:
            mid = model_id
        mp = os.path.join(models_dir, mid + ".json")
        if not os.path.exists(mp):
            err("模型不存在 %s (被 %s 引用)" % (mid, where))
            return
        data = load_json(mp)
        if not data:
            return
        # parent 解析（仅本模组）
        pid = data.get("parent")
        if isinstance(pid, str) and not pid.startswith("minecraft:"):
            resolve_model(pid if ":" in pid else NS + ":" + pid, mid)
        # textures
        for k, v in (data.get("textures") or {}).items():
            if isinstance(v, str):
                texture_refs.add((v, mid))
        for child in (data.get("elements") or []):
            for face in (child.get("faces") or {}).values():
                t = face.get("texture")
                if isinstance(t, str) and t.startswith("#"):
                    continue
                if isinstance(t, str) and not t.startswith("minecraft:"):
                    texture_refs.add((t, mid))

    # blockstate 引用
    for b in ALL_BLOCKS:
        p = os.path.join(bs_dir, b + ".json")
        if not os.path.exists(p):
            continue
        d = load_json(p)
        if not d:
            continue
        variants = d.get("variants") or {}
        if not variants and not d.get("multipart"):
            err("blockstate 无 variants/multipart: " + b)
        for vk, v in variants.items():
            if isinstance(v, list):
                for e in v:
                    resolve_model(e.get("model"), b + ".json:" + vk)
            elif isinstance(v, dict):
                resolve_model(v.get("model"), b + ".json:" + vk)
        for mp in (d.get("multipart") or []):
            for v in (mp.get("apply") if isinstance(mp.get("apply"), list) else [mp.get("apply")]):
                if isinstance(v, dict):
                    resolve_model(v.get("model"), b + ".json:multipart")
        if b.endswith("_wall") or b == "hot_pipe" or b in FLUIDS:
            pass

    # item 定义
    items_dir = os.path.join(ASSETS, "items")
    for it in ALL_ITEMS:
        p = os.path.join(items_dir, it + ".json")
        if not os.path.exists(p):
            err("缺少 item 定义: " + it)
            continue
        d = load_json(p)
        if not d:
            continue
        m = d.get("model")
        if isinstance(m, dict):
            m = m.get("model")
        resolve_model(m, "item/" + it)
    # 贴图引用检查
    for tex, where in sorted(texture_refs):
        if tex.startswith("minecraft:"):
            continue
        if tex.startswith(NS + ":"):
            tid = tex.split(":", 1)[1]
        else:
            tid = tex
        if "/" in tid:
            sub, name = tid.rsplit("/", 1)
            cand = os.path.join(ASSETS, "textures", sub, name + ".png")
            if not os.path.exists(cand):
                err("贴图不存在 %s (被 %s 引用)" % (tex, where))
        else:
            if tex.startswith(NS + ":"):
                # 未写子目录的 item 贴图
                cand1 = os.path.join(ASSETS, "textures", "item", tid + ".png")
                cand2 = os.path.join(ASSETS, "textures", "block", tid + ".png")
                if not (os.path.exists(cand1) or os.path.exists(cand2)):
                    err("贴图不存在 %s (被 %s 引用)" % (tex, where))
            else:
                # 裸贴图名（如 item/generated 的 layer0 写成裸名）按 item/ 查找
                cand = os.path.join(ASSETS, "textures", "item", tid + ".png")
                if not os.path.exists(cand):
                    err("裸贴图不存在 item/%s.png (被 %s 引用)" % (tid, where))

    # 预期贴图存在（至少被引用即可；这里只提示未被引用的多余）
    unused = [t for t in sorted(BLOCK_TEXTURES) if not any(tex.endswith(t) for tex, _ in texture_refs)]
    if unused:
        warn("未被模型引用的 block 贴图: " + ", ".join(unused))
    unused_i = [t for t in sorted(ITEM_TEXTURES) if not any(tex.endswith(t) for tex, _ in texture_refs)]
    if unused_i:
        warn("未被模型引用的 item 贴图: " + ", ".join(unused_i))


# ---------------- 2. 掉落表与标签 ----------------
def check_loot_tags():
    loot_dir = os.path.join(DATA, NS, "loot_table", "blocks")
    for b in SOLID_BLOCKS:
        if b in NO_LOOT_BLOCKS:
            continue
        p = os.path.join(loot_dir, b + ".json")
        if not os.path.exists(p):
            err("缺少 loot table: " + b)
            continue
        d = load_json(p)
        if not d:
            continue
        if d.get("type") not in ("minecraft:block",):
            err("loot table type 应为 minecraft:block: " + b)
        text = json.dumps(d, ensure_ascii=False)
        if b == "pyrite_ore":
            if "industry:sulfur_dust" not in text or "random_chance" not in text or "0.5" not in text:
                err("pyrite_ore loot 应为 sulfur_dust 1 + 50% 额外 1")
            if "silk_touch" in text:
                err("pyrite_ore loot 不应有 silk_touch 分支（指南：掉硫粉）")
        else:
            if "%s:%s" % (NS, b) not in text:
                err("loot table 未掉落自身: " + b)
            if "silk_touch" in text or "fortune" in text:
                warn("loot table 含 silk_touch/fortune（指南：不吃时运/精准掉自身，通常不需要）: " + b)
    tdir = os.path.join(DATA, "minecraft", "tags", "block")
    exp = {
        "mineable/pickaxe.json": set(SOLID_BLOCKS),
        "needs_stone_tool.json": set(STONE_TIER),
        "needs_iron_tool.json": set(IRON_TIER),
    }
    for rel, expected in exp.items():
        p = os.path.join(tdir, rel)
        if not os.path.exists(p):
            err("缺少标签: " + rel)
            continue
        d = load_json(p)
        if not d:
            continue
        if d.get("replace") is not False:
            err("标签 %s 必须 replace:false" % rel)
        vals = set(d.get("values", []))
        vals_norm = {v[0] if isinstance(v, list) else (v.split(":", 1)[1] if v.startswith(NS + ":") else v) for v in vals}
        if vals_norm != expected:
            err("标签 %s 不符: 缺 %s, 多 %s" % (rel, sorted(expected - vals_norm), sorted(vals_norm - expected)))
        non_self = [v for v in vals if isinstance(v, str) and not v.startswith(NS + ":")]
        if non_self:
            err("标签 %s 不应包含非本模组 id: %s" % (rel, non_self))
    p = os.path.join(DATA, NS, "tags", "block", "borer_blocked.json")
    if not os.path.exists(p):
        err("缺少 borer_blocked 标签")
    else:
        d = load_json(p)
        if d is not None:
            vals = set(d.get("values", []))
            for need in ["arc_furnace_base", "press_power", "borer_core", "hot_pipe", "roadbed"]:
                if not any(v.endswith(need) for v in vals):
                    err("borer_blocked 缺少 %s" % need)
            if not any(v.startswith("industry:") for v in vals):
                err("borer_blocked 缺少 industry 机器类方块（指南要求列入 industry 机器/结构类实际 id）")


# ---------------- 3. 配方 ----------------
def ing_items(ing):
    """Ingredient -> set of acceptable ids/tags"""
    out = set()
    if isinstance(ing, str):
        out.add(ing)
    elif isinstance(ing, dict):
        if "item" in ing:
            out.add(ing["item"])
        if "tag" in ing:
            out.add("#" + ing["tag"])
    elif isinstance(ing, list):
        for e in ing:
            out.update(ing_items(e))
    return out


def check_recipes():
    rdir = os.path.join(DATA, NS, "recipe")
    # ---- arc smelting ----
    arc_expect = {}
    for group, fluid in (("iron", "molten_iron"), ("copper", "molten_copper"), ("gold", "molten_gold")):
        ores = {"iron": ORES_IRON, "copper": ORES_COPPER, "gold": ORES_GOLD}[group]
        # 单位：1000 mB = 1 锭；矿脉按品位 100/300/500/800 mB，raw=1000 mB，块=9000 mB
        for ore, amt in zip(ores, (10, 30, 50, 80)):
            arc_expect["%s:%s" % (NS, ore)] = (NS + ":" + fluid, amt, 5)
        arc_expect["minecraft:raw_" + group] = (NS + ":" + fluid, 1000, 20)
        arc_expect["minecraft:%s_block" % group] = (NS + ":" + fluid, 9000, 100)
    found_arc = {}
    for sub in ("arc_smelting", ""):
        d = os.path.join(rdir, sub) if sub else rdir
        if not os.path.isdir(d):
            continue
        for f in os.listdir(d):
            if not f.endswith(".json"):
                continue
            p = os.path.join(d, f)
            data = load_json(p)
            if not data:
                continue
            if data.get("type") not in ("mineralindustry:arc_smelting", "mineralindustry:arc_smelting_recipe"):
                continue
            ings = ing_items(data.get("ingredient"))
            if len(ings) != 1:
                err("arc 配方 ingredient 应恰 1 个输入: " + f + " -> " + str(ings))
                continue
            key = next(iter(ings))
            if key.startswith("#"):
                err("arc 配方不应使用 tag 输入: " + f + " " + key)
                continue
            found_arc[key] = data
            exp = arc_expect.get(key)
            if not exp:
                err("arc 配方输入不在预期表: " + f + " " + key)
                continue
            fl = data.get("fluid")
            amt = data.get("amount")
            ticks = data.get("ticks")
            eu = data.get("eu_per_tick")
            if (fl, amt, ticks) != exp:
                err("arc 配方数值不符 %s: 实际 fluid=%s amount=%s ticks=%s, 期望 %s" % (key, fl, amt, ticks, exp))
            if eu != 40:
                err("arc 配方 eu_per_tick 应为 40: " + f + " = %s" % eu)
            if data.get("result") is not None or data.get("output") is not None:
                warn("arc 配方含 result/output 字段: " + f + "（指南字段为 fluid/amount/ticks/eu_per_tick）")
    for key in arc_expect:
        if key not in found_arc:
            err("缺少 arc 配方: " + key)
    if len(found_arc) != 18:
        err("arc 配方数量应为 18，实际 %d" % len(found_arc))

    # ---- pressing ----
    press_expect = {}
    for metal in ("iron", "copper", "gold"):
        fl = NS + ":molten_" + metal
        press_expect[("mold_ingot", fl)] = ("minecraft:%s_ingot" % metal, 1, 1000, 500, 20, 20)
        press_expect[("mold_block", fl)] = ("minecraft:%s_block" % metal, 1, 9000, 4500, 60, 30)
        press_expect[("mold_plate", fl)] = (NS + ":%s_plate" % metal, 1, 1000, 500, 20, 20)
        press_expect[("mold_rod", fl)] = (NS + ":%s_rod" % metal, 2, 1000, 500, 20, 20)
        press_expect[("mold_gear", fl)] = (NS + ":%s_gear" % metal, 1, 4000, 2000, 40, 30)
    found_press = {}
    for sub in ("pressing", ""):
        d = os.path.join(rdir, sub) if sub else rdir
        if not os.path.isdir(d):
            continue
        for f in os.listdir(d):
            if not f.endswith(".json"):
                continue
            p = os.path.join(d, f)
            data = load_json(p)
            if not data:
                continue
            if data.get("type") not in ("mineralindustry:pressing", "mineralindustry:pressing_recipe"):
                continue
            mold = data.get("mold")
            fl = data.get("fluid")
            if isinstance(mold, dict):
                mold = mold.get("item")
            if isinstance(mold, str) and mold.startswith(NS + ":"):
                mold = mold[len(NS) + 1:]
            if isinstance(fl, str) and ":" not in fl:
                fl = NS + ":" + fl
            key = (mold, fl)
            found_press[key] = data
            exp = press_expect.get(key)
            if not exp:
                err("pressing 配方键不在预期表: " + f + " mold=%s fluid=%s" % (mold, fl))
                continue
            res = data.get("result")
            rid = res.get("id") if isinstance(res, dict) else res
            rcount = res.get("count", 1) if isinstance(res, dict) else 1
            metal = data.get("metal")
            water = data.get("water")
            ticks = data.get("ticks")
            eu = data.get("eu_per_tick")
            actual = (rid, rcount, metal, water, ticks, eu)
            if actual != exp:
                err("pressing 配方数值不符 %s: 实际 %s, 期望 %s" % (key, actual, exp))
    for key in press_expect:
        if key not in found_press:
            err("缺少 pressing 配方: mold=%s fluid=%s" % key)
    if len(found_press) != 15:
        err("pressing 配方数量应为 15，实际 %d" % len(found_press))

    # ---- crafting ----
    def craft_ing(data):
        """返回 (无序 ingredients 多重集, 是否 shapeless, shaped 的 pattern/keys)"""
        if "ingredients" in data:
            lst = []
            for ing in data["ingredients"]:
                lst.append(tuple(sorted(ing_items(ing))))
            return ("shapeless", lst, None)
        pat = data.get("pattern")
        keys = data.get("key") or {}
        if pat:
            grid = []
            for row in pat:
                for ch in row:
                    if ch == " ":
                        continue
                    grid.append(tuple(sorted(ing_items(keys.get(ch, [])))))
            return ("shaped", grid, pat)
        return (None, None, None)

    craft_expected = {
        "arc_furnace_base": [("minecraft:stone_bricks", 4), ("minecraft:coal", 2), (NS + ":iron_plate", 2), 4],
        "arc_furnace_wall": [("minecraft:glass", 4), (NS + ":iron_plate", 2), 4],
        # 指南总表列 12 件（铁板4+铜板2+铜棒2+红石4），但原版 shapeless 配方最多 9 个 ingredient，
        # 12 件无法加载；实现保留主材成本结构，仅将红石由 4 减为 1（共 9 件），并记录为有意偏差。
        "arc_furnace_arc": [(NS + ":iron_plate", 4), (NS + ":copper_plate", 2), (NS + ":copper_rod", 2), ("minecraft:redstone", 1), 1],
        "arc_furnace_input": [(NS + ":iron_plate", 2), ("minecraft:hopper", 1), (NS + ":iron_gear", 1), 1],
        "arc_furnace_output": [(NS + ":iron_plate", 2), (NS + ":copper_rod", 2), ("minecraft:bucket", 1), 1],
        "arc_furnace_power": [(NS + ":iron_plate", 2), (NS + ":copper_plate", 2), ("minecraft:redstone", 2), 1],
        "press_casing": [(NS + ":iron_plate", 4), (NS + ":copper_plate", 2), 2],
        "press_power": [(NS + ":iron_plate", 4), (NS + ":iron_gear", 1), (NS + ":copper_rod", 2), ("minecraft:redstone", 2), 1],
        "press_launder": [(NS + ":iron_plate", 3), (NS + ":copper_plate", 2), (NS + ":copper_rod", 2), 1],
        "press_water": [(NS + ":iron_plate", 4), ("minecraft:bucket", 1), 1],
        "press_mold": [(NS + ":iron_plate", 2), (NS + ":iron_gear", 1), ("minecraft:iron_ingot", 2), 1],
        "hot_pipe": [(NS + ":iron_plate", 2), (NS + ":copper_rod", 1), 4],
        "mold_base": [("industry:steel_ingot", 2), (NS + ":iron_plate", 1), 1],
        "mold_ingot": [(NS + ":mold_base", 1), ("minecraft:iron_ingot", 1), 1],
        "mold_block": [(NS + ":mold_base", 1), ("minecraft:iron_block", 1), 1],
        "mold_plate": [(NS + ":mold_base", 1), (NS + ":iron_plate", 1), 1],
        "mold_rod": [(NS + ":mold_base", 1), ("minecraft:stick", 1), 1],
        "mold_gear": [(NS + ":mold_base", 1), ("minecraft:cobblestone", 1), 1],
        "borer_core": [(NS + ":iron_plate", 4), (NS + ":iron_gear", 2), ("industry:processor", 1), ("minecraft:redstone", 2), 1],
        "borer_drill_steel": [("industry:steel_ingot", 4), (NS + ":iron_gear", 2), (NS + ":iron_plate", 1), 1],
        "borer_drill_tungsten": [("industry:tungsten_steel_ingot", 4), (NS + ":iron_gear", 2), (NS + ":iron_plate", 1), 1],
        "roadbed": [("minecraft:cobblestone", 3), ("minecraft:gravel", 1), 4],
    }
    found_craft = {}
    for f in sorted(os.listdir(rdir)) if os.path.isdir(rdir) else []:
        if not f.endswith(".json"):
            continue
        p = os.path.join(rdir, f)
        data = load_json(p)
        if not data:
            continue
        t = str(data.get("type", ""))
        if "arc_smelting" in t or "pressing" in t:
            continue
        res = data.get("result")
        rid = res.get("id") if isinstance(res, dict) else (res if isinstance(res, str) else None)
        rcount = res.get("count", 1) if isinstance(res, dict) else 1
        if not rid:
            continue
        key = rid[len(NS) + 1:] if rid.startswith(NS + ":") else rid
        if key not in craft_expected:
            warn("未预期的合成表产物 %s (%s)" % (rid, f))
            continue
        exp = craft_expected[key]
        kind, grid, pat = craft_ing(data)
        if kind != "shapeless":
            err("合成表 %s (%s) 应为无序（shapeless），实际 type=%s" % (key, f, t))
            continue
        exp_list = []
        for item, cnt in exp[:-1]:
            exp_list.extend([item] * cnt)
        exp_set = sorted([(item,) for item in exp_list])
        actual = sorted(grid)
        if actual != exp_set:
            err("合成表材料不符 %s (%s): 实际 %s, 期望 %s" % (key, f, actual, exp_set))
        if rcount != exp[-1]:
            err("合成表产物数量不符 %s (%s): 实际 %s 期望 %s" % (key, f, rcount, exp[-1]))
        found_craft[key] = f
    for rid in craft_expected:
        if rid not in found_craft:
            err("缺少合成表: " + rid)
    # prospector shaped
    pro = None
    for f in sorted(os.listdir(rdir)) if os.path.isdir(rdir) else []:
        if not f.endswith(".json"):
            continue
        data = load_json(os.path.join(rdir, f))
        if not data or "arc_smelting" in str(data.get("type")) or "pressing" in str(data.get("type")):
            continue
        res = data.get("result")
        rid = res.get("id") if isinstance(res, dict) else res
        if rid == NS + ":prospector":
            pro = (f, data)
    if not pro:
        err("缺少勘探锤合成表")
    else:
        f, data = pro
        if data.get("type") != "minecraft:crafting_shaped":
            err("勘探锤应为有序竖列合成: " + f)
        else:
            pat = data.get("pattern")
            keys = data.get("key") or {}
            def key_item(ch):
                v = keys.get(ch)
                if isinstance(v, dict):
                    return v.get("item") or ("#" + v.get("tag", ""))
                return str(v)
            try:
                rows = [r if isinstance(r, str) else r.get("pattern") for r in pat] if pat else []
                cols = max(len(r) for r in rows) if rows else 0
                col = None
                for c in range(cols):
                    if all((c < len(r) and r[c] != " ") for r in rows):
                        col = c
                        break
                if not rows or col is None:
                    err("勘探锤 pattern 不是竖列: " + str(rows))
                else:
                    seq = [key_item(r[col]) for r in rows]
                    if seq != ["minecraft:iron_ingot", "minecraft:redstone", "minecraft:stick"]:
                        err("勘探锤竖列材料不符: " + str(seq))
            except Exception as e:
                err("勘探锤 pattern 解析失败: %s %s" % (f, e))
    if VERBOSE:
        print("recipes: arc=%d pressing=%d craft=%d (expected craft %d)" % (len(found_arc), len(found_press), len(found_craft), len(craft_expected)))


# ---------------- 4. 世界生成 + data map ----------------
def check_worldgen():
    wg = os.path.join(DATA, NS, "worldgen")
    cf = os.path.join(wg, "configured_feature", "veins.json")
    if not os.path.exists(cf):
        err("缺少 configured_feature/veins.json")
    else:
        d = load_json(cf)
        if d is not None and d.get("type") != NS + ":vein":
            err("configured_feature/veins.json type 应为 %s:vein（Feature 注册 id），实际 %s" % (NS, d.get("type")))
    pf_dir = os.path.join(wg, "placed_feature")
    pf_files = sorted(f for f in os.listdir(pf_dir) if f.endswith(".json")) if os.path.isdir(pf_dir) else []
    if "veins.json" not in pf_files:
        err("缺少 placed_feature/veins.json")
    else:
        d = load_json(os.path.join(pf_dir, "veins.json"))
        if d is not None:
            if d.get("feature") != NS + ":veins":
                err("placed_feature/veins.json feature 应为 %s:veins" % NS)
            mods = d.get("placement") or []
            if len(mods) != 1 or mods[0].get("type") != "minecraft:count" or mods[0].get("count") != 1:
                err("placed_feature/veins.json placement 应仅 count:1（不要 in_square）: %s" % json.dumps(mods, ensure_ascii=False))
    extra_pf = [f for f in pf_files if f != "veins.json"]
    if len(extra_pf) != 10:
        err("30%% 原版矿 placed_feature 应为 10 个，实际 %d: %s" % (len(extra_pf), extra_pf))
    removed = ["ore_iron_upper", "ore_iron_middle", "ore_iron_small", "ore_copper", "ore_copper_large",
               "ore_gold", "ore_gold_extra", "ore_gold_lower", "ore_coal_upper", "ore_coal_lower"]
    for f in extra_pf:
        d = load_json(os.path.join(pf_dir, f))
        if d is None:
            continue
        feat = d.get("feature")
        if not (isinstance(feat, str) and feat.startswith("minecraft:")):
            err("30%% placed_feature %s 的 feature 应直接引用原版 configured_feature: %s" % (f, feat))
        place_types = [m.get("type") for m in (d.get("placement") or [])]
        if not place_types:
            err("placed_feature %s 无 placement（高度/生物群系修饰符应照抄原版）" % f)
    bm = os.path.join(DATA, NS, "neoforge", "biome_modifier")
    rm = os.path.join(bm, "remove_vanilla_ores.json")
    if not os.path.exists(rm):
        err("缺少 biome_modifier/remove_vanilla_ores.json")
    else:
        d = load_json(rm)
        if d is not None:
            if d.get("type") != "neoforge:remove_features":
                err("remove_vanilla_ores type 应为 neoforge:remove_features: %s" % d.get("type"))
            if d.get("biomes") != "#minecraft:is_overworld":
                err("remove_vanilla_ores biomes 应为 #minecraft:is_overworld: %s" % d.get("biomes"))
            feats = d.get("features") or []
            exp_feats = ["minecraft:" + x for x in removed]
            if sorted(feats) != sorted(exp_feats):
                err("remove_vanilla_ores features 不符: 实际 %s 期望 %s" % (feats, exp_feats))
            if d.get("steps") != ["underground_ores"]:
                err("remove_vanilla_ores steps 应为 [\"underground_ores\"]: %s" % d.get("steps"))
            if "step" in d:
                err("remove_vanilla_ores 不应使用单数 step 字段")
    ra = os.path.join(bm, "readd_vanilla_ores.json")
    if not os.path.exists(ra):
        err("缺少 biome_modifier/readd_vanilla_ores.json")
    else:
        d = load_json(ra)
        if d is not None:
            if d.get("type") != "neoforge:add_features":
                err("readd_vanilla_ores type 应为 neoforge:add_features: %s" % d.get("type"))
            if d.get("biomes") != "#minecraft:is_overworld":
                err("readd_vanilla_ores biomes 应为 #minecraft:is_overworld: %s" % d.get("biomes"))
            if d.get("step") != "underground_ores":
                err("readd_vanilla_ores step 应为 \"underground_ores\": %s" % d.get("step"))
            if "steps" in d:
                err("readd_vanilla_ores 不应使用复数 steps 字段")
            feats = d.get("features") or []
            if NS + ":veins" not in feats:
                err("readd_vanilla_ores features 缺少 %s:veins" % NS)
            for f in extra_pf:
                pid = NS + ":" + f[:-5]
                if pid not in feats:
                    err("readd_vanilla_ores features 缺少 %s" % pid)
            if len(feats) != 11:
                err("readd_vanilla_ores features 应为 11 个（10 原版矿 + veins），实际 %d: %s" % (len(feats), feats))
            # 名称对应检查（若使用相同后缀）
            names = {f[:-5] for f in extra_pf}
            missing_names = [x for x in removed if x not in names]
            if missing_names:
                warn("30%% placed_feature 文件名未沿用原版名（非必须）: 缺 %s；实际 %s" % (missing_names, sorted(names)))
    # furnace fuels
    fp = os.path.join(DATA, "neoforge", "data_maps", "item", "furnace_fuels.json")
    if not os.path.exists(fp):
        err("缺少 data/neoforge/data_maps/item/furnace_fuels.json")
    else:
        d = load_json(fp)
        if d is not None:
            if d.get("replace") is True:
                err("furnace_fuels 不应 replace:true")
            vals = d.get("values") or {}
            exp = {"lignite": 400, "bituminous": 800, "anthracite": 1600, "coking": 800}
            for k, v in exp.items():
                key = NS + ":coal_ore_" + k
                if key not in vals:
                    err("furnace_fuels 缺少 " + key)
                elif not isinstance(vals[key], dict) or vals[key].get("burn_time") != v:
                    err("furnace_fuels %s 应为 burn_time=%s，实际 %s" % (key, v, vals[key]))
            extra = [k for k in vals if k not in {NS + ":coal_ore_" + k for k in exp}]
            if extra:
                warn("furnace_fuels 含额外键: " + str(extra))


# ---------------- 5. 语言键 ----------------
def translatable_keys_in_java():
    keys = set()
    pat = re.compile(r'Component\.translatable\(\s*"([^"]+)"')
    for base, _, files in os.walk(JAVA):
        for f in files:
            if not f.endswith(".java"):
                continue
            text = open(os.path.join(base, f), "r", encoding="utf-8", errors="replace").read()
            for m in pat.finditer(text):
                k = m.group(1)
                if k.endswith("."):
                    continue  # 运行时拼接前缀（如 mineralindustry.message. + key），具体键在 lang 中
                if not k.startswith("minecraft."):
                    keys.add(k)
    return keys


def check_lang():
    lang_dir = os.path.join(ASSETS, "lang")
    java_keys = translatable_keys_in_java()
    required = set(java_keys)
    for b in ALL_BLOCKS:
        required.add("block.%s.%s" % (NS, b))
    for it in NON_BLOCK_ITEMS:
        required.add("item.%s.%s" % (NS, it))
    for fl in FLUIDS:
        required.add("fluid_type.%s.%s" % (NS, fl))
    required.add("itemGroup.%s" % NS)
    required.add("itemGroup.%s.main" % NS)
    for lang in ("zh_cn", "en_us"):
        p = os.path.join(lang_dir, lang + ".json")
        if not os.path.exists(p):
            err("缺少语言文件: " + lang + ".json")
            continue
        d = load_json(p)
        if not isinstance(d, dict):
            err("语言文件不是对象: " + lang + ".json")
            continue
        missing = sorted(k for k in required if k not in d)
        if missing:
            err("%s.json 缺少 %d 个键: %s" % (lang, len(missing), ", ".join(missing[:40]) + (" ..." if len(missing) > 40 else "")))
        empty = sorted(k for k, v in d.items() if not isinstance(v, str) or not v.strip())
        if empty:
            err("%s.json 有空/非字符串值: %s" % (lang, empty[:20]))
        if VERBOSE:
            print("lang %s: %d keys, required %d" % (lang, len(d), len(required)))


def check_java_ids():
    """朴素检查：MineralBlocks/Items/Fluids 注册的 id 与预期集合一致。"""
    def ids_in(file, pattern):
        p = os.path.join(JAVA, file)
        if not os.path.exists(p):
            return None
        text = open(p, "r", encoding="utf-8", errors="replace").read()
        return re.findall(pattern, text)

    p = os.path.join(JAVA, "MineralBlocks.java")
    p2 = os.path.join(JAVA, "MineralFluids.java")
    text = ""
    if os.path.exists(p):
        text += open(p, "r", encoding="utf-8", errors="replace").read()
    if os.path.exists(p2):
        text += open(p2, "r", encoding="utf-8", errors="replace").read()
    if text:
        missing = [b for b in ALL_BLOCKS if ('"%s"' % b) not in text]
        if missing:
            err("MineralBlocks/MineralFluids 未出现预期 block id: 缺 %s" % sorted(missing))
    it = ids_in("MineralItems.java", r'reg\(\s*"([a-z0-9_]+)"') or []
    if it is not None:
        missing = set(NON_BLOCK_ITEMS) - set(it)
        extra = set(it) - set(NON_BLOCK_ITEMS)
        if missing or extra:
            warn("MineralItems 非方块物品 id 与预期不符（可能用常量/不同写法注册）: 缺 %s 多 %s" % (sorted(missing), sorted(extra)))


def main():
    collect_textures()
    check_java_ids()
    check_resource_files()
    check_loot_tags()
    check_recipes()
    check_worldgen()
    check_lang()
    print("=" * 70)
    print("WARNINGS: %d" % len(warnings))
    for w in warnings:
        print("  [WARN]", w)
    print("PROBLEMS: %d" % len(problems))
    for p in problems:
        print("  [FAIL]", p)
    if not problems:
        print("ALL STATIC CHECKS PASSED")
    sys.exit(0 if not problems else 1)


if __name__ == "__main__":
    main()
