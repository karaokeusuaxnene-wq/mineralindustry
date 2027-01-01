# -*- coding: utf-8 -*-
"""Shared data tables for mineralindustry asset generation."""
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'src', 'main', 'resources')
ASSETS = os.path.join(RES, 'assets', 'mineralindustry')
DATA = os.path.join(RES, 'data')
NS = 'mineralindustry'

# id, zh, en, metal(None for coal/pyrite), mB per block, pickaxe tier
ORES = [
    ("iron_ore_poor", "贫铁矿脉", "Poor Iron Ore", "iron", 1, "stone"),
    ("iron_ore_limonite", "褐铁矿脉", "Limonite Ore", "iron", 3, "stone"),
    ("iron_ore_hematite", "赤铁矿脉", "Hematite Ore", "iron", 5, "iron"),
    ("iron_ore_magnetite", "磁铁矿脉", "Magnetite Ore", "iron", 8, "iron"),
    ("copper_ore_malachite", "孔雀石矿脉", "Malachite Ore", "copper", 1, "stone"),
    ("copper_ore_chalcopyrite", "黄铜矿脉", "Chalcopyrite Ore", "copper", 3, "stone"),
    ("copper_ore_chalcocite", "辉铜矿脉", "Chalcocite Ore", "copper", 5, "iron"),
    ("copper_ore_cuprite", "赤铜矿脉", "Cuprite Ore", "copper", 8, "iron"),
    ("gold_ore_placer", "砂金矿脉", "Placer Gold Ore", "gold", 1, "iron"),
    ("gold_ore_electrum", "银金矿脉", "Electrum Ore", "gold", 3, "iron"),
    ("gold_ore_calaverite", "碲金矿脉", "Calaverite Ore", "gold", 5, "iron"),
    ("gold_ore_native", "自然金矿脉", "Native Gold Ore", "gold", 8, "iron"),
    ("coal_ore_lignite", "褐煤矿脉", "Lignite Ore", None, 0, "stone"),
    ("coal_ore_bituminous", "烟煤矿脉", "Bituminous Coal Ore", None, 0, "stone"),
    ("coal_ore_anthracite", "无烟煤矿脉", "Anthracite Ore", None, 0, "iron"),
    ("coal_ore_coking", "焦煤矿脉", "Coking Coal Ore", None, 0, "iron"),
    ("pyrite_ore", "黄铁矿脉", "Pyrite Ore", None, 0, "stone"),
]
ORE_IDS = [o[0] for o in ORES]

# machine / structure / pipe / roadbed blocks: id, zh, en, state kind
# state kind: 'facing' (facing 4-way), 'pipe' (6 bool multipart), 'plain'
MACHINES = [
    ("arc_furnace_base", "电弧炉底座", "Arc Furnace Base", "plain"),
    ("arc_furnace_wall", "电弧炉壁", "Arc Furnace Wall", "plain"),
    ("arc_furnace_arc", "电弧发生器", "Arc Generator", "facing"),
    ("arc_furnace_input", "加料口", "Arc Furnace Input Port", "facing"),
    ("arc_furnace_output", "出料口", "Arc Furnace Output Port", "facing"),
    ("arc_furnace_power", "电力接口", "Arc Furnace Power Port", "facing"),
    ("press_casing", "冲压机机械外壳", "Press Casing", "plain"),
    ("press_power", "冲压机动力元件", "Press Power Unit", "facing"),
    ("press_launder", "冲压机导流槽", "Press Launder", "plain"),
    ("press_water", "冲压机储水槽", "Press Water Tank", "facing"),
    ("press_mold", "冲压机模板槽", "Press Mold Slot", "facing"),
    ("hot_pipe", "高温管道", "Hot Pipe", "pipe"),
    ("borer_casing", "掘进机外壳", "Borer Casing", "facing"),
    ("borer_core", "掘进机主控", "Borer Core", "facing"),
    ("roadbed", "路基", "Roadbed", "plain"),
]
MACHINE_IDS = [m[0] for m in MACHINES]

FLUIDS = ["iron", "copper", "gold"]
FLUID_ZH = {"iron": "熔融铁", "copper": "熔融铜", "gold": "熔融金"}
FLUID_EN = {"iron": "Molten Iron", "copper": "Molten Copper", "gold": "Molten Gold"}
LIQUID_BLOCKS = ["molten_iron", "molten_copper", "molten_gold"]

