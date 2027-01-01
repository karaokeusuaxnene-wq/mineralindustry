# -*- coding: utf-8 -*-
"""无头专用服务端自测启动器。

复用本机 1.21.11-neoforge-21.11.48 的版本 JSON 构造 classpath，以
net.neoforged.fml.startup.Server 启动一个临时服务端（独立 gameDir），
带 -Dmineralindustry.selftest=1，等待 [MI_SELFTEST] DONE 或超时后结束进程。
"""
import json
import os
import re
import shutil
import subprocess
import sys
import time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MC = os.environ.get("MC_DIR", r"E:/CKTools/.minecraft")
LIBS = os.path.join(MC, "libraries")
VDIR = os.path.join(MC, "versions", os.environ.get("MC_VERSION_ID", "1.21.11-neoforge-21.11.48"))
JAVA = os.path.join(os.environ.get("MC_JDK_BIN", r"C:/Users/10589/AppData/Roaming/.minecraft/runtime/java-runtime-delta/bin"), "java.exe")
MOD_JAR = os.path.join(ROOT, "build", "out", "mineralindustry-1.0.0.jar")
INDUSTRY_JAR = os.environ.get("INDUSTRY_JAR", r"E:/ATX AI Work/2026-12-31-12-22-16/industry/build/out/industry-1.0.0.jar")
RUN_DIR = os.path.join(ROOT, "build", "run_server")
TIMEOUT_SECONDS = int(os.environ.get("SELFTEST_TIMEOUT", "300"))
EXTRA_JVM = os.environ.get("SELFTEST_JVM", "").split()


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


def build_libs():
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
    return libs


def substitutions(value, subst):
    if isinstance(value, str):
        for k, v in subst.items():
            value = value.replace("${" + k + "}", v)
        return [value]
    out = []
    for x in value:
        out.extend(substitutions(x, subst))
    return out


def build_command():
    libs = build_libs()
    subst = {
        "natives_directory": os.path.join(VDIR, "1.21.11-neoforge-21.11.48-natives").replace("\\", "/"),
        "library_directory": LIBS.replace("\\", "/"),
        "launcher_name": "CKTools",
        "launcher_version": "test",
        "auth_player_name": "DevTester",
        "version_name": "1.21.11-neoforge-21.11.48",
        "game_directory": RUN_DIR.replace("\\", "/"),
        "assets_root": os.path.join(MC, "assets").replace("\\", "/"),
        "assets_index_name": "29",
    }
    jvm = ["-Xmx2G", "-Xms512M", "-Dmineralindustry.selftest=1", "-Djava.awt.headless=true"]
    jvm += EXTRA_JVM
    for vid in ("1.21.11", "1.21.11-neoforge-21.11.48"):
        data = json.load(open(os.path.join(MC, "versions", vid, vid + ".json"), encoding="utf-8"))
        for item in data.get("arguments", {}).get("jvm", []):
            if isinstance(item, dict):
                if item.get("rules") and not rules_allow(item["rules"]):
                    continue
                item = item.get("value")
            for v in substitutions(item, subst):
                jvm.append(v)
    for i, v in enumerate(jvm):
        if v == "${classpath}":
            jvm[i] = ";".join(libs)
    jvm = [x.replace("${classpath}", ";".join(libs)) for x in jvm]
    main_class = "net.neoforged.fml.startup.Server"
    game = ["--gameDir", RUN_DIR, "--fml.neoForgeVersion", "21.11.48", "--fml.mcVersion", "1.21.11",
            "--fml.neoFormVersion", "20251209.172050", "--nogui", "--port", "25599", "--world", "selftest", "--universe", os.path.join(RUN_DIR, "worlds")]
    return [JAVA] + jvm + [main_class] + game


