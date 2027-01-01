# -*- coding: utf-8 -*-
"""Validate all generated resource JSON of mineralindustry."""
import os, json, sys, glob, zipfile, re
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import *
import scan_java_keys

ERRORS = []
WARN = []

def err(msg):
    ERRORS.append(msg)

def warn(msg):
    WARN.append(msg)

def jload(p):
    with open(p, encoding='utf-8') as f:
        return json.load(f)

def find_jar():
    for p in [r'E:\CKTools\.minecraft\libraries\net\neoforged\minecraft-client-patched\*\minecraft-client-patched-*.jar',
              r'C:\Users\10589\.minecraft\libraries\net\neoforged\minecraft-client-patched\*\minecraft-client-patched-*.jar']:
        hits = sorted(glob.glob(p))
        if hits:
            return hits[-1]
    return None

JAR = find_jar()
JZ = zipfile.ZipFile(JAR) if JAR else None
JNAMES = set(JZ.namelist()) if JZ else set()

INDUSTRY_RES = os.path.join(os.path.dirname(ROOT), 'industry', 'src', 'main', 'resources')
IND_ITEMS = set()
IND_BLOCKS = set()
if os.path.isdir(INDUSTRY_RES):
    IND_ITEMS = {f[:-5] for f in os.listdir(os.path.join(INDUSTRY_RES, 'assets', 'industry', 'items')) if f.endswith('.json')}
    IND_BLOCKS = {f[:-5] for f in os.listdir(os.path.join(INDUSTRY_RES, 'assets', 'industry', 'blockstates')) if f.endswith('.json')}

def vanilla_item_exists(name):
    return ('assets/minecraft/items/%s.json' % name) in JNAMES

def vanilla_block_exists(name):
    return ('assets/minecraft/blockstates/%s.json' % name) in JNAMES

def check_item_id(res, ctx):
    ns, _, path = res.partition(':')
    if ns == NS:
        if path not in ALL_ITEMS:
            err('%s: unknown mineralindustry item %r' % (ctx, res))
    elif ns == 'industry':
        if path not in IND_ITEMS:
            err('%s: unknown industry item %r' % (ctx, res))
    elif ns == 'minecraft':
        if JZ and not vanilla_item_exists(path):
            err('%s: unknown minecraft item %r' % (ctx, res))
    else:
        err('%s: unknown namespace in %r' % (ctx, res))

# ---------------------------------------------------------------- 1. parse all JSON
all_json = []
for root, dirs, files in os.walk(RES):
    for f in files:
        if f.endswith('.json'):
            p = os.path.join(root, f)
            all_json.append(p)
            try:
                jload(p)
            except Exception as e:
                err('JSON parse error %s: %s' % (p, e))
print('JSON files:', len(all_json))

# ---------------------------------------------------------------- 2. textures on disk
TEX = {}
for p in glob.glob(os.path.join(RES, 'assets', '*', 'textures', '**', '*.png'), recursive=True):
    rel = os.path.relpath(p, os.path.join(RES, 'assets')).replace('\\', '/')
    ns, _, path = rel.partition('/')
    TEX.setdefault(ns, set()).add(path[len('textures/'):-4])

def tex_exists(ref):
    ns, _, path = ref.partition(':')
    if not _:
        ns, path = 'minecraft', ref
    if ns == NS:
        return path in TEX.get(ns, set())
    if ns == 'minecraft':
        return ('assets/minecraft/textures/%s.png' % path) in JNAMES
    return True  # other mods not checked

# ---------------------------------------------------------------- 3. models
models_dir = os.path.join(ASSETS, 'models')
MODELS = {}
for p in glob.glob(os.path.join(models_dir, '**', '*.json'), recursive=True):
    rel = os.path.relpath(p, models_dir).replace('\\', '/')[:-5]
    MODELS[rel] = jload(p)

def model_exists(ref):
    if ref.startswith('%s:' % NS):
        return ref.split(':', 1)[1] in MODELS
    if ref.startswith('minecraft:'):
        path = ref.split(':', 1)[1]
        return ('assets/minecraft/models/%s.json' % path) in JNAMES
    return False

