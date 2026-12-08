#!/usr/bin/env python3
"""Check the screenshot method locator and real Android callbacks without installing hooks."""
import argparse
from pathlib import Path
import shlex
import shutil
import subprocess
from zipfile import ZipFile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("android-jar", "r8-jar", "dexkit-aar", "kotlin-jar", "flatbuffers-jar"):
        parser.add_argument("--" + option, required=True, type=Path)
    parser.add_argument("--screenshot-apk", type=Path, default=Path("/product/app/MIUIScreenshot/MIUIScreenshot.apk"))
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    build = root / "app/build/tests/screenshot"
    shutil.rmtree(build, ignore_errors=True)
    classes, dex, native = (build / name for name in ("classes", "dex", "native"))
    for directory in (classes, dex, native):
        directory.mkdir(parents=True)
    dexkit = build / "dexkit.jar"
    with ZipFile(args.dexkit_aar) as archive:
        dexkit.write_bytes(archive.read("classes.jar"))
        (native / "libdexkit.so").write_bytes(archive.read("jni/arm64-v8a/libdexkit.so"))
    sources = sorted((root / "tests/screenshot/src").rglob("*.java"))
    sources.append(root / "tests/navbar/src/moe/frisk/myhooks/hook/HookCallback.java")
    base = root / "app/src/main/java/moe/frisk/myhooks"
    sources += [base / name for name in ("AppHook.java", "hook/HostPackage.java",
        "dexkit/DexKitHost.java", "dexkit/DexKitMethodLocator.java", "screenshot/LongScreenshotHook.java")]
    subprocess.run(["javac", "-encoding", "UTF-8", "--release", "11", "-cp",
        ":".join(map(str, (args.android_jar, dexkit, args.kotlin_jar))),
        "-d", str(classes), *map(str, sources)], check=True)
    probe = build / "probe.jar"
    subprocess.run(["jar", "cf", str(probe), "-C", str(classes), "."], check=True)
    subprocess.run(["java", "-cp", str(args.r8_jar), "com.android.tools.r8.D8", "--min-api", "30",
        "--lib", str(args.android_jar), "--output", str(dex), str(probe), str(dexkit),
        str(args.kotlin_jar), str(args.flatbuffers_jar)], check=True)
    command = shlex.join(["env", f"CLASSPATH={dex / 'classes.dex'}", "app_process",
        f"-Djava.library.path={native}", "/system/bin", "moe.frisk.myhooks.screenshot.ScreenshotProbe",
        str(args.screenshot_apk)])
    result = subprocess.run(["su", "-c", command], text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    report = root / "app/build/reports/screenshot/device-probe.log"
    report.parent.mkdir(parents=True, exist_ok=True)
    report.write_text(result.stdout)
    print(result.stdout, end="")
    result.check_returncode()


if __name__ == "__main__":
    main()
