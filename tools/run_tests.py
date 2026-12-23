#!/usr/bin/env python3
"""Compile and run pure-Java unit tests for antigravity-zh-shell on the host JVM."""
import os
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))
import build as build_mod  # noqa: E402


def main() -> int:
    jdk_bin = build_mod.find_jdk_bin()
    javac = build_mod.find_tool_in_dir(jdk_bin, "javac")
    java = build_mod.find_tool_in_dir(jdk_bin, "java")
    env = os.environ.copy()
    env["JAVA_HOME"] = str(jdk_bin.parent)
    env["PATH"] = str(jdk_bin) + os.pathsep + env.get("PATH", "")

    out = ROOT / "tests" / "out"
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)

    sources = [
        *sorted((ROOT / "tests" / "stubs").rglob("*.java")),
        ROOT / "src" / "com" / "dsh" / "agzh" / "Dict.java",
        ROOT / "src" / "com" / "dsh" / "agzh" / "Snap.java",
        ROOT / "src" / "com" / "dsh" / "agzh" / "A11ySettingsHelper.java",
        ROOT / "src" / "com" / "dsh" / "agzh" / "PrefetchCache.java",
        ROOT / "src" / "com" / "dsh" / "agzh" / "PageAnalyzer.java",
        ROOT / "tests" / "AgZhUnitTests.java",
    ]
    print("[1/3] validate_dict.py")
    subprocess.run([sys.executable, str(ROOT / "tools" / "validate_dict.py")], cwd=str(ROOT), env=env, check=True)
    print("[2/3] javac unit tests")
    subprocess.run(
        [str(javac), "-encoding", "UTF-8", "-source", "8", "-target", "8", "-d", str(out)] + [str(s) for s in sources],
        cwd=str(ROOT), env=env, check=True,
    )
    print("[3/3] java AgZhUnitTests")
    subprocess.run(
        [str(java), "-cp", str(out), "AgZhUnitTests", str(ROOT / "assets" / "dict.json")],
        cwd=str(ROOT), env=env, check=True,
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