def check_model(ref, seen=None, ctx=''):
    if not model_exists(ref):
        err('%s: model not found: %s' % (ctx, ref))
        return
    if not ref.startswith('%s:' % NS):
        return
    key = ref.split(':', 1)[1]
    m = MODELS[key]
    if seen is None:
        seen = set()
    if key in seen:
        return
    seen.add(key)
    parent = m.get('parent')
    if parent:
        check_model(parent, seen, ctx + ' -> ' + key)
    for tn, tv in (m.get('textures') or {}).items():
        if isinstance(tv, str) and not tv.startswith('#'):
            if not tex_exists(tv):
                err('%s: model %s texture %s=%s missing' % (ctx, key, tn, tv))

# blockstates: completeness + model refs
bs_dir = os.path.join(ASSETS, 'blockstates')
bs_names = {f[:-5] for f in os.listdir(bs_dir) if f.endswith('.json')}
for b in ALL_BLOCKS:
    if b not in bs_names:
        err('missing blockstate: ' + b)
for b in bs_names - set(ALL_BLOCKS):
    err('unexpected blockstate: ' + b)
for f in sorted(os.listdir(bs_dir)):
    if not f.endswith('.json'):
        continue
    bid = f[:-5]
    d = jload(os.path.join(bs_dir, f))
    refs = []
    if 'variants' in d:
        for k, v in d['variants'].items():
            if isinstance(v, list):
                refs += [x['model'] for x in v]
            else:
                refs.append(v['model'])
    elif 'multipart' in d:
        for part in d['multipart']:
            a = part['apply']
            if isinstance(a, list):
                refs += [x['model'] for x in a]
            else:
                refs.append(a['model'])
    else:
        err('blockstate %s has neither variants nor multipart' % bid)
    for r in refs:
        check_model(r, ctx='blockstate ' + bid)

# every mineralindustry model is referenced or intentionally shared (all should be reachable)
# item definitions
items_dir = os.path.join(ASSETS, 'items')
item_names = {f[:-5] for f in os.listdir(items_dir) if f.endswith('.json')}
for it in ALL_ITEMS:
    if it not in item_names:
        err('missing item definition: ' + it)
for it in item_names - set(ALL_ITEMS):
    err('unexpected item definition: ' + it)
for f in sorted(os.listdir(items_dir)):
    d = jload(os.path.join(items_dir, f))
    m = (d.get('model') or {}).get('model')
    if (d.get('model') or {}).get('type') != 'minecraft:model':
        err('item %s: model.type != minecraft:model' % f)
    if not m:
        err('item %s: no model' % f)
    else:
        check_model(m, ctx='item ' + f[:-5])

# every NON-block item must have a models/item entry; block items too
for it in ALL_ITEMS:
    if it not in MODELS.get('item', {}) and ('item/' + it) not in MODELS:
        err('missing models/item/%s.json' % it)

# ---------------------------------------------------------------- 4. loot tables
loot_dir = os.path.join(DATA, NS, 'loot_table', 'blocks')
loot_names = {f[:-5] for f in os.listdir(loot_dir) if f.endswith('.json')}
for b in SOLID_BLOCKS:
    if b not in loot_names:
        err('missing loot table: ' + b)
for b in loot_names - set(SOLID_BLOCKS):
    err('unexpected loot table: ' + b)
for f in sorted(os.listdir(loot_dir)):
    d = jload(os.path.join(loot_dir, f))
    for pool in d.get('pools', []):
        for e in pool.get('entries', []):
            if e.get('type') == 'minecraft:item':
                check_item_id(e['name'], 'loot ' + f)
    if d.get('type') != 'minecraft:block':
        err('loot %s: unexpected type' % f)
# pyrite special
py = jload(os.path.join(loot_dir, 'pyrite_ore.json'))
if len(py['pools']) != 2:
    err('pyrite_ore should have 2 pools')
else:
    if py['pools'][0]['entries'][0]['name'] != 'industry:sulfur_dust' or py['pools'][1]['entries'][0]['name'] != 'industry:sulfur_dust':
        err('pyrite_ore drops wrong item')
    ch = [c for c in py['pools'][1].get('conditions', []) if c.get('condition') == 'minecraft:random_chance']
    if not ch or abs(ch[0].get('chance', 0) - 0.5) > 1e-9:
        err('pyrite_ore second pool needs random_chance 0.5')

