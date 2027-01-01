# -*- coding: utf-8 -*-
"""Generate worldgen JSON (veins + 30% vanilla ore re-add + biome modifiers).

Vanilla placed_feature definitions are read from the NeoForge patched client jar
(which embeds data/minecraft/worldgen/placed_feature/*.json); only the count is
changed to 30% (guide section 3.1).  Copy the placement list from vanilla so the
height/in_square/biome modifiers stay identical.
"""
import os, json, sys, glob, zipfile
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import *

def find_jar():
    pats = [
        r'E:\CKTools\.minecraft\libraries\net\neoforged\minecraft-client-patched\*\minecraft-client-patched-*.jar',
        r'C:\Users\10589\.minecraft\libraries\net\neoforged\minecraft-client-patched\*\minecraft-client-patched-*.jar',
    ]
    for p in pats:
        hits = sorted(glob.glob(p))
        if hits:
            return hits[-1]
    raise SystemExit('client jar not found')

JAR = find_jar()

def dump(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        json.dump(obj, f, ensure_ascii=False, indent=2)
        f.write('\n')

# original placed feature name -> (new count, rarity chance or None)
VANILLA = [
    ("ore_iron_upper", 27, None),
    ("ore_iron_middle", 3, None),
    ("ore_iron_small", 3, None),
    ("ore_copper", 5, None),
    ("ore_copper_large", 5, None),
    ("ore_gold", 1, None),
    ("ore_gold_extra", 15, None),
    ("ore_gold_lower", 1, 7),
    ("ore_coal_upper", 9, None),
    ("ore_coal_lower", 6, None),
]
REMOVE_IDS = ["minecraft:" + n for n, c, r in VANILLA]

def gen_vanilla_placed():
    z = zipfile.ZipFile(JAR)
    out_ids = []
    for name, newcount, rarity in VANILLA:
        src = 'data/minecraft/worldgen/placed_feature/%s.json' % name
        if src not in z.namelist():
            raise SystemExit('missing in jar: ' + src)
        d = json.loads(z.read(src).decode('utf-8'))
        pl = d['placement']
        for step in pl:
            if step.get('type') == 'minecraft:count':
                step['count'] = newcount
        if rarity is not None:
            idx = 0
            for i, step in enumerate(pl):
                if step.get('type') == 'minecraft:count':
                    idx = i + 1
            pl.insert(idx, {"type": "minecraft:rarity_filter", "chance": rarity})
        dump(os.path.join(DATA, NS, 'worldgen', 'placed_feature', name + '.json'), d)
        out_ids.append('%s:%s' % (NS, name))
    return out_ids

def main():
    # veins: configured + placed
    dump(os.path.join(DATA, NS, 'worldgen', 'configured_feature', 'veins.json'),
         {"type": "%s:vein" % NS, "config": {}})
    dump(os.path.join(DATA, NS, 'worldgen', 'placed_feature', 'veins.json'),
         {"feature": "%s:veins" % NS, "placement": [{"type": "minecraft:count", "count": 1}]})

    readd = gen_vanilla_placed()

    bm = os.path.join(DATA, NS, 'neoforge', 'biome_modifier')
    dump(os.path.join(bm, 'remove_vanilla_ores.json'), {
        "type": "neoforge:remove_features",
        "biomes": "#minecraft:is_overworld",
        "features": REMOVE_IDS,
        "steps": ["underground_ores"],
    })
    dump(os.path.join(bm, 'readd_vanilla_ores.json'), {
        "type": "neoforge:add_features",
        "biomes": "#minecraft:is_overworld",
        "features": readd + ["%s:veins" % NS],
        "step": "underground_ores",
    })

    # furnace fuels data map (guide 3.5)
    dump(os.path.join(DATA, 'neoforge', 'data_maps', 'item', 'furnace_fuels.json'), {
        "values": {
            "mineralindustry:coal_ore_lignite": {"burn_time": 400},
            "mineralindustry:coal_ore_bituminous": {"burn_time": 800},
            "mineralindustry:coal_ore_anthracite": {"burn_time": 1600},
            "mineralindustry:coal_ore_coking": {"burn_time": 800},
        }
    })

    print("gen_worldgen: veins + %d placed features + 2 biome modifiers + furnace_fuels" % len(readd))

if __name__ == '__main__':
    main()
