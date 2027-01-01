package com.toolkit.mineralindustry;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class MineralConfig {
    public static final ModConfigSpec SPEC;

    // veins
    public static final ModConfigSpec.IntValue VEIN_DENSITY_PERCENT;
    // prospector
    public static final ModConfigSpec.IntValue PROSPECTOR_SEARCH_RADIUS;
    public static final ModConfigSpec.IntValue PROSPECTOR_COOLDOWN_TICKS;
    // smeltery
    public static final ModConfigSpec.IntValue SMELTERY_FLUID_PER_BLOCK;
    public static final ModConfigSpec.IntValue SMELTERY_MAX_WALL_HEIGHT;
    public static final ModConfigSpec.IntValue SMELTERY_POWER;
    public static final ModConfigSpec.IntValue SMELTERY_BUFFER;
    public static final ModConfigSpec.BooleanValue SMELTERY_PAUSE_ON_REDSTONE;
    public static final ModConfigSpec.IntValue SMELTERY_AUTO_PUSH_INTERVAL;
    public static final ModConfigSpec.IntValue SMELTERY_MAX_PUSH_PER_INTERVAL;
    public static final ModConfigSpec.BooleanValue SMELTERY_GANTRY_ENABLED;
    public static final ModConfigSpec.BooleanValue SMELTERY_ARC_ENABLED;
    // hot pipe
    public static final ModConfigSpec.IntValue HOT_PIPE_RATE;
    public static final ModConfigSpec.IntValue HOT_PIPE_MAX_LENGTH;
    // press
    public static final ModConfigSpec.IntValue PRESS_POWER;
    public static final ModConfigSpec.IntValue PRESS_BUFFER;
    public static final ModConfigSpec.IntValue PRESS_MOLTEN_CAPACITY;
    public static final ModConfigSpec.IntValue PRESS_WATER_CAPACITY;
    public static final ModConfigSpec.BooleanValue PRESS_PAUSE_ON_REDSTONE;
    public static final ModConfigSpec.BooleanValue PRESS_STEAM_PARTICLES;
    // borer
    public static final ModConfigSpec.IntValue BORER_BASE_TICKS_PER_HARDNESS;
    public static final ModConfigSpec.IntValue BORER_MIN_TICKS_PER_BLOCK;
    public static final ModConfigSpec.IntValue BORER_MOVE_TICKS;
    public static final ModConfigSpec.BooleanValue BORER_PAUSE_ON_REDSTONE;
    public static final ModConfigSpec.BooleanValue BORER_HARDCORE_RAILS;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("veins");
        VEIN_DENSITY_PERCENT = b.defineInRange("veinDensityPercent", 100, 0, 1000);
        b.pop();
        b.push("prospector");
        PROSPECTOR_SEARCH_RADIUS = b.defineInRange("searchRadius", 96, 8, 512);
        PROSPECTOR_COOLDOWN_TICKS = b.defineInRange("cooldownTicks", 20, 0, 1200);
        b.pop();
        b.push("smeltery");
        SMELTERY_FLUID_PER_BLOCK = b.defineInRange("fluidPerBlock", 10000, 100, 10000000);
        SMELTERY_MAX_WALL_HEIGHT = b.defineInRange("maxWallHeight", 8, 1, 32);
        SMELTERY_POWER = b.defineInRange("power", 40, 1, 100000);
        SMELTERY_BUFFER = b.defineInRange("buffer", 16000, 100, 16000000);
        SMELTERY_PAUSE_ON_REDSTONE = b.define("pauseOnRedstone", true);
        SMELTERY_AUTO_PUSH_INTERVAL = b.defineInRange("autoPushInterval", 10, 1, 200);
        SMELTERY_MAX_PUSH_PER_INTERVAL = b.defineInRange("maxPushPerInterval", 10000, 1, 10000000);
        SMELTERY_GANTRY_ENABLED = b.define("gantryEnabled", true);
        SMELTERY_ARC_ENABLED = b.define("arcEnabled", true);
        b.pop();
        b.push("hot_pipe");
        HOT_PIPE_RATE = b.defineInRange("hotPipeRate", 2000, 1, 1000000);
        HOT_PIPE_MAX_LENGTH = b.defineInRange("hotPipeMaxLength", 64, 1, 512);
        b.pop();
        b.push("press");
        PRESS_POWER = b.defineInRange("power", 40, 1, 100000);
        PRESS_BUFFER = b.defineInRange("buffer", 8000, 100, 16000000);
        PRESS_MOLTEN_CAPACITY = b.defineInRange("moltenCapacity", 40000, 100, 40000000);
        PRESS_WATER_CAPACITY = b.defineInRange("waterCapacity", 40000, 100, 40000000);
        PRESS_PAUSE_ON_REDSTONE = b.define("pauseOnRedstone", true);
        PRESS_STEAM_PARTICLES = b.define("steamParticles", true);
        b.pop();
        b.push("borer");
        BORER_BASE_TICKS_PER_HARDNESS = b.defineInRange("baseTicksPerHardness", 6, 1, 1000);
        BORER_MIN_TICKS_PER_BLOCK = b.defineInRange("minTicksPerBlock", 2, 1, 1000);
        BORER_MOVE_TICKS = b.defineInRange("moveTicks", 10, 1, 1000);
        BORER_PAUSE_ON_REDSTONE = b.define("pauseOnRedstone", true);
        BORER_HARDCORE_RAILS = b.define("hardcoreRails", true);
        b.pop();
        SPEC = b.build();
    }

    private MineralConfig() {
    }
}