# ---------------------------------------------------------------- 5. tags
def load_tag(rel):
    return jload(os.path.join(DATA, rel))

def tag_ids(rel, ctx):
    d = load_tag(rel)
    out = []
    for v in d.get('values', []):
        s = v.get('id') if isinstance(v, dict) else v
        out.append(s)
    if d.get('replace') is not False:
        err('%s: replace must be false' % ctx)
    return out

pk = tag_ids('minecraft/tags/block/mineable/pickaxe.json', 'pickaxe')
if sorted(pk) != sorted('%s:%s' % (NS, b) for b in SOLID_BLOCKS):
    err('pickaxe tag mismatch: missing=%s extra=%s' % (set('%s:%s' % (NS, b) for b in SOLID_BLOCKS) - set(pk), set(pk) - set('%s:%s' % (NS, b) for b in SOLID_BLOCKS)))
st = tag_ids('minecraft/tags/block/needs_stone_tool.json', 'needs_stone_tool')
if sorted(st) != sorted('%s:%s' % (NS, b) for b in STONE_TIER):
    err('needs_stone_tool tag mismatch: %s' % st)
ir = tag_ids('minecraft/tags/block/needs_iron_tool.json', 'needs_iron_tool')
if sorted(ir) != sorted('%s:%s' % (NS, b) for b in IRON_TIER):
    err('needs_iron_tool tag mismatch: %s' % ir)
bb = tag_ids('%s/tags/block/borer_blocked.json' % NS, 'borer_blocked')
for v in bb:
    ns, _, path = v.partition(':')
    if ns == NS and path not in SOLID_BLOCKS:
        err('borer_blocked: unknown own block ' + v)
    if ns == 'industry' and path not in IND_BLOCKS:
        err('borer_blocked: unknown industry block ' + v)
for m in MACHINE_IDS:
    if '%s:%s' % (NS, m) not in bb:
        err('borer_blocked: missing own machine ' + m)

# ---------------------------------------------------------------- 6. lang
zh = jload(os.path.join(ASSETS, 'lang', 'zh_cn.json'))
en = jload(os.path.join(ASSETS, 'lang', 'en_us.json'))
if set(zh) != set(en):
    err('lang key sets differ: zh-only=%s en-only=%s' % (set(zh) - set(en), set(en) - set(zh)))
for bid, z, e, kind in MACHINES:
    if 'block.%s.%s' % (NS, bid) not in zh:
        err('lang missing block key ' + bid)
for oid in ORE_IDS:
    if 'block.%s.%s' % (NS, oid) not in zh:
        err('lang missing block key ' + oid)
for fl in LIQUID_BLOCKS:
    if 'block.%s.%s' % (NS, fl) not in zh:
        err('lang missing liquid block key ' + fl)
for iid, z, e in NON_BLOCK_ITEMS:
    if 'item.%s.%s' % (NS, iid) not in zh:
        err('lang missing item key ' + iid)
for m in FLUIDS:
    if 'fluid_type.%s.molten_%s' % (NS, m) not in zh:
        err('lang missing fluid_type key ' + m)
if 'itemGroup.%s' % NS not in zh or 'itemGroup.%s.main' % NS not in zh:
    err('lang missing itemGroup keys')

scanned = scan_java_keys.scan()
# literals that are NOT translation keys (system properties / logger names)
SCAN_IGNORE = {'mineralindustry.selftest', 'mineralindustry.worldgen.selftest'}
# Literals ending with '.' are concatenation prefixes; literals that are a proper prefix of
# an existing lang key (e.g. `startsWith("...prospector_")` in a self-test) are prefix checks.
# Both are satisfied when at least one lang key starts with the literal.
prefixes = {}
scanned_exact = {}
for k, srcs in scanned.items():
    if k.endswith('.') or (k not in zh and any(x.startswith(k) for x in zh)):
        prefixes[k] = srcs
    else:
        scanned_exact[k] = srcs
missing_lang = sorted(k for k in scanned_exact if k not in zh and k not in SCAN_IGNORE)
ignored_scanned = sorted(k for k in scanned if k in SCAN_IGNORE)
print('scanned Java keys: %d, non-translation literals ignored: %s' % (len(scanned), ignored_scanned))
for k in missing_lang:
    err('lang missing scanned Java key: %s (in %s)' % (k, ','.join(sorted(scanned[k]))))
