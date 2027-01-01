# -*- coding: utf-8 -*-
"""Generate all recipes: arc_smelting (18), pressing (15), crafting (25)."""
import os, json, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import *

RECIPE = os.path.join(DATA, NS, 'recipe')

def dump(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        json.dump(obj, f, ensure_ascii=False, indent=2)
        f.write('\n')

IRON_PLATE = 'mineralindustry:iron_plate'
COPPER_PLATE = 'mineralindustry:copper_plate'
GOLD_PLATE = 'mineralindustry:gold_plate'
IRON_ROD = 'mineralindustry:iron_rod'
COPPER_ROD = 'mineralindustry:copper_rod'
IRON_GEAR = 'mineralindustry:iron_gear'
COPPER_GEAR = 'mineralindustry:copper_gear'
IRON_INGOT = 'minecraft:iron_ingot'
COPPER_INGOT = 'minecraft:copper_ingot'
IRON_BLOCK = 'minecraft:iron_block'
GOLD_BLOCK = 'minecraft:gold_block'
COAL = 'minecraft:coal'
REDSTONE = 'minecraft:redstone'
STICK = 'minecraft:stick'
COBBLE = 'minecraft:cobblestone'
GRAVEL = 'minecraft:gravel'
GLASS = 'minecraft:glass'
STONE_BRICKS = 'minecraft:stone_bricks'
HOPPER = 'minecraft:hopper'
BUCKET = 'minecraft:bucket'
STEEL = 'industry:steel_ingot'
TUNGSTEN_STEEL = 'industry:tungsten_steel_ingot'
PROCESSOR = 'industry:processor'

def shapeless(name, ingredients, result, count=1):
    dump(os.path.join(RECIPE, name + '.json'), {
        "type": "minecraft:crafting_shapeless",
        "category": "misc",
        "ingredients": ingredients,
        "result": {"count": count, "id": result},
    })

def shaped(name, key, pattern, result, count=1):
    dump(os.path.join(RECIPE, name + '.json'), {
        "type": "minecraft:crafting_shaped",
        "category": "misc",
        "key": key,
        "pattern": pattern,
        "result": {"count": count, "id": result},
    })

def gen_arc_smelting():
    d = os.path.join(RECIPE, 'arc_smelting')
    # 12 metal vein blocks (guide 3.2 / 7)
    for oid, zh, en, metal, mb, tier in ORES:
        if metal is None:
            continue
        dump(os.path.join(d, oid + '.json'), {
            "type": "%s:arc_smelting" % NS,
            "ingredient": "%s:%s" % (NS, oid),
            "fluid": "%s:molten_%s" % (NS, metal),
            "amount": mb,
            "ticks": 5,
            "eu_per_tick": 40,
        })
    # 3 raw ores -> 100 mB / 20 ticks
    for metal in FLUIDS:
        dump(os.path.join(d, 'raw_%s.json' % metal), {
            "type": "%s:arc_smelting" % NS,
            "ingredient": "minecraft:raw_%s" % metal,
            "fluid": "%s:molten_%s" % (NS, metal),
            "amount": 100,
            "ticks": 20,
            "eu_per_tick": 40,
        })
        # 3 metal blocks -> 900 mB / 100 ticks
        dump(os.path.join(d, '%s_block.json' % metal), {
            "type": "%s:arc_smelting" % NS,
            "ingredient": "minecraft:%s_block" % metal,
            "fluid": "%s:molten_%s" % (NS, metal),
            "amount": 900,
            "ticks": 100,
            "eu_per_tick": 40,
        })
    return len([f for f in os.listdir(d) if f.endswith('.json')])

def gen_pressing():
    d = os.path.join(RECIPE, 'pressing')
    # mold -> (suffix, metal, water, result template, count, ticks, eu)
    rows = [
        ("ingot", 100, 50, "minecraft:%s_ingot", 1, 20, 20),
        ("block", 900, 450, "minecraft:%s_block", 1, 60, 30),
        ("plate", 100, 50, "mineralindustry:%s_plate", 1, 20, 20),
        ("rod", 100, 50, "mineralindustry:%s_rod", 2, 20, 20),
        ("gear", 400, 200, "mineralindustry:%s_gear", 1, 40, 30),
    ]
    n = 0
    for metal in FLUIDS:
        for mold_suffix, m, w, result_tpl, count, ticks, eu in rows:
            dump(os.path.join(d, '%s_%s.json' % (metal, mold_suffix)), {
                "type": "%s:pressing" % NS,
                "fluid": "%s:molten_%s" % (NS, metal),
                "metal": m,
                "water": w,
                "mold": "%s:mold_%s" % (NS, mold_suffix),
                "result": {"id": result_tpl % metal, "count": count},
                "ticks": ticks,
                "eu_per_tick": eu,
            })
            n += 1
    return n

def gen_crafting():
    n = 0
    # --- arc furnace set (6)
    shapeless('arc_furnace_base', [IRON_PLATE, IRON_PLATE, STONE_BRICKS, STONE_BRICKS, STONE_BRICKS, STONE_BRICKS, COAL, COAL], 'mineralindustry:arc_furnace_base', 4)
    shapeless('arc_furnace_wall', [GLASS, GLASS, GLASS, GLASS, IRON_PLATE, IRON_PLATE], 'mineralindustry:arc_furnace_wall', 4)
    shapeless('arc_furnace_arc', [IRON_PLATE, IRON_PLATE, IRON_PLATE, IRON_PLATE, COPPER_PLATE, COPPER_PLATE, COPPER_ROD, COPPER_ROD, REDSTONE, REDSTONE, REDSTONE, REDSTONE], 'mineralindustry:arc_furnace_arc', 1)
    shapeless('arc_furnace_input', [IRON_PLATE, IRON_PLATE, HOPPER, IRON_GEAR], 'mineralindustry:arc_furnace_input', 1)
    shapeless('arc_furnace_output', [IRON_PLATE, IRON_PLATE, COPPER_ROD, COPPER_ROD, BUCKET], 'mineralindustry:arc_furnace_output', 1)
    shapeless('arc_furnace_power', [IRON_PLATE, IRON_PLATE, COPPER_PLATE, COPPER_PLATE, REDSTONE, REDSTONE], 'mineralindustry:arc_furnace_power', 1)
    n += 6
    # --- press set (13)
    shapeless('press_casing', [IRON_PLATE, IRON_PLATE, IRON_PLATE, IRON_PLATE, COPPER_PLATE, COPPER_PLATE], 'mineralindustry:press_casing', 2)
    shapeless('press_power', [IRON_PLATE, IRON_PLATE, IRON_PLATE, IRON_PLATE, IRON_GEAR, COPPER_ROD, COPPER_ROD, REDSTONE, REDSTONE], 'mineralindustry:press_power', 1)
    shapeless('press_launder', [IRON_PLATE, IRON_PLATE, IRON_PLATE, COPPER_PLATE, COPPER_PLATE, COPPER_ROD, COPPER_ROD], 'mineralindustry:press_launder', 1)
    shapeless('press_water', [IRON_PLATE, IRON_PLATE, IRON_PLATE, IRON_PLATE, BUCKET], 'mineralindustry:press_water', 1)
    shapeless('press_mold', [IRON_PLATE, IRON_PLATE, IRON_GEAR, IRON_INGOT, IRON_INGOT], 'mineralindustry:press_mold', 1)
    shapeless('hot_pipe', [IRON_PLATE, IRON_PLATE, COPPER_ROD], 'mineralindustry:hot_pipe', 4)
    shapeless('mold_base', [STEEL, STEEL, IRON_PLATE], 'mineralindustry:mold_base', 1)
    shapeless('mold_ingot', ['mineralindustry:mold_base', IRON_INGOT], 'mineralindustry:mold_ingot', 1)
    shapeless('mold_block', ['mineralindustry:mold_base', IRON_BLOCK], 'mineralindustry:mold_block', 1)
    shapeless('mold_plate', ['mineralindustry:mold_base', IRON_PLATE], 'mineralindustry:mold_plate', 1)
    shapeless('mold_rod', ['mineralindustry:mold_base', STICK], 'mineralindustry:mold_rod', 1)
    shapeless('mold_gear', ['mineralindustry:mold_base', COBBLE], 'mineralindustry:mold_gear', 1)
    n += 12
    # --- borer set (5)
    shapeless('borer_casing', [IRON_PLATE, IRON_PLATE, IRON_PLATE, IRON_PLATE, COPPER_PLATE, COPPER_PLATE, IRON_GEAR], 'mineralindustry:borer_casing', 4)
    shapeless('borer_core', [IRON_PLATE, IRON_PLATE, IRON_PLATE, IRON_PLATE, IRON_GEAR, IRON_GEAR, PROCESSOR, REDSTONE, REDSTONE], 'mineralindustry:borer_core', 1)
    shapeless('borer_drill_steel', [STEEL, STEEL, STEEL, STEEL, IRON_GEAR, IRON_GEAR, IRON_PLATE], 'mineralindustry:borer_drill_steel', 1)
    shapeless('borer_drill_tungsten', [TUNGSTEN_STEEL, TUNGSTEN_STEEL, TUNGSTEN_STEEL, TUNGSTEN_STEEL, IRON_GEAR, IRON_GEAR, IRON_PLATE], 'mineralindustry:borer_drill_tungsten', 1)
    shapeless('roadbed', [COBBLE, COBBLE, COBBLE, GRAVEL], 'mineralindustry:roadbed', 4)
    n += 5
    # --- prospector (shaped vertical column: iron ingot / redstone / stick)
    shaped('prospector', {"I": IRON_INGOT, "R": REDSTONE, "S": STICK}, ["I", "R", "S"], 'mineralindustry:prospector', 1)
    n += 1
    return n

if __name__ == '__main__':
    a = gen_arc_smelting()
    p = gen_pressing()
    c = gen_crafting()
    print("arc_smelting=%d pressing=%d crafting=%d total=%d" % (a, p, c, a + p + c))