SOLID_BLOCKS = ORE_IDS + MACHINE_IDS          # 32
ALL_BLOCKS = SOLID_BLOCKS + LIQUID_BLOCKS     # 35

# non-block items: id, zh, en
NON_BLOCK_ITEMS = [
    ("molten_iron_bucket", "熔融铁桶", "Molten Iron Bucket"),
    ("molten_copper_bucket", "熔融铜桶", "Molten Copper Bucket"),
    ("molten_gold_bucket", "熔融金桶", "Molten Gold Bucket"),
    ("prospector", "勘探锤", "Prospector"),
    ("iron_plate", "铁板", "Iron Plate"),
    ("iron_rod", "铁棒", "Iron Rod"),
    ("iron_gear", "铁齿轮", "Iron Gear"),
    ("copper_plate", "铜板", "Copper Plate"),
    ("copper_rod", "铜棒", "Copper Rod"),
    ("copper_gear", "铜齿轮", "Copper Gear"),
    ("gold_plate", "金板", "Gold Plate"),
    ("gold_rod", "金棒", "Gold Rod"),
    ("gold_gear", "金齿轮", "Gold Gear"),
    ("mold_base", "模具基体", "Mold Base"),
    ("mold_ingot", "锭模具", "Ingot Mold"),
    ("mold_block", "块模具", "Block Mold"),
    ("mold_plate", "板模具", "Plate Mold"),
    ("mold_rod", "棒模具", "Rod Mold"),
    ("mold_gear", "齿轮模具", "Gear Mold"),
    ("borer_drill_steel", "钢制掘进钻头", "Steel Drill"),
    ("borer_drill_tungsten", "钨钢掘进钻头", "Tungsten Steel Drill"),
]
NON_BLOCK_ITEM_IDS = [i[0] for i in NON_BLOCK_ITEMS]
ALL_ITEMS = SOLID_BLOCKS + NON_BLOCK_ITEM_IDS  # 53 item ids

# industry machine / structure block ids (all industry blocks except its 3 ores and 2 fluid blocks)
INDUSTRY_MACHINE_IDS = [
    "advanced_energy_storage", "advanced_wireless_transmitter", "auto_brewery",
    "basic_wireless_transmitter", "bread_maker", "c4_bomb", "chemical_bomb",
    "chemical_plant", "copper_wire", "creative_energy",
    "digital_mining_frame", "digital_mining_machine", "digital_mining_panel",
    "digital_mining_port", "ehv_transformer", "electric_lamp", "electric_oven",
    "energy_storage", "farm_core", "farm_frame", "fuel_generator", "fuel_inlet",
    "gold_wire", "heat_engine_unit", "high_freq_wireless_transmitter",
    "high_speed_logistics_pipe", "holo_core_base", "holo_core_casing",
    "holo_core_console", "holo_core_controller", "holo_core_corner_base",
    "holo_core_corner_mid", "holo_core_corner_top", "holo_core_ring",
    "holo_core_screen", "holo_core_vent", "hv_transformer", "large_tank",
    "logistics_pipe", "low_resistance_wire", "medium_tank", "mining_machine",
    "power_output", "precision_fab_base", "precision_fab_brand",
    "precision_fab_controller", "precision_fab_panel", "precision_fab_port",
    "precision_fab_service", "precision_fab_signal", "precision_fab_window",
    "precision_table", "pump", "small_combustion_engine", "small_crusher",
    "small_tank", "super_energy_storage", "superconductor_wire", "transformer",
    "ultra_speed_logistics_pipe",
]

# blocks per pickaxe tier
STONE_TIER = ["iron_ore_poor", "iron_ore_limonite", "copper_ore_malachite",
              "copper_ore_chalcopyrite", "coal_ore_lignite", "coal_ore_bituminous",
              "pyrite_ore"]
IRON_TIER = ["iron_ore_hematite", "iron_ore_magnetite", "copper_ore_chalcocite",
             "copper_ore_cuprite", "gold_ore_placer", "gold_ore_electrum",
             "gold_ore_calaverite", "gold_ore_native", "coal_ore_anthracite",
             "coal_ore_coking"]

# blocks that are rotated by facing (front texture faces north in model)
FACING_BLOCKS = [m[0] for m in MACHINES if m[3] == 'facing']
