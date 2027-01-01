package com.toolkit.mineralindustry;

import com.toolkit.mineralindustry.selftest.ArcSelfTest;
import com.toolkit.mineralindustry.selftest.BorerSelfTest;
import com.toolkit.mineralindustry.selftest.PressSelfTest;
import com.toolkit.mineralindustry.selftest.WorldgenSelfTest;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 无头自测入口：仅在 JVM 参数 -Dmineralindustry.selftest=1 时由主类注册。
 * 等服务器稳定后在世界原点附近依次跑四个模块测试，最后 halt 服务器。
 * 约定：每个测试打印 "[MI_SELFTEST] PASS <name>" 或 "[MI_SELFTEST] FAIL <name>: <reason>"。
 */
public final class MineralSelfTest {
    public static final String TAG = "[MI_SELFTEST]";
    private static final int START_DELAY_TICKS = 100;
    private static int ticks;
    private static boolean ran;

    private MineralSelfTest() {
    }

    public static boolean enabled() {
        return System.getProperty("mineralindustry.selftest") != null;
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (!enabled()) {
            return;
        }
        ticks = 0;
        ran = false;
        MineralIndustryMod.LOGGER.info("{} server started; selftest scheduled", TAG);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!enabled() || ran) {
            return;
        }
        ticks++;
        if (ticks < START_DELAY_TICKS) {
            return;
        }
        ran = true;
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        for (int cx = -1; cx <= 5; cx++) {
            for (int cz = -1; cz <= 5; cz++) {
                level.setChunkForced(cx, cz, true);
            }
        }
        int x = 8;
        int y = 160;
        int z = 8;
        MineralIndustryMod.LOGGER.info("{} ===== BEGIN =====", TAG);
        runModule("worldgen", () -> WorldgenSelfTest.run(level, x, y + 40, z));
        runModule("smeltery", () -> ArcSelfTest.run(level, x, y, z));
        runModule("press", () -> PressSelfTest.run(level, x + 20, y, z));
        runModule("pipe-core", () -> com.toolkit.mineralindustry.block.HotPipeBlockEntity.selfTest(level, x + 20, y + 20, z));
        runModule("pipe", () -> PressSelfTest.runPipe(level, x + 20, y + 20, z));
        runModule("borer", () -> BorerSelfTest.run(level, x, y + 20, z + 20));
        MineralIndustryMod.LOGGER.info("{} ===== DONE =====", TAG);
        server.halt(false);
    }

    private static void runModule(String name, Runnable body) {
        MineralIndustryMod.LOGGER.info("{} ---- MODULE {} ----", TAG, name);
        try {
            body.run();
        } catch (Throwable t) {
            MineralIndustryMod.LOGGER.error("{} FAIL {}: exception {}", TAG, name, t.toString());
            for (StackTraceElement e : t.getStackTrace()) {
                MineralIndustryMod.LOGGER.error("{}   at {}", TAG, e);
            }
        }
    }
}