for k in sorted(prefixes):
    hits = sorted(x for x in zh if x.startswith(k))
    print('dynamic key prefix %s (%s): %d lang keys -> %s' % (k, ','.join(sorted(prefixes[k])), len(hits), ', '.join(hits[:6]) + (' ...' if len(hits) > 6 else '')))
    if not hits:
        err('lang has no key for dynamic prefix %s (in %s)' % (k, ','.join(sorted(prefixes[k]))))
for k in zh:
    if not isinstance(zh[k], str) or not zh[k].strip():
        err('empty zh value for ' + k)
for k in en:
    if not isinstance(en[k], str) or not en[k].strip():
        err('empty en value for ' + k)

# ---------------------------------------------------------------- 7. recipes
rec_dir = os.path.join(DATA, NS, 'recipe')
arc_n = press_n = craft_n = 0
for root, dirs, files in os.walk(rec_dir):
    for f in sorted(files):
        if not f.endswith('.json'):
            continue
        p = os.path.join(root, f)
        rel = os.path.relpath(p, rec_dir).replace('\\', '/')
        d = jload(p)
        t = d.get('type')
        if t == '%s:arc_smelting' % NS:
            arc_n += 1
            for k in ('ingredient', 'fluid', 'amount', 'ticks', 'eu_per_tick'):
                if k not in d:
                    err('arc recipe %s missing %s' % (rel, k))
            ing = d.get('ingredient')
            if isinstance(ing, str):
                check_item_id(ing, 'arc ' + rel)
            elif isinstance(ing, dict):
                if 'item' in ing:
                    check_item_id(ing['item'], 'arc ' + rel)
            else:
                err('arc recipe %s bad ingredient %r' % (rel, ing))
            fl = d.get('fluid', '')
            if not (fl.startswith('%s:molten_' % NS)):
                err('arc recipe %s bad fluid %r' % (rel, fl))
        elif t == '%s:pressing' % NS:
            press_n += 1
            for k in ('fluid', 'metal', 'water', 'mold', 'result', 'ticks', 'eu_per_tick'):
                if k not in d:
                    err('pressing recipe %s missing %s' % (rel, k))
            fl = d.get('fluid', '')
            if not fl.startswith('%s:molten_' % NS):
                err('pressing %s bad fluid %r' % (rel, fl))
            check_item_id(d.get('mold', ''), 'pressing ' + rel)
            res = d.get('result')
            if not isinstance(res, dict) or 'id' not in res:
                err('pressing %s bad result %r' % (rel, res))
            else:
                check_item_id(res['id'], 'pressing ' + rel)
                if res.get('count', 1) < 1:
                    err('pressing %s bad count' % rel)
        elif t in ('minecraft:crafting_shapeless', 'minecraft:crafting_shaped'):
            craft_n += 1
            res = d.get('result', {})
            if not isinstance(res, dict) or 'id' not in res:
                err('recipe %s bad result' % rel)
            else:
                check_item_id(res['id'], 'recipe ' + rel)
            if t == 'minecraft:crafting_shapeless':
                for ing in d.get('ingredients', []):
                    if isinstance(ing, str):
                        check_item_id(ing, 'recipe ' + rel)
            else:
                for k, ing in (d.get('key') or {}).items():
                    if isinstance(ing, str):
                        check_item_id(ing, 'recipe ' + rel)
                pat = d.get('pattern', [])
                if not pat:
                    err('shaped recipe %s empty pattern' % rel)
        else:
            err('recipe %s: unexpected type %r' % (rel, t))
if arc_n != 18:
    err('arc_smelting recipe count %d != 18' % arc_n)
if press_n != 15:
    err('pressing recipe count %d != 15' % press_n)
if craft_n < 24:
    err('crafting recipe count %d < 24' % craft_n)
print('recipes: arc=%d pressing=%d crafting=%d' % (arc_n, press_n, craft_n))

# ---------------------------------------------------------------- 8. worldgen
wg = os.path.join(DATA, NS, 'worldgen')
cf = jload(os.path.join(wg, 'configured_feature', 'veins.json'))
if cf.get('type') != '%s:vein' % NS:
    err('configured_feature veins type wrong')
