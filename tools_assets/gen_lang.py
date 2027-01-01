# -*- coding: utf-8 -*-
"""Generate lang/en_us.json and lang/zh_cn.json.

Block/item/fluid names come from common.py tables; module translation keys
(messages / tooltips / containers) are collected from the module owners and from
scanning Java sources (see scan_java_keys.py + validate_assets.py).  Keys that
are scanned but not listed here are reported by validate_assets.py.
"""
import os, json, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import *

LANG = os.path.join(ASSETS, 'lang')

def dump(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        json.dump(obj, f, ensure_ascii=False, indent=2)
        f.write('\n')

def base_keys():
    """key -> (zh, en)"""
    k = {}

    def add(key, zh, en):
        if key in k:
            raise SystemExit('duplicate lang key: ' + key)
        k[key] = (zh, en)

    # ---- blocks (block.* for all 35; item.* alias for the 32 block items)
    for oid, zh, en, metal, mb, tier in ORES:
        add('block.%s.%s' % (NS, oid), zh, en)
        add('item.%s.%s' % (NS, oid), zh, en)
    for bid, zh, en, kind in MACHINES:
        add('block.%s.%s' % (NS, bid), zh, en)
        add('item.%s.%s' % (NS, bid), zh, en)
    for fl in LIQUID_BLOCKS:
        m = fl.split('_', 1)[1]
        add('block.%s.%s' % (NS, fl), FLUID_ZH[m], FLUID_EN[m])

    # ---- non-block items
    for iid, zh, en in NON_BLOCK_ITEMS:
        add('item.%s.%s' % (NS, iid), zh, en)

    # ---- fluids: source + flowing, fluid_type + fluid
    for m in FLUIDS:
        zh, en = FLUID_ZH[m], FLUID_EN[m]
        add('fluid_type.%s.molten_%s' % (NS, m), zh, en)
        add('fluid.%s.molten_%s' % (NS, m), zh, en)
        add('fluid.%s.molten_%s_flowing' % (NS, m), zh, en)

    # ---- creative tab
    add('itemGroup.%s' % NS, '矿物工业', 'Mineral Industry')
    add('itemGroup.%s.main' % NS, '矿物工业', 'Mineral Industry')
    return k

# Module keys.  zh/en exactly as sent by the module owners.
EXTRA = {
    # ---- smeltery (arc furnace)
    'mineralindustry.container.arc_furnace': ('电弧冶炼炉', 'Arc Furnace'),
    'mineralindustry.arc.status.idle': ('待机', 'Idle'),
    'mineralindustry.arc.status.working': ('运行中', 'Working'),
    'mineralindustry.arc.status.no_power': ('缺电', 'No Power'),
    'mineralindustry.arc.status.tank_full': ('无空间', 'Tank Full'),
    'mineralindustry.arc.status.paused': ('红石暂停', 'Paused by Redstone'),
    'mineralindustry.arc.status.invalid': ('结构不完整', 'Incomplete Structure'),
    'mineralindustry.arc.label.queue': ('待熔 %s', 'Queue %s'),
    'mineralindustry.arc.tooltip.energy': ('能量：%s / %s EU', 'Energy: %s / %s EU'),
    'mineralindustry.arc.tooltip.fluid': ('金属液：%s / %s mB', 'Metal: %s / %s mB'),
    'mineralindustry.arc.tooltip.layer': ('%s：%s mB', '%s: %s mB'),
    'mineralindustry.message.arc.queue_full': ('队列已满', 'Queue is full'),
    'mineralindustry.message.arc.not_smeltable': ('该物品无法在电弧冶炼炉中熔炼', 'This item cannot be smelted in the arc furnace'),
    'mineralindustry.message.arc.queued': ('已加入熔炼队列', 'Queued for smelting'),
    'mineralindustry.message.arc.power_hint': ('用电线连接电源口为冶炼炉供电', 'Connect a power cable to the power port'),
    'mineralindustry.message.arc.output_empty': ('底层没有可排出的金属液', 'No liquid at the bottom layer'),
    'mineralindustry.message.arc.need_bucket': ('手持空桶右键抽取底层金属液', 'Right-click with an empty bucket to drain the bottom layer'),
    'mineralindustry.message.arc.structure_invalid': ('结构不完整：无法操作', 'Structure incomplete: cannot operate'),

    # ---- press
    'mineralindustry.container.press_power': ('冲压机', 'Press'),
    'mineralindustry.message.idle': ('待机', 'Idle'),
    'mineralindustry.message.running': ('运行中', 'Running'),
    'mineralindustry.message.no_mold': ('请放模具', 'Insert a mold'),
    'mineralindustry.message.no_metal': ('缺金属液', 'No molten metal'),
    'mineralindustry.message.no_water': ('缺水', 'No water'),
    'mineralindustry.message.no_power': ('缺电', 'No power'),
    'mineralindustry.message.output_full': ('输出满', 'Output full'),
    'mineralindustry.message.paused': ('红石暂停', 'Paused by redstone'),
    'mineralindustry.message.invalid': ('结构不全', 'Incomplete structure'),
    'mineralindustry.label.energy': ('能量', 'Energy'),
    'mineralindustry.label.fluid': ('熔融金属', 'Molten metal'),
    'mineralindustry.label.water': ('水', 'Water'),
    'mineralindustry.label.mold': ('模具', 'Mold'),
    'mineralindustry.label.progress': ('进度', 'Progress'),

    # ---- borer
    'mineralindustry.container.borer_core': ('掘进采矿机', 'Borer Core'),
    'mineralindustry.label.drill': ('钻头', 'Drill'),
    'mineralindustry.label.fuel': ('燃料', 'Fuel'),
    'mineralindustry.label.rail': ('铁轨', 'Rail'),
    'mineralindustry.label.roadbed': ('路基', 'Roadbed'),
    'mineralindustry.tooltip.borer_drill.max_hardness': ('最大硬度：%s', 'Max Hardness: %s'),
    'mineralindustry.tooltip.borer_drill.speed': ('挖掘速度：%s', 'Mining Speed: %s'),

    # ---- shared generic status words (borer + fallback vocabulary from guide section 10)
    'mineralindustry.message.working': ('运行中', 'Working'),
    'mineralindustry.message.waiting': ('等待中', 'Waiting'),
    'mineralindustry.message.no_input': ('无原料', 'No input'),
    'mineralindustry.message.no_space': ('无空间', 'No space'),
    'mineralindustry.message.no_energy': ('缺电', 'No power'),
    'mineralindustry.message.no_recipe': ('无配方', 'No recipe'),
    'mineralindustry.message.no_fuel': ('缺燃料', 'No Fuel'),
    'mineralindustry.message.no_drill': ('缺钻头', 'No Drill'),
    'mineralindustry.message.no_rail': ('缺铁轨', 'No Rail'),
    'mineralindustry.message.no_roadbed': ('缺路基', 'No Roadbed'),
    'mineralindustry.message.storage_full': ('产物仓已满', 'Storage Full'),
    'mineralindustry.message.obstructed': ('前方受阻', 'Obstructed'),
    'mineralindustry.message.tank_full': ('无空间', 'Tank full'),

    # ---- GUI generic keys (guide section 10 gui.mineralindustry.*)
    'gui.mineralindustry.title': ('矿物工业', 'Mineral Industry'),
    'gui.mineralindustry.energy': ('能量：%s / %s EU', 'Energy: %s / %s EU'),
    'gui.mineralindustry.fluid': ('%s / %s mB', '%s / %s mB'),
    'gui.mineralindustry.no_fluid': ('空', 'Empty'),
    'gui.mineralindustry.progress': ('进度：%s%%', 'Progress: %s%%'),
    'gui.mineralindustry.status.idle': ('待机', 'Idle'),
    'gui.mineralindustry.status.working': ('运行中', 'Working'),
    'gui.mineralindustry.status.running': ('运行中', 'Running'),
    'gui.mineralindustry.status.no_power': ('缺电', 'No Power'),
    'gui.mineralindustry.status.no_energy': ('缺电', 'No Power'),
    'gui.mineralindustry.status.no_fuel': ('缺燃料', 'No Fuel'),
    'gui.mineralindustry.status.no_drill': ('缺钻头', 'No Drill'),
    'gui.mineralindustry.status.no_rail': ('缺铁轨', 'No Rail'),
    'gui.mineralindustry.status.no_roadbed': ('缺路基', 'No Roadbed'),
    'gui.mineralindustry.status.storage_full': ('产物仓已满', 'Output Full'),
    'gui.mineralindustry.status.output_full': ('输出满', 'Output Full'),
    'gui.mineralindustry.status.obstructed': ('前方受阻', 'Obstructed'),
    'gui.mineralindustry.status.paused': ('已暂停', 'Paused'),
    'gui.mineralindustry.status.invalid': ('结构不完整', 'Incomplete Structure'),
    'gui.mineralindustry.status.no_mold': ('缺模具', 'No Mold'),
    'gui.mineralindustry.status.no_metal': ('缺金属液', 'No Molten Metal'),
    'gui.mineralindustry.status.no_water': ('缺水', 'No Water'),
    'gui.mineralindustry.status.tank_full': ('无空间', 'Tank Full'),
    'gui.mineralindustry.status.no_input': ('无原料', 'No Input'),
    'gui.mineralindustry.status.no_recipe': ('无配方', 'No Recipe'),
    'gui.mineralindustry.status.no_space': ('无空间', 'No Space'),
    'gui.mineralindustry.status.waiting': ('等待中', 'Waiting'),
}

# ---- prospector (worldgen module) keys: exact names/arg order from worldgen owner
PROSPECTOR = {
    'mineralindustry.message.prospector_found': (
        '最近的矿脉：%s · %s %s 格 · 深度 %s ~ %s · %s',
        'Nearest vein: %s · %s %s blocks · depth %s ~ %s · %s'),
    'mineralindustry.message.prospector_near': ('就在脚下', 'Right underfoot'),
    'mineralindustry.message.prospector_none': ('%s 格内未发现矿脉', 'No veins found within %s blocks'),
    'mineralindustry.message.prospector_cooldown': ('勘探锤还在冷却中', 'The prospector is still cooling down'),
}
DIRECTIONS = [
    ('north', '北', 'North'), ('northeast', '东北', 'Northeast'), ('east', '东', 'East'),
    ('southeast', '东南', 'Southeast'), ('south', '南', 'South'), ('southwest', '西南', 'Southwest'),
    ('west', '西', 'West'), ('northwest', '西北', 'Northwest'),
]
GRADES = [
    ('poor', '贫矿', 'Poor'), ('medium', '中矿', 'Medium'), ('rich', '富矿', 'Rich'),
    ('fine', '精矿', 'Fine'), ('fuel', '燃料', 'Fuel'), ('sulfur', '硫矿', 'Sulfur'),
]

def prospector_keys():
    k = dict(PROSPECTOR)
    for oid, zh, en, metal, mb, tier in ORES:
        ven_en = en[:-3] + 'Vein' if en.endswith(' Ore') else en + ' Vein'
        k['mineralindustry.vein.' + oid] = (zh, ven_en)
    for d, zh, en in DIRECTIONS:
        k['mineralindustry.direction.' + d] = (zh, en)
    for g, zh, en in GRADES:
        k['mineralindustry.grade.' + g] = (zh, en)
    return k

def main():
    EXTRA.update(prospector_keys())
    zh = {}
    en = {}
    kv = base_keys()
    for key, (z, e) in kv.items():
        zh[key] = z
        en[key] = e
    for key, (z, e) in EXTRA.items():
        zh[key] = z
        en[key] = e
    # report scanned Java keys that are not covered here (printed by validate too)
    dump(os.path.join(LANG, 'zh_cn.json'), zh)
    dump(os.path.join(LANG, 'en_us.json'), en)
    print('gen_lang: %d keys' % len(zh))

if __name__ == '__main__':
    main()
