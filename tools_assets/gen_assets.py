# -*- coding: utf-8 -*-
"""Generate blockstates, block models, item definitions/models, loot tables and block tags."""
import os, json, shutil, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import *

def dump(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        json.dump(obj, f, ensure_ascii=False, indent=2)
        f.write('\n')

def tex(name):
    return '%s:block/%s' % (NS, name)

# ---------------------------------------------------------------- block models
def block_models():
    out = {}
    for oid in ORE_IDS:
        out[oid] = {"parent": "minecraft:block/cube_all", "textures": {"all": tex(oid)}}
    out["arc_furnace_base"] = {"parent": "minecraft:block/cube_bottom_top", "textures": {
        "top": tex("arc_furnace_base_top"), "bottom": tex("arc_furnace_base_bottom"),
        "side": tex("arc_furnace_base_side")}}
    # translucent wall: model render_type per guide section 2.1
    out["arc_furnace_wall"] = {"parent": "minecraft:block/cube_all",
                               "render_type": "minecraft:translucent",
                               "textures": {"all": tex("arc_furnace_wall")}}
    out["arc_furnace_arc"] = {"parent": "minecraft:block/orientable_with_bottom", "textures": {
        "front": tex("arc_furnace_arc_front"), "side": tex("arc_furnace_arc_side"),
        "top": tex("arc_furnace_arc_top"), "bottom": tex("arc_furnace_arc_side")}}
    for port in ("input", "output", "power"):
        out["arc_furnace_" + port] = {"parent": "minecraft:block/orientable_with_bottom", "textures": {
            "front": tex("arc_furnace_%s_front" % port),
            "side": tex("arc_furnace_%s_side" % port),
            "top": tex("arc_furnace_%s_side" % port),
            "bottom": tex("arc_furnace_%s_side" % port)}}
    out["press_casing"] = {"parent": "minecraft:block/cube_bottom_top", "textures": {
        "top": tex("press_casing_top"), "bottom": tex("press_casing_bottom"),
        "side": tex("press_casing_side")}}
    out["press_launder"] = {"parent": "minecraft:block/cube_bottom_top", "textures": {
        "top": tex("press_launder_top"), "bottom": tex("press_launder_bottom"),
        "side": tex("press_launder_side")}}
    for m in ("power", "water", "mold"):
        out["press_" + m] = {"parent": "minecraft:block/orientable_with_bottom", "textures": {
            "front": tex("press_%s_front" % m), "side": tex("press_%s_side" % m),
            "top": tex("press_%s_top" % m), "bottom": tex("press_%s_side" % m)}}
    out["borer_casing"] = {"parent": "minecraft:block/orientable_with_bottom", "textures": {
        "front": tex("borer_casing_front"), "side": tex("borer_casing_side"),
        "top": tex("borer_casing_top"), "bottom": tex("borer_casing_bottom")}}
    out["borer_core"] = {"parent": "minecraft:block/orientable_with_bottom", "textures": {
        "front": tex("borer_core_front"), "side": tex("borer_core_side"),
        "top": tex("borer_core_top"), "bottom": tex("borer_core_side")}}
    out["roadbed"] = {"parent": "minecraft:block/cube_all", "textures": {"all": tex("roadbed")}}
    for fl in LIQUID_BLOCKS:
        out[fl] = {"textures": {"particle": tex(fl + "_still")}}
    return out

# hot pipe multipart part models
HOT_PIPE_PARTS = {
    "hot_pipe_core": ([4, 4, 4], [12, 12, 12], None),
    "hot_pipe_arm_north": ([4, 4, 0], [12, 12, 4], "north"),
    "hot_pipe_arm_south": ([4, 4, 12], [12, 12, 16], "south"),
    "hot_pipe_arm_west": ([0, 4, 4], [4, 12, 12], "west"),
    "hot_pipe_arm_east": ([12, 4, 4], [16, 12, 12], "east"),
    "hot_pipe_arm_down": ([4, 0, 4], [12, 4, 12], "down"),
    "hot_pipe_arm_up": ([4, 12, 4], [12, 16, 12], "up"),
}

def hot_pipe_model(frm, to, cull):
    faces = {}
    for d in ("down", "up", "north", "south", "west", "east"):
        face = {"texture": "#all"}
        if cull == d:
            face["cullface"] = d
        faces[d] = face
    return {"parent": "minecraft:block/block",
            "textures": {"particle": tex("hot_pipe"), "all": tex("hot_pipe")},
            "elements": [{"from": frm, "to": to, "faces": faces}]}

# ---------------------------------------------------------------- blockstates
def blockstate(bid, kind):
    if kind == "facing":
        return {"variants": {
            "facing=north": {"model": "%s:block/%s" % (NS, bid)},
            "facing=east": {"model": "%s:block/%s" % (NS, bid), "y": 90},
            "facing=south": {"model": "%s:block/%s" % (NS, bid), "y": 180},
            "facing=west": {"model": "%s:block/%s" % (NS, bid), "y": 270},
        }}
    if kind == "pipe":
        mp = [{"apply": {"model": "%s:block/hot_pipe_core" % NS}}]
        for d in ("north", "south", "west", "east", "down", "up"):
            mp.append({"when": {d: "true"}, "apply": {"model": "%s:block/hot_pipe_arm_%s" % (NS, d)}})
        return {"multipart": mp}
    if bid == "press_launder":
        # PressLaunderBlock has a `lit` BooleanProperty (guide section 6.2: "有液 lit 发光")
        return {"variants": {
            "lit=false": {"model": "%s:block/press_launder" % NS},
            "lit=true": {"model": "%s:block/press_launder" % NS},
        }}
    return {"variants": {"": {"model": "%s:block/%s" % (NS, bid)}}}

def main():
    # blockstates
    for bid in ORE_IDS:
        dump(os.path.join(ASSETS, 'blockstates', bid + '.json'), blockstate(bid, 'plain'))
    for bid, zh, en, kind in MACHINES:
        dump(os.path.join(ASSETS, 'blockstates', bid + '.json'), blockstate(bid, kind))
    for bid in LIQUID_BLOCKS:
        dump(os.path.join(ASSETS, 'blockstates', bid + '.json'), blockstate(bid, 'plain'))

    # block models
    for bid, model in block_models().items():
        dump(os.path.join(ASSETS, 'models', 'block', bid + '.json'), model)
    for name, (frm, to, cull) in HOT_PIPE_PARTS.items():
        dump(os.path.join(ASSETS, 'models', 'block', name + '.json'), hot_pipe_model(frm, to, cull))

    # item definitions + item models
    for bid in SOLID_BLOCKS:
        dump(os.path.join(ASSETS, 'items', bid + '.json'),
             {"model": {"type": "minecraft:model", "model": "%s:item/%s" % (NS, bid)}})
        dump(os.path.join(ASSETS, 'models', 'item', bid + '.json'),
             {"parent": "%s:block/%s" % (NS, bid)})
    for iid in NON_BLOCK_ITEM_IDS:
        dump(os.path.join(ASSETS, 'items', iid + '.json'),
             {"model": {"type": "minecraft:model", "model": "%s:item/%s" % (NS, iid)}})
        dump(os.path.join(ASSETS, 'models', 'item', iid + '.json'),
             {"parent": "minecraft:item/generated",
              "textures": {"layer0": "%s:item/%s" % (NS, iid)}})
    # hot_pipe is a multipart block (no single block/hot_pipe model): give the
    # block item a straight 1x1x1 pipe model of its own.
    dump(os.path.join(ASSETS, 'models', 'item', 'hot_pipe.json'),
         hot_pipe_model([4, 4, 0], [12, 12, 16], None))

    # loot tables: 32 solid blocks
    for bid in SOLID_BLOCKS:
        if bid == 'pyrite_ore':
            loot = {
                "type": "minecraft:block",
                "pools": [
                    {"rolls": 1, "bonus_rolls": 0,
                     "entries": [{"type": "minecraft:item", "name": "industry:sulfur_dust"}],
                     "conditions": [{"condition": "minecraft:survives_explosion"}]},
                    {"rolls": 1, "bonus_rolls": 0,
                     "entries": [{"type": "minecraft:item", "name": "industry:sulfur_dust"}],
                     "conditions": [{"condition": "minecraft:survives_explosion"},
                                    {"condition": "minecraft:random_chance", "chance": 0.5}]},
                ],
                "random_sequence": "%s:blocks/%s" % (NS, bid),
            }
        else:
            loot = {
                "type": "minecraft:block",
                "pools": [
                    {"rolls": 1, "bonus_rolls": 0,
                     "entries": [{"type": "minecraft:item", "name": "%s:%s" % (NS, bid)}],
                     "conditions": [{"condition": "minecraft:survives_explosion"}]},
                ],
                "random_sequence": "%s:blocks/%s" % (NS, bid),
            }
        dump(os.path.join(DATA, NS, 'loot_table', 'blocks', bid + '.json'), loot)

    # vanilla tags
    def tag(values):
        return {"replace": False, "values": values}
    dump(os.path.join(DATA, 'minecraft', 'tags', 'block', 'mineable', 'pickaxe.json'),
         tag(["%s:%s" % (NS, b) for b in SOLID_BLOCKS]))
    dump(os.path.join(DATA, 'minecraft', 'tags', 'block', 'needs_stone_tool.json'),
         tag(["%s:%s" % (NS, b) for b in STONE_TIER]))
    dump(os.path.join(DATA, 'minecraft', 'tags', 'block', 'needs_iron_tool.json'),
         tag(["%s:%s" % (NS, b) for b in IRON_TIER]))

    # borer_blocked: all our machine/structure blocks + industry machine/structure blocks
    own = ["%s:%s" % (NS, b) for b in MACHINE_IDS]
    ind = ["industry:%s" % b for b in INDUSTRY_MACHINE_IDS]
    dump(os.path.join(DATA, NS, 'tags', 'block', 'borer_blocked.json'),
         {"replace": False, "values": own + ind})
    print("gen_assets: done")

if __name__ == '__main__':
    main()
