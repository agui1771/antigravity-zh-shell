#!/usr/bin/env python3
"""Cross-platform Gradle-free builder for antigravity-zh-shell (Windows/Linux/macOS)."""
import argparse
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def exe_name(base: str, exts=(".exe", ".bat", ".cmd", "")) -> list[str]:
    if os.name == "nt":
        return [base + e for e in exts]
    return [base]


def find_sdk() -> Path:
    candidates = [
        os.environ.get("ANDROID_SDK_ROOT"),
        os.environ.get("ANDROID_HOME"),
        str(Path(os.environ.get("LOCALAPPDATA", "")) / "Android" / "Sdk") if os.environ.get("LOCALAPPDATA") else None,
        str(Path.home() / "Android" / "Sdk"),
        str(Path.home() / "Library" / "Android" / "sdk"),
    ]
    for c in candidates:
        if c and Path(c).is_dir():
            return Path(c)
    raise RuntimeError("Android SDK not found. Set ANDROID_SDK_ROOT or ANDROID_HOME.")


def find_build_tools(sdk: Path) -> Path:
    bt_ver = os.environ.get("BUILD_TOOLS_VERSION")
    bt_root = sdk / "build-tools"
    if bt_ver and (bt_root / bt_ver).is_dir():
        return bt_root / bt_ver
    versions = sorted([p for p in bt_root.iterdir() if p.is_dir()], key=lambda p: [int(x) if x.isdigit() else x for x in p.name.replace("-", ".").split(".")])
    if not versions:
        raise RuntimeError(f"No build-tools found under {bt_root}")
    return versions[-1]


def find_tool_in_dir(directory: Path, base: str) -> Path:
    for name in exe_name(base):
        p = directory / name
        if p.is_file():
            return p
    raise RuntimeError(f"Tool '{base}' not found in {directory}")


def find_jdk_bin() -> Path:
    candidates = []
    if os.environ.get("JAVA_HOME"):
        candidates.append(Path(os.environ["JAVA_HOME"]) / "bin")
    which_javac = shutil.which("javac")
    if which_javac:
        candidates.append(Path(which_javac).parent)
    if os.name == "nt":
        appdata = os.environ.get("APPDATA", "")
        if appdata:
            candidates.append(Path(appdata) / ".minecraft" / "runtime" / "java-runtime-beta" / "bin")
        for base in [Path(r"C:\Program Files\Eclipse Adoptium"), Path(r"C:\Program Files\Java"), Path(r"C:\Program Files\Microsoft")]:
            if base.is_dir():
                for child in sorted(base.iterdir(), reverse=True):
                    candidates.append(child / "bin")
    for c in candidates:
        if any((c / n).is_file() for n in exe_name("javac", (".exe", ""))):
            return c
    raise RuntimeError("JDK (javac) not found. Set JAVA_HOME or add javac to PATH.")


def run(cmd: list[str], env=None):
    print("  >", " ".join(str(x) for x in cmd))
    subprocess.run([str(x) for x in cmd], check=True, cwd=str(ROOT), env=env)


