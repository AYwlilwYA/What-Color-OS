"""Run the offline AOD / Seedling audit with local Kotlin and JUnit jars."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
APP = HERE.parents[1] / "app"
PACKAGE = "com.coloros16.liquidglass"
MAIN = Path("src/main/kotlin") / PACKAGE.replace(".", "/")
TEST = Path("src/test/java") / PACKAGE.replace(".", "/")
# Outside the selected pure JVM suite (e.g. Android / hook profile dependencies).
EXCLUDED = set("""
AodHandoffHookTest AodPhotoChannelContractTest AodPhotoWorldContractTest
AodPreviewDurationContractTest AodStyleSelectionTest AodWallpaperPreviewContractTest
AodWidgetDefaultLayoutContractTest AodWorldContractTest ClockAnchorComposeContractTest
ClockHandoffPolicyTest ElementOffsetTimelineTest FullAodMotionContractTest
HandPaintTimelineContractTest PreviewClockTailStyleContractTest
""".split())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--lib", required=True, type=Path,
                        help="Local compiler and test jars (see docs/validation/aod-seedling-review.md)")
    parser.add_argument("--baseline", action="store_true", help="Also run existing focused JVM tests")
    args = parser.parse_args()
    lib = args.lib.resolve()
    os.chdir(APP)
    sources = [p for p in (MAIN / "engine").rglob("*.kt")
               if not re.search(r"^import android", p.read_text(encoding="utf-8"), re.M)]
    sources += list((MAIN / "plugin").glob("*.kt")) + [MAIN / "ui/aod/AodBodyAssets.kt"]
    tests = sorted(p for p in TEST.glob("*Test.kt") if p.stem not in EXCLUDED
                   and re.search("aod|clock|seedling|pump|^edge|timeline|^bouncer|waveform", p.name, re.I))
    groups = [["AodSeedlingProbe"]]
    if args.baseline:
        if not tests:
            parser.error("No baseline tests found")
        sources.extend(tests)
        groups.append([p.stem for p in tests])
    jars = [lib / name for name in ("kotlin-stdlib.jar", "junit.jar", "hamcrest-core.jar")]
    for jar in jars:
        if not jar.is_file():
            parser.error(f"Missing {jar}")
    cp = os.pathsep.join(map(str, jars))
    with tempfile.TemporaryDirectory() as tmp:
        output = Path(tmp) / "audit.jar"
        # An argument file avoids Windows command-line limits.
        files = Path(tmp) / "sources.txt"
        files.write_text("".join(f'"{p.as_posix()}"\n' for p in sorted(sources)), encoding="utf-8")
        subprocess.run(["java", "-Xmx2g", "-cp", str(lib / "*"),
                        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect",
                        "-jvm-target", "11", "-classpath", cp, "-d", str(output),
                        str(HERE / "AodSeedlingProbe.kt"), "@" + str(files)], check=True)
        failed = False
        for group in groups:
            result = subprocess.run(["java", "-cp", str(output) + os.pathsep + cp,
                                     "org.junit.runner.JUnitCore", *[PACKAGE + "." + x for x in group]])
            failed |= result.returncode != 0
        return int(failed)


if __name__ == "__main__":
    raise SystemExit(main())