def main():
    if not os.path.exists(MOD_JAR):
        raise SystemExit("jar not built: " + MOD_JAR)
    if not os.path.exists(INDUSTRY_JAR):
        raise SystemExit("industry jar not found: " + INDUSTRY_JAR)
    if os.path.isdir(RUN_DIR):
        shutil.rmtree(RUN_DIR, ignore_errors=True)
    os.makedirs(os.path.join(RUN_DIR, "mods"), exist_ok=True)
    shutil.copyfile(MOD_JAR, os.path.join(RUN_DIR, "mods", os.path.basename(MOD_JAR)))
    shutil.copyfile(INDUSTRY_JAR, os.path.join(RUN_DIR, "mods", os.path.basename(INDUSTRY_JAR)))
    open(os.path.join(RUN_DIR, "eula.txt"), "w", encoding="utf-8").write("eula=true\n")
    props = [
        "level-name=selftest",
        "online-mode=false",
        "server-port=25599",
        "enable-command-block=false",
        "spawn-protection=0",
        "max-players=1",
        "view-distance=4",
        "simulation-distance=4",
        "level-seed=20261231",
        "difficulty=peaceful",
        "gamemode=creative",
        "level-type=minecraft:flat",
        "generate-structures=false",
        "allow-nether=false",
        "enable-status=false",
        "sync-chunk-writes=false",
        "max-tick-time=-1",
        "pause-when-empty-seconds=-1",
    ]
    open(os.path.join(RUN_DIR, "server.properties"), "w", encoding="utf-8").write("\n".join(props) + "\n")

    cmd = build_command()
    log_path = os.path.join(RUN_DIR, "console.log")
    print("launching server, log:", log_path, flush=True)
    logf = open(log_path, "w", encoding="utf-8", errors="replace")
    env = os.environ.copy()
    proc = subprocess.Popen(cmd, cwd=RUN_DIR, stdout=logf, stderr=subprocess.STDOUT, creationflags=0x08000000, env=env)
    print("pid", proc.pid, flush=True)

    show = re.compile(r"MI_SELFTEST|ERROR|FATAL|Exception|Caused by|Failed|failed to load|Missing|Could not|crash", re.I)
    skip = re.compile(r"SSL|SocketException|Version Check|Failed to process update|Realms|authlib|user properties|SignedJWT|net\.java\.http|BackgroundScan|CancellationException|mixin|not applied as required|stats|advancement|Could not find update|Unable to delete|pack\.mcmeta", re.I)
    deadline = time.time() + TIMEOUT_SECONDS
    pos = 0
    done = False
    seen = set()
    while time.time() < deadline:
        time.sleep(1.5)
        if os.path.exists(log_path):
            try:
                with open(log_path, "r", encoding="utf-8", errors="replace") as f:
                    f.seek(pos)
                    chunk = f.read()
                    pos = f.tell()
                for line in chunk.splitlines():
                    if "[MI_SELFTEST]" in line or "MI_SELFTEST" in line:
                        print("[selftest]", line[:500], flush=True)
                        if "===== DONE =====" in line:
                            done = True
                    elif show.search(line) and not skip.search(line):
                        k = line[30:180]
                        if k not in seen:
                            seen.add(k)
                            print("[log]", line[:300], flush=True)
            except Exception as e:
                print("read log err", e, flush=True)
        if done:
            time.sleep(3)
            break
        if proc.poll() is not None:
            break
    print("done:", done, "proc_rc:", proc.poll(), flush=True)
    try:
        if proc.poll() is None:
            subprocess.run(["taskkill", "/PID", str(proc.pid), "/T", "/F"], capture_output=True)
            time.sleep(2)
    finally:
        logf.close()
    # 汇总结果
    text = open(log_path, "r", encoding="utf-8", errors="replace").read() if os.path.exists(log_path) else ""
    results = [l for l in text.splitlines() if "MI_SELFTEST" in l]
    passed = [l for l in results if " PASS " in l]
    failed = [l for l in results if " FAIL " in l]
    print("SUMMARY:", len(passed), "PASS,", len(failed), "FAIL")
    for l in failed:
        print("  FAILED:", l[:300])
    sys.exit(0 if (done and not failed) else 1)


if __name__ == "__main__":
    main()