def main() -> int:
    parser = argparse.ArgumentParser(description="Build antigravity-zh-shell APK without Gradle.")
    parser.add_argument("--out", default="build", help="Output directory (default: build)")
    parser.add_argument("--auto-debug-keystore", action="store_true", help="Generate ~/.android/debug.keystore if missing")
    parser.add_argument("--skip-validate", action="store_true", help="Skip tools/validate_dict.py")
    args = parser.parse_args()

    sdk = find_sdk()
    bt = find_build_tools(sdk)
    jdk_bin = find_jdk_bin()
    java_home = jdk_bin.parent
    env = os.environ.copy()
    env["JAVA_HOME"] = str(java_home)
    env["PATH"] = str(jdk_bin) + os.pathsep + env.get("PATH", "")

    android_jar = Path(os.environ["ANDROID_JAR"]) if os.environ.get("ANDROID_JAR") else sdk / "platforms" / "android-34" / "android.jar"
    if not android_jar.is_file():
        raise RuntimeError(f"Missing {android_jar}")

    aapt2 = find_tool_in_dir(bt, "aapt2")
    d8 = find_tool_in_dir(bt, "d8")
    zipalign = find_tool_in_dir(bt, "zipalign")
    apksigner = find_tool_in_dir(bt, "apksigner")
    javac = find_tool_in_dir(jdk_bin, "javac")
    keytool = find_tool_in_dir(jdk_bin, "keytool")

    out = (ROOT / args.out).resolve()
    for name in ("classes", "dex", "gen"):
        p = out / name
        if p.exists():
            shutil.rmtree(p)
        p.mkdir(parents=True)
    for fname in ("res.zip", "app.apk", "app_dex.apk", "app_aligned.apk", "antigravity-zh.apk", "antigravity-zh.apk.idsig"):
        p = out / fname
        if p.exists():
            p.unlink()

    if not args.skip_validate:
        print("[0/8] validate dict.json")
        run([sys.executable, str(ROOT / "tools" / "validate_dict.py")], env=env)

    print("[1/8] aapt2 compile")
    run([str(aapt2), "compile", "--dir", "res", "-o", str(out / "res.zip")], env=env)

    print("[2/8] aapt2 link")
    run([
        str(aapt2), "link", "-o", str(out / "app.apk"),
        "-I", str(android_jar),
        "--manifest", "AndroidManifest.xml",
        "-A", "assets",
        "--java", str(out / "gen"),
        "--min-sdk-version", "26",
        "--target-sdk-version", "34",
        str(out / "res.zip"),
    ], env=env)

    print("[3/8] javac")
    libs = sorted((ROOT / "libs").glob("*.jar"))
    cp = os.pathsep.join([str(android_jar)] + [str(j) for j in libs])
    sources = sorted(list((out / "gen").rglob("*.java")) + list((ROOT / "src").rglob("*.java")))
    run([str(javac), "-encoding", "UTF-8", "-source", "8", "-target", "8", "-classpath", cp, "-d", str(out / "classes")] + [str(s) for s in sources], env=env)

    print("[4/8] d8")
    classes = sorted((out / "classes").rglob("*.class"))
    run([str(d8), "--release", "--min-api", "26", "--lib", str(android_jar), "--output", str(out / "dex")] + [str(c) for c in classes] + [str(j) for j in libs], env=env)

    print("[5/8] package dex")
    with zipfile.ZipFile(out / "app.apk", "r") as zi, zipfile.ZipFile(out / "app_dex.apk", "w", zipfile.ZIP_DEFLATED) as zo:
        for it in zi.infolist():
            zo.writestr(it, zi.read(it.filename))
        zo.write(out / "dex" / "classes.dex", "classes.dex")

    print("[6/8] zipalign")
    run([str(zipalign), "-f", "-p", "4", str(out / "app_dex.apk"), str(out / "app_aligned.apk")], env=env)

    print("[7/8] sign")
    final_apk = out / "antigravity-zh.apk"
    sign_key = os.environ.get("SIGN_KEY")
    sign_cert = os.environ.get("SIGN_CERT")
    if sign_key and sign_cert:
        run([
            str(apksigner), "sign", "--key", sign_key, "--cert", sign_cert,
            "--v1-signing-enabled", "false", "--v2-signing-enabled", "true", "--v3-signing-enabled", "true",
            "--out", str(final_apk), str(out / "app_aligned.apk"),
        ], env=env)
    else:
        ks = Path(os.environ.get("KEYSTORE", str(Path.home() / ".android" / "debug.keystore")))
        if not ks.is_file():
            if not args.auto_debug_keystore:
                raise RuntimeError(f"Keystore not found: {ks}. Pass --auto-debug-keystore or set SIGN_KEY/SIGN_CERT.")
            ks.parent.mkdir(parents=True, exist_ok=True)
            run([
                str(keytool), "-genkeypair",
                "-keystore", str(ks),
                "-alias", os.environ.get("KEY_ALIAS", "androiddebugkey"),
                "-storepass", os.environ.get("KS_PASS", "android"),
                "-keypass", os.environ.get("KEY_PASS", os.environ.get("KS_PASS", "android")),
                "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000",
                "-dname", "CN=Android Debug,O=Android,C=US",
            ], env=env)
        ks_pass = os.environ.get("KS_PASS", "android")
        key_pass = os.environ.get("KEY_PASS", ks_pass)
        run([
            str(apksigner), "sign",
            "--ks", str(ks),
            "--ks-pass", f"pass:{ks_pass}",
            "--key-pass", f"pass:{key_pass}",
            "--ks-key-alias", os.environ.get("KEY_ALIAS", "androiddebugkey"),
            "--v1-signing-enabled", "false", "--v2-signing-enabled", "true", "--v3-signing-enabled", "true",
            "--out", str(final_apk), str(out / "app_aligned.apk"),
        ], env=env)

    print("[8/8] apksigner verify")
    run([str(apksigner), "verify", "--verbose", str(final_apk)], env=env)
    print(f"BUILD OK: {final_apk} ({final_apk.stat().st_size:,} bytes)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
