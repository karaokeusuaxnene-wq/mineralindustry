# -*- coding: utf-8 -*-
"""编译并打包 Mineral Industry（矿物工业）。

不使用 Gradle：直接调用本机 Minecraft 运行时的 javac 21，classpath 来自实例版本 JSON
声明的库 + NeoForge patched client，产物打成标准 NeoForge mod jar。
"""
import json
import os
import shutil
import subprocess
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MC = os.environ.get("MC_DIR", r"E:/CKTools/.minecraft")
LIBS = os.path.join(MC, "libraries")
VERSIONS = os.path.join(MC, "versions")
VERSION_ID = os.environ.get("MC_VERSION_ID", "1.21.11-neoforge-21.11.48")
JDK_BIN = os.environ.get("MC_JDK_BIN", r"C:/Users/10589/AppData/Roaming/.minecraft/runtime/java-runtime-delta/bin")
JAVAC = os.path.join(JDK_BIN, "javac.exe")

MOD_ID = "mineralindustry"
MOD_VERSION = "1.0.0"
BUILD = os.path.join(ROOT, "build")
CLASSES = os.path.join(BUILD, "classes")
OUT_JAR = os.path.join(BUILD, "out", f"{MOD_ID}-{MOD_VERSION}.jar")
INDUSTRY_JAR = os.environ.get("INDUSTRY_JAR", os.path.join(VERSIONS, VERSION_ID, "mods", "industry-1.0.0.jar"))


def lib_path_from_name(name):
    parts = name.split(":")
    group, artifact, version = parts[0], parts[1], parts[2]
    classifier = parts[3] if len(parts) > 3 else ""
    fname = f"{artifact}-{version}" + (f"-{classifier}" if classifier else "") + ".jar"
    return os.path.join(LIBS, *group.split("."), artifact, version, fname)


def collect_classpath():
    cp = []
    seen = set()

    def add(path):
        path = os.path.normpath(path)
        if os.path.exists(path) and path not in seen:
            seen.add(path)
            cp.append(path)

    for vid in ("1.21.11", VERSION_ID):
        jf = os.path.join(VERSIONS, vid, vid + ".json")
        if not os.path.exists(jf):
            continue
        data = json.load(open(jf, encoding="utf-8"))
        for lib in data.get("libraries", []):
            art = lib.get("downloads", {}).get("artifact")
            if art and art.get("path"):
                add(os.path.join(LIBS, art["path"]))
            else:
                add(lib_path_from_name(lib["name"]))

    add(os.path.join(LIBS, "net/neoforged/neoforge/21.11.48/neoforge-21.11.48-universal.jar"))
    add(os.path.join(LIBS, "net/neoforged/minecraft-client-patched/21.11.48/minecraft-client-patched-21.11.48.jar"))
    add(os.path.join(LIBS, "net/neoforged/bus/8.0.5/bus-8.0.5.jar"))
    add(os.path.join(LIBS, "net/neoforged/fancymodloader/loader/10.0.36/loader-10.0.36.jar"))
    # industry 依赖 jar（接口 + 物品引用），必须放在 classpath 里
    add(INDUSTRY_JAR)
    mods_dir = os.path.join(VERSIONS, VERSION_ID, "mods")
    if os.path.isdir(mods_dir):
        for f in sorted(os.listdir(mods_dir)):
            if f.lower().startswith("jei") and f.endswith(".jar"):
                add(os.path.join(mods_dir, f))
    for dp, _dn, fn in os.walk(LIBS):
        for f in sorted(fn):
            if f.endswith(".jar"):
                add(os.path.join(dp, f))
    return cp


def compile_java():
    src_root = os.path.join(ROOT, "src", "main", "java")
    sources = []
    for dp, _dn, fn in os.walk(src_root):
        for f in sorted(fn):
            if f.endswith(".java"):
                sources.append(os.path.join(dp, f))
    if not sources:
        raise SystemExit("no java sources")
    if os.path.isdir(CLASSES):
        shutil.rmtree(CLASSES)
    os.makedirs(CLASSES, exist_ok=True)
    os.makedirs(os.path.dirname(OUT_JAR), exist_ok=True)

    cp = collect_classpath()
    args_file = os.path.join(BUILD, "javac.args")
    rel = lambda p: os.path.relpath(p, ROOT).replace("\\", "/")
    with open(args_file, "w", encoding="utf-8") as f:
        f.write("-encoding UTF-8\n")
        f.write("-proc:none\n")
        f.write("-nowarn\n")
        f.write("-d " + rel(CLASSES) + "\n")
        f.write("-cp " + ";".join(cp).replace("\\", "/") + "\n")
        for s in sources:
            f.write(rel(s) + "\n")
    print(f"sources: {len(sources)}, classpath entries: {len(cp)}")
    try:
        sys.stdout.reconfigure(errors="replace")
        sys.stderr.reconfigure(errors="replace")
    except Exception:
        pass
    r = subprocess.run([JAVAC, "-J-Duser.language=en", "-J-Duser.country=US", "@" + rel(args_file)], cwd=ROOT, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if r.stdout.strip():
        print(r.stdout)
    if r.stderr.strip():
        print(r.stderr)
    try:
        with open(os.path.join(BUILD, "javac.log"), "w", encoding="utf-8") as f:
            f.write((r.stdout or "") + "\n" + (r.stderr or ""))
    except Exception:
        pass
    if r.returncode != 0:
        raise SystemExit(f"javac failed: {r.returncode}")


def copy_resources():
    res_root = os.path.join(ROOT, "src", "main", "resources")
    n = 0
    for dp, _dn, fn in os.walk(res_root):
        for f in fn:
            src = os.path.join(dp, f)
            rel = os.path.relpath(src, res_root)
            dst = os.path.join(CLASSES, rel)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            shutil.copyfile(src, dst)
            n += 1
    print("resources copied:", n)


def package_jar():
    if os.path.exists(OUT_JAR):
        os.remove(OUT_JAR)
    os.makedirs(os.path.dirname(OUT_JAR), exist_ok=True)
    files = []
    for dp, _dn, fn in os.walk(CLASSES):
        for f in sorted(fn):
            full = os.path.join(dp, f)
            files.append((full, os.path.relpath(full, CLASSES).replace("\\", "/")))
    with zipfile.ZipFile(OUT_JAR, "w", zipfile.ZIP_DEFLATED) as z:
        for full, arc in files:
            z.write(full, arc)
    print("built:", OUT_JAR, f"({os.path.getsize(OUT_JAR)} bytes, {len(files)} entries)")


if __name__ == "__main__":
    compile_java()
    copy_resources()
    package_jar()