pf = jload(os.path.join(wg, 'placed_feature', 'veins.json'))
if pf.get('feature') != '%s:veins' % NS:
    err('placed_feature veins feature wrong')
if pf.get('placement') != [{"type": "minecraft:count", "count": 1}]:
    err('placed_feature veins placement wrong: %r' % pf.get('placement'))
pf_dir = os.path.join(wg, 'placed_feature')
our_pf = {f[:-5] for f in os.listdir(pf_dir) if f.endswith('.json')}
bms = os.path.join(DATA, NS, 'neoforge', 'biome_modifier')
rem = jload(os.path.join(bms, 'remove_vanilla_ores.json'))
readd = jload(os.path.join(bms, 'readd_vanilla_ores.json'))
if rem.get('type') != 'neoforge:remove_features' or rem.get('steps') != ['underground_ores'] or rem.get('biomes') != '#minecraft:is_overworld':
    err('remove_vanilla_ores wrong shape')
if readd.get('type') != 'neoforge:add_features' or readd.get('step') != 'underground_ores' or readd.get('biomes') != '#minecraft:is_overworld':
    err('readd_vanilla_ores wrong shape')
if 'mineralindustry:veins' not in readd.get('features', []):
    err('readd_vanilla_ores missing mineralindustry:veins')
for f in rem.get('features', []):
    ns, _, p = f.partition(':')
    if JZ and ('data/%s/worldgen/placed_feature/%s.json' % (ns, p)) not in JNAMES:
        err('remove_vanilla_ores references missing vanilla placed feature ' + f)
for f in readd.get('features', []):
    ns, _, p = f.partition(':')
    if ns == NS and p not in our_pf:
        err('readd_vanilla_ores references missing own placed feature ' + f)
for f in sorted(our_pf):
    d = jload(os.path.join(pf_dir, f + '.json'))
    feat = d.get('feature', '')
    ns, _, p = feat.partition(':')
    if ns == 'minecraft' and JZ and ('data/minecraft/worldgen/configured_feature/%s.json' % p) not in JNAMES:
        err('placed_feature %s references missing vanilla configured feature %s' % (f, feat))
if len(our_pf) != 11:
    err('expected 11 placed features (veins + 10 vanilla), got %d' % len(our_pf))

ff = jload(os.path.join(DATA, 'neoforge', 'data_maps', 'item', 'furnace_fuels.json'))
vals = ff.get('values', {})
if set(vals) != {'mineralindustry:coal_ore_lignite', 'mineralindustry:coal_ore_bituminous', 'mineralindustry:coal_ore_anthracite', 'mineralindustry:coal_ore_coking'}:
    err('furnace_fuels keys wrong: %s' % list(vals))
elif [vals['mineralindustry:coal_ore_lignite']['burn_time'], vals['mineralindustry:coal_ore_bituminous']['burn_time'], vals['mineralindustry:coal_ore_anthracite']['burn_time'], vals['mineralindustry:coal_ore_coking']['burn_time']] != [400, 800, 1600, 800]:
    err('furnace_fuels burn times wrong')
if 'replace' in ff:
    err('furnace_fuels must not have replace')

# ---------------------------------------------------------------- 9. texture coverage report
unused_tex = []
for t in sorted(TEX.get(NS, set())):
    if t.startswith('block/') or t.startswith('item/'):
        pass
used = set()
def collect_tex(ref):
    if not ref.startswith('%s:' % NS):
        return
    key = ref.split(':', 1)[1]
    if key not in MODELS:
        return
    m = MODELS[key]
    for tn, tv in (m.get('textures') or {}).items():
        if isinstance(tv, str) and tv.startswith('%s:' % NS):
            used.add(tv.split(':', 1)[1])
    if m.get('parent'):
        collect_tex(m['parent'])
for k in list(MODELS):
    collect_tex('%s:%s' % (NS, k))
for t in sorted(TEX.get(NS, set())):
    if t.startswith('block/') and t not in used:
        unused_tex.append(t)
print('unused mineralindustry block textures:', unused_tex)

print('WARN:', len(WARN))
for w in WARN:
    print('  WARN', w)
print('ERRORS:', len(ERRORS))
for e in ERRORS:
    print('  ERR', e)
sys.exit(1 if ERRORS else 0)
