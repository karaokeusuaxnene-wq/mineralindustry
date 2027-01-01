package com.toolkit.mineralindustry;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import com.toolkit.mineralindustry.item.BorerDrillItem;
import com.toolkit.mineralindustry.item.ProspectorItem;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class MineralItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MineralIndustryMod.MODID);
    public static final List<DeferredItem<?>> CREATIVE = new ArrayList<>();

    private static <T extends Item> DeferredItem<T> reg(String name, Function<Item.Properties, T> factory, UnaryOperator<Item.Properties> props) {
        DeferredItem<T> item = ITEMS.registerItem(name, factory, props);
        CREATIVE.add(item);
        return item;
    }

    private static DeferredItem<BlockItem> block(DeferredBlock<?> block) {
        DeferredItem<BlockItem> item = ITEMS.registerSimpleBlockItem(block, () -> new Item.Properties());
        CREATIVE.add(item);
        return item;
    }

    // ---------------- 方块物品（32） ----------------
    public static final DeferredItem<BlockItem> IRON_ORE_POOR = block(MineralBlocks.IRON_ORE_POOR);
    public static final DeferredItem<BlockItem> IRON_ORE_LIMONITE = block(MineralBlocks.IRON_ORE_LIMONITE);
    public static final DeferredItem<BlockItem> IRON_ORE_HEMATITE = block(MineralBlocks.IRON_ORE_HEMATITE);
    public static final DeferredItem<BlockItem> IRON_ORE_MAGNETITE = block(MineralBlocks.IRON_ORE_MAGNETITE);
    public static final DeferredItem<BlockItem> COPPER_ORE_MALACHITE = block(MineralBlocks.COPPER_ORE_MALACHITE);
    public static final DeferredItem<BlockItem> COPPER_ORE_CHALCOPYRITE = block(MineralBlocks.COPPER_ORE_CHALCOPYRITE);
    public static final DeferredItem<BlockItem> COPPER_ORE_CHALCOCITE = block(MineralBlocks.COPPER_ORE_CHALCOCITE);
    public static final DeferredItem<BlockItem> COPPER_ORE_CUPRITE = block(MineralBlocks.COPPER_ORE_CUPRITE);
    public static final DeferredItem<BlockItem> GOLD_ORE_PLACER = block(MineralBlocks.GOLD_ORE_PLACER);
    public static final DeferredItem<BlockItem> GOLD_ORE_ELECTRUM = block(MineralBlocks.GOLD_ORE_ELECTRUM);
    public static final DeferredItem<BlockItem> GOLD_ORE_CALAVERITE = block(MineralBlocks.GOLD_ORE_CALAVERITE);
    public static final DeferredItem<BlockItem> GOLD_ORE_NATIVE = block(MineralBlocks.GOLD_ORE_NATIVE);
    public static final DeferredItem<BlockItem> COAL_ORE_LIGNITE = block(MineralBlocks.COAL_ORE_LIGNITE);
    public static final DeferredItem<BlockItem> COAL_ORE_BITUMINOUS = block(MineralBlocks.COAL_ORE_BITUMINOUS);
    public static final DeferredItem<BlockItem> COAL_ORE_ANTHRACITE = block(MineralBlocks.COAL_ORE_ANTHRACITE);
    public static final DeferredItem<BlockItem> COAL_ORE_COKING = block(MineralBlocks.COAL_ORE_COKING);
    public static final DeferredItem<BlockItem> PYRITE_ORE = block(MineralBlocks.PYRITE_ORE);

    public static final DeferredItem<BlockItem> ARC_FURNACE_BASE = block(MineralBlocks.ARC_FURNACE_BASE);
    public static final DeferredItem<BlockItem> ARC_FURNACE_WALL = block(MineralBlocks.ARC_FURNACE_WALL);
    public static final DeferredItem<BlockItem> ARC_FURNACE_ARC = block(MineralBlocks.ARC_FURNACE_ARC);
    public static final DeferredItem<BlockItem> ARC_FURNACE_INPUT = block(MineralBlocks.ARC_FURNACE_INPUT);
    public static final DeferredItem<BlockItem> ARC_FURNACE_OUTPUT = block(MineralBlocks.ARC_FURNACE_OUTPUT);
    public static final DeferredItem<BlockItem> ARC_FURNACE_POWER = block(MineralBlocks.ARC_FURNACE_POWER);

    public static final DeferredItem<BlockItem> PRESS_CASING = block(MineralBlocks.PRESS_CASING);
    public static final DeferredItem<BlockItem> PRESS_POWER = block(MineralBlocks.PRESS_POWER);
    public static final DeferredItem<BlockItem> PRESS_LAUNDER = block(MineralBlocks.PRESS_LAUNDER);
    public static final DeferredItem<BlockItem> PRESS_WATER = block(MineralBlocks.PRESS_WATER);
    public static final DeferredItem<BlockItem> PRESS_MOLD = block(MineralBlocks.PRESS_MOLD);

    public static final DeferredItem<BlockItem> HOT_PIPE = block(MineralBlocks.HOT_PIPE);

    // 掘进采矿机：单物品整机（3×3×2）。外壳 borer_casing 只是结构件，不再有物品/配方/掉落表。
    public static final DeferredItem<com.toolkit.mineralindustry.item.BorerPlacerItem> BORER_CORE =
            reg("borer_core", props -> new com.toolkit.mineralindustry.item.BorerPlacerItem(MineralBlocks.BORER_CORE.get(), props),
                    props -> props.stacksTo(1));
    public static final DeferredItem<BlockItem> ROADBED = block(MineralBlocks.ROADBED);

    // ---------------- 非 BlockItem（21） ----------------
    public static final DeferredItem<ProspectorItem> PROSPECTOR = reg("prospector", ProspectorItem::new, props -> props.stacksTo(1));
    public static final DeferredItem<BorerDrillItem> BORER_DRILL_STEEL = reg("borer_drill_steel",
            props -> new BorerDrillItem(5.0F, 1.0F, props), props -> props.durability(4096).stacksTo(1));
    public static final DeferredItem<BorerDrillItem> BORER_DRILL_TUNGSTEN = reg("borer_drill_tungsten",
            props -> new BorerDrillItem(30.0F, 2.0F, props), props -> props.durability(16384).stacksTo(1));

    public static final DeferredItem<Item> IRON_PLATE = reg("iron_plate", Item::new, p -> p);
    public static final DeferredItem<Item> IRON_ROD = reg("iron_rod", Item::new, p -> p);
    public static final DeferredItem<Item> IRON_GEAR = reg("iron_gear", Item::new, p -> p);
    public static final DeferredItem<Item> COPPER_PLATE = reg("copper_plate", Item::new, p -> p);
    public static final DeferredItem<Item> COPPER_ROD = reg("copper_rod", Item::new, p -> p);
    public static final DeferredItem<Item> COPPER_GEAR = reg("copper_gear", Item::new, p -> p);
    public static final DeferredItem<Item> GOLD_PLATE = reg("gold_plate", Item::new, p -> p);
    public static final DeferredItem<Item> GOLD_ROD = reg("gold_rod", Item::new, p -> p);
    public static final DeferredItem<Item> GOLD_GEAR = reg("gold_gear", Item::new, p -> p);

    public static final DeferredItem<Item> MOLD_BASE = reg("mold_base", Item::new, p -> p);
    public static final DeferredItem<Item> MOLD_INGOT = reg("mold_ingot", Item::new, p -> p);
    public static final DeferredItem<Item> MOLD_BLOCK = reg("mold_block", Item::new, p -> p);
    public static final DeferredItem<Item> MOLD_PLATE = reg("mold_plate", Item::new, p -> p);
    public static final DeferredItem<Item> MOLD_ROD = reg("mold_rod", Item::new, p -> p);
    public static final DeferredItem<Item> MOLD_GEAR = reg("mold_gear", Item::new, p -> p);

    /** 桶（3）在 MineralFluids 注册；由 MineralTabs / 外部引用，这里提供访问。 */
    public static List<DeferredItem<?>> allForTab() {
        List<DeferredItem<?>> list = new ArrayList<>(CREATIVE);
        list.add(MineralFluids.MOLTEN_IRON_BUCKET);
        list.add(MineralFluids.MOLTEN_COPPER_BUCKET);
        list.add(MineralFluids.MOLTEN_GOLD_BUCKET);
        return list;
    }

    private MineralItems() {
    }
}
