# -*- coding: utf-8 -*-
"""客户端自测（继承 auto_miner 的套路）：复制一个小存档为临时副本，带
-Dmineralindustry.selftest=1 启动客户端并 --quickPlaySingleplayer 直接进存档；
MineralSelfTest 在集成服务端里跑完后 halt 服务端。脚本轮询日志、收集
[MI_SELFTEST] 行、结束后杀进程/还原 options.txt/删临时存档副本。

用法: python tools/launch_client_selftest.py
环境变量: TEST_WORLD_SRC=存档目录, SELFTEST_TIMEOUT=秒, MINERAL_JAR=jar 路径
"""
import json
import os
import re
import shutil
import subprocess
import sys
import time
import uuid

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MC = os.environ.get("MC_DIR", r"E:/CKTools/.minecraft")
LIBS = os.path.join(MC, "libraries")
VDIR = os.path.join(MC, "versions", os.environ.get("MC_VERSION_ID", "1.21.11-neoforge-21.11.48"))
JAVA = os.path.join(os.environ.get("MC_JDK_BIN", r"C:/Users/10589/AppData/Roaming/.minecraft/runtime/java-runtime-delta/bin"), "java.exe")
MOD_JAR = os.environ.get("MINERAL_JAR", os.path.join(ROOT, "build", "out", "mineralindustry-1.0.0.jar"))
INDUSTRY_JAR = os.environ.get("INDUSTRY_JAR", r"E:/ATX AI Work/2026-12-31-12-22-16/industry/build/out/industry-1.0.0.jar")
SAVES = os.path.join(VDIR, "saves")
SRC_WORLD = os.environ.get("TEST_WORLD_SRC", os.path.join(SAVES, "新的世界"))
TEST_WORLD_NAME = "mineralindustry_selftest"
TEST_WORLD = os.path.join(SAVES, TEST_WORLD_NAME)
OPTIONS = os.path.join(VDIR, "options.txt")
TIMEOUT_SECONDS = int(os.environ.get("SELFTEST_TIMEOUT", "360"))
EXTRA_JVM = os.environ.get("SELFTEST_JVM", "").split()

SUBST = {
    "natives_directory": os.path.join(VDIR, "1.21.11-neoforge-21.11.48-natives").replace("\\", "/"),
    "library_directory": LIBS.replace("\\", "/"),
    "launcher_name": "CKTools",
    "launcher_version": "test",
    "auth_player_name": "DevTester",
    "version_name": "1.21.11-neoforge-21.11.48",
    "game_directory": VDIR.replace("\\", "/"),
    "assets_root": os.path.join(MC, "assets").replace("\\", "/"),
    "assets_index_name": "29",
    "auth_uuid": str(uuid.uuid3(uuid.NAMESPACE_DNS, "mineralindustry.test")).replace("-", ""),
    "auth_access_token": "0",
    "clientid": "0",
    "auth_xuid": "0",
    "user_type": "legacy",
}


def rules_allow(rules):
    allowed = False
    for r in rules:
        ok = True
        os_rule = r.get("os")
        if os_rule:
            name = os_rule.get("name", "")
            if name and name != "windows":
                ok = False
            arch = os_rule.get("arch")
            if arch and arch != "x86_64":
                ok = False
        if "features" in r:
            ok = False
        if ok:
            allowed = r.get("action") == "allow"
    return allowed


def substitutions(value):
    if isinstance(value, str):
        for k, v in SUBST.items():
            value = value.replace("${" + k + "}", v)
        return [value]
    out = []
    for x in value:
        out.extend(substitutions(x))
    return out


def build_command():
    libs = []
    seen = set()

    def add(path):
        p = os.path.normpath(path)
        if os.path.exists(p) and p not in seen:
            seen.add(p)
            libs.append(p)

    for vid in ("1.21.11", "1.21.11-neoforge-21.11.48"):
        jf = os.path.join(MC, "versions", vid, vid + ".json")
        data = json.load(open(jf, encoding="utf-8"))
        for lib in data.get("libraries", []):
            rules = lib.get("rules")
            if rules is not None and not rules_allow(rules):
                continue
            art = lib.get("downloads", {}).get("artifact")
            if art and art.get("path"):
                add(os.path.join(LIBS, art["path"]))

    jvm = ["-Xmx2G", "-Xms512M", "-Dmineralindustry.selftest=1"] + EXTRA_JVM
    game = []
    for vid in ("1.21.11", "1.21.11-neoforge-21.11.48"):
        data = json.load(open(os.path.join(MC, "versions", vid, vid + ".json"), encoding="utf-8"))
        a = data.get("arguments", {})
        for item in a.get("jvm", []):
            if isinstance(item, dict):
                if item.get("rules") and not rules_allow(item["rules"]):
                    continue
                item = item.get("value")
            for v in substitutions(item):
                jvm.append(v)
        for item in a.get("game", []):
            if isinstance(item, dict):
                if item.get("rules") and not rules_allow(item["rules"]):
                    continue
                item = item.get("value")
            for v in substitutions(item):
                game.append(v)
    for i, v in enumerate(jvm):
        if v == "${classpath}":
            jvm[i] = ";".join(libs)
    jvm = [x.replace("${classpath}", ";".join(libs)) for x in jvm]
    return [JAVA] + jvm + ["net.neoforged.fml.startup.Client"] + game


