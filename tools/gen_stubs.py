# -*- coding: utf-8 -*-
"""Temporary: generate minimal compiling stubs for module classes (replaced by module owners)."""
import os

ROOT = r"E:\ATX AI Work\2026-12-31-12-22-16\mineralindustry\src\main\java\com\toolkit\mineralindustry"


def w(rel, text):
    p = os.path.join(ROOT, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        f.write(text)


# ---- blocks ----
facing_be_blocks = {
    "ArcFurnaceArcBlock": ("ARC_FURNACE", "ArcFurnaceBlockEntity"),
    "ArcFurnaceInputBlock": ("ARC_FURNACE_PART", "ArcFurnacePartBlockEntity"),
    "ArcFurnaceOutputBlock": ("ARC_FURNACE_PART", "ArcFurnacePartBlockEntity"),
    "ArcFurnacePowerBlock": ("ARC_FURNACE_PART", "ArcFurnacePartBlockEntity"),
    "PressPowerBlock": ("PRESS_POWER", "PressPowerBlockEntity"),
    "PressWaterBlock": ("PRESS_WATER", "PressWaterBlockEntity"),
    "PressMoldBlock": ("PRESS_MOLD", "PressMoldBlockEntity"),
    "BorerCoreBlock": ("BORER_CORE", "BorerCoreBlockEntity"),
}
for cls, (reg, be) in facing_be_blocks.items():
    w(f"block/{cls}.java", f"""package com.toolkit.mineralindustry.block;

import com.mojang.serialization.MapCodec;
import com.toolkit.mineralindustry.MineralBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class {cls} extends HorizontalFacingBlock implements EntityBlock {{
    public {cls}(Properties properties) {{
        super(properties);
    }}

    @Override
    protected MapCodec<? extends HorizontalFacingBlock> codec() {{
        return simpleCodec({cls}::new);
    }}

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {{
        return new {be}(pos, state);
    }}
}}
""")

plain_facing = ["BorerCasingBlock"]
for cls in plain_facing:
    w(f"block/{cls}.java", f"""package com.toolkit.mineralindustry.block;

import com.mojang.serialization.MapCodec;

public class {cls} extends HorizontalFacingBlock {{
    public {cls}(Properties properties) {{
        super(properties);
    }}

    @Override
    protected MapCodec<? extends HorizontalFacingBlock> codec() {{
        return simpleCodec({cls}::new);
    }}
}}
""")

# launder / pipe: plain Block with BE
for cls, reg, be in [("PressLaunderBlock", "PRESS_LAUNDER", "PressLaunderBlockEntity"), ("HotPipeBlock", "HOT_PIPE", "HotPipeBlockEntity")]:
    w(f"block/{cls}.java", f"""package com.toolkit.mineralindustry.block;

import com.mojang.serialization.MapCodec;
import com.toolkit.mineralindustry.MineralBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class {cls} extends Block implements EntityBlock {{
    public {cls}(Properties properties) {{
        super(properties);
    }}

    @Override
    protected MapCodec<? extends Block> codec() {{
        return simpleCodec({cls}::new);
    }}

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {{
        return new {be}(pos, state);
    }}
}}
""")

# block entities
bes = [
    ("ArcFurnaceBlockEntity", "ARC_FURNACE"),
    ("ArcFurnacePartBlockEntity", "ARC_FURNACE_PART"),
    ("PressPowerBlockEntity", "PRESS_POWER"),
    ("PressLaunderBlockEntity", "PRESS_LAUNDER"),
    ("PressWaterBlockEntity", "PRESS_WATER"),
    ("PressMoldBlockEntity", "PRESS_MOLD"),
    ("HotPipeBlockEntity", "HOT_PIPE"),
    ("BorerCoreBlockEntity", "BORER_CORE"),
]
for cls, reg in bes:
    w(f"block/{cls}.java", f"""package com.toolkit.mineralindustry.block;

import com.toolkit.mineralindustry.MineralBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class {cls} extends BlockEntity {{
    public {cls}(BlockPos pos, BlockState state) {{
        super(MineralBlockEntities.{reg}.get(), pos, state);
    }}
}}
""")

# menus
for cls in ["ArcFurnaceMenu", "PressPowerMenu", "BorerCoreMenu"]:
    w(f"menu/{cls}.java", f"""package com.toolkit.mineralindustry.menu;

import com.toolkit.mineralindustry.MineralMenus;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

public class {cls} extends AbstractContainerMenu {{
    public {cls}(int id, Inventory inv) {{
        super(MineralMenus.ARC_FURNACE.get(), id);
    }}

    @Override
    public ItemStack quickMoveStack(Player player, int index) {{
        return ItemStack.EMPTY;
    }}

    @Override
    public boolean stillValid(Player player) {{
        return true;
    }}
}}
""")

# items
w("item/ProspectorItem.java", """package com.toolkit.mineralindustry.item;

import net.minecraft.world.item.Item;

public class ProspectorItem extends Item {
    public ProspectorItem(Properties properties) {
        super(properties);
    }
}
""")
w("item/BorerDrillItem.java", """package com.toolkit.mineralindustry.item;

import net.minecraft.world.item.Item;

public class BorerDrillItem extends Item {
    private final float maxHardness;
    private final float speed;

    public BorerDrillItem(float maxHardness, float speed, Properties properties) {
        super(properties);
        this.maxHardness = maxHardness;
        this.speed = speed;
    }

    public float maxHardness() {
        return maxHardness;
    }

    public float speed() {
        return speed;
    }
}
""")

# worldgen feature
w("worldgen/VeinFeature.java", """package com.toolkit.mineralindustry.worldgen;

import com.mojang.serialization.Codec;

import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public class VeinFeature extends Feature<NoneFeatureConfiguration> {
    public VeinFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        return false;
    }
}
""")

# selftest stubs
for cls in ["ArcSelfTest", "PressSelfTest", "BorerSelfTest", "WorldgenSelfTest"]:
    w(f"selftest/{cls}.java", f"""package com.toolkit.mineralindustry.selftest;

import net.minecraft.server.level.ServerLevel;

public final class {cls} {{
    private {cls}() {{
    }}

    public static void run(ServerLevel level, int x, int y, int z) {{
    }}
}}
""")
print("stubs done")
