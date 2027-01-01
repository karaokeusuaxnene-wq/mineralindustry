# Count generated assets per folder (run from mod root).
import os, json, io

R = 'src/main/resources'
A = R + '/assets/mineralindustry'
D = R + '/data'


def cnt(p, ext='.json'):
    if not os.path.isdir(p):
        return 0
    return sum(1 for f in os.listdir(p) if f.endswith(ext))


def walk_cnt(p, ext='.json'):
    n = 0
    for _, _, files in os.walk(p):
        n += sum(1 for f in files if f.endswith(ext))
    return n


rows = [
    ('blockstates', cnt(A + '/blockstates')),
    ('models/block', cnt(A + '/models/block')),
    ('models/item', cnt(A + '/models/item')),
    ('items', cnt(A + '/items')),
    ('lang', cnt(A + '/lang')),
    ('loot_table/blocks', cnt(D + '/mineralindustry/loot_table/blocks')),
    ('recipe (all)', walk_cnt(D + '/mineralindustry/recipe')),
    ('tags (all mod+minecraft)', walk_cnt(D + '/mineralindustry/tags') + walk_cnt(D + '/minecraft/tags')),
    ('worldgen', walk_cnt(D + '/mineralindustry/worldgen')),
    ('biome_modifier', cnt(D + '/mineralindustry/neoforge/biome_modifier')),
    ('data_maps', cnt(D + '/neoforge/data_maps/item')),
]
total = 0
for k, v in rows:
    print('%-30s %d' % (k, v))
    total += v
print('TOTAL json (sum of above):', total)
print('TOTAL json under assets+data:', walk_cnt(A) + walk_cnt(D))