def main():
    if not os.path.exists(MOD_JAR):
        raise SystemExit("jar not built: " + MOD_JAR)
    if not os.path.isdir(SRC_WORLD):
        raise SystemExit("source world not found: " + SRC_WORLD)
    os.makedirs(os.path.join(VDIR, "mods"), exist_ok=True)
    shutil.copyfile(MOD_JAR, os.path.join(VDIR, "mods", os.path.basename(MOD_JAR)))
    if os.path.exists(INDUSTRY_JAR):
        shutil.copyfile(INDUSTRY_JAR, os.path.join(VDIR, "mods", os.path.basename(INDUSTRY_JAR)))
    if os.path.isdir(TEST_WORLD):
        shutil.rmtree(TEST_WORLD)
    shutil.copytree(SRC_WORLD, TEST_WORLD)
    print("copied world ->", TEST_WORLD, flush=True)

    original_options = open(OPTIONS, "r", encoding="utf-8").read() if os.path.exists(OPTIONS) else ""
    patched_options = original_options.replace("pauseOnLostFocus:true", "pauseOnLostFocus:false")
    open(OPTIONS, "w", encoding="utf-8").write(patched_options)
    print("options.txt pauseOnLostFocus patched:", original_options != patched_options, flush=True)

    log_path = os.path.join(VDIR, "logs", "latest.log")
    old_mtime = os.path.getmtime(log_path) if os.path.exists(log_path) else 0
    cmd = build_command() + ["--quickPlaySingleplayer", TEST_WORLD_NAME]
    proc = subprocess.Popen(cmd, cwd=VDIR, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=0x08000000)
    print("pid", proc.pid, flush=True)

    show = re.compile(r"MI_SELFTEST|RESULT|Parsing error|Couldn't parse|Failed to load|Failed to parse|ERROR|FATAL|joined the game|加入了游戏|Exception|Missing|Unknown|Could not locate|Caused by", re.I)
    skip = re.compile(r"SSL|SocketException|Version Check|Failed to process update|Realms|authlib|user properties|SignedJWT|net\.java\.http|BackgroundScan|CancellationException|mixin\]|not applied as required|cyclopscore|Iris/|sodium|Sodium|stats|advancement|Xaero|jecharacters|MoreEquipment|Moogs|TrashSlot|SkinLayers|PlayerAnimation|NotEnoughAnimations|appleskin|carryon|FallingTree|ftb|JEI|jei|integrated|Integrated|balm|Clumps|DynamicLights|mcwifipnp|mcw|toolexpansion|xpconverter|sereneseasons|SereneSeasons", re.I)
    deadline = time.time() + TIMEOUT_SECONDS
    pos = 0
    done = None
    joined = False
    seen = set()
    while time.time() < deadline:
        time.sleep(2.0)
        if os.path.exists(log_path) and os.path.getmtime(log_path) > old_mtime:
            try:
                with open(log_path, "r", encoding="utf-8", errors="replace") as f:
                    f.seek(pos)
                    chunk = f.read()
                    pos = f.tell()
                for line in chunk.splitlines():
                    if "加入了游戏" in line or "joined the game" in line:
                        joined = True
                    if "MI_SELFTEST" in line:
                        print("[selftest]", line[:600], flush=True)
                        if "===== DONE =====" in line:
                            done = line
                    elif show.search(line) and not skip.search(line):
                        k = line[30:180]
                        if k not in seen:
                            seen.add(k)
                            print("[log]", line[:300], flush=True)
            except Exception as e:
                print("read log err", e, flush=True)
        if done is not None:
            time.sleep(4)
            break
        if proc.poll() is not None:
            break
    print("joined:", joined, "done:", done is not None, "proc_rc:", proc.poll(), flush=True)
    try:
        if proc.poll() is None:
            subprocess.run(["taskkill", "/PID", str(proc.pid), "/T", "/F"], capture_output=True)
            time.sleep(3)
    finally:
        if original_options:
            open(OPTIONS, "w", encoding="utf-8").write(original_options)
        if os.path.isdir(TEST_WORLD):
            shutil.rmtree(TEST_WORLD, ignore_errors=True)
            print("removed temp world copy", flush=True)
        print("options.txt restored", flush=True)
    text = open(log_path, "r", encoding="utf-8", errors="replace").read() if os.path.exists(log_path) else ""
    results = [l for l in text.splitlines() if "MI_SELFTEST" in l]
    passed = [l for l in results if " PASS " in l]
    failed = [l for l in results if " FAIL " in l or " FAILED " in l]
    print("SUMMARY:", len(passed), "PASS,", len(failed), "FAIL; done=", done is not None, flush=True)
    for l in failed:
        print("  FAILED:", l[:400], flush=True)
    sys.exit(0 if (done is not None and not failed) else 1)


if __name__ == "__main__":
    main()
