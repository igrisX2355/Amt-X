#!/usr/bin/env python3
"""Execute already-compiled Android Fastboot methods against scripted JVM Android API shims.

No connected device or USB hardware is accessed. Requires JDK, built Android debug
classes, SDK android.jar and Gradle-cached Kotlin/coroutine jars. Does not run Gradle.
"""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--project', type=Path, default=Path(__file__).resolve().parents[3])
    parser.add_argument('--sdk', type=Path, default=os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT'))
    parser.add_argument('--classes', type=Path, help='Defaults to PROJECT/composeApp/build/tmp/kotlin-classes/debug')
    parser.add_argument('--gradle-home', type=Path, default=Path(os.environ.get('GRADLE_USER_HOME', Path.home() / '.gradle')))
    parser.add_argument('--report-dir', type=Path)
    args = parser.parse_args()
    project = args.project.resolve()
    classes = (args.classes or project / 'composeApp/build/tmp/kotlin-classes/debug').resolve()
    if not args.sdk:
        parser.error('Pass --sdk or set ANDROID_HOME to the installed Android SDK')
    jars = sorted((args.sdk / 'platforms').glob('android-*/android.jar'), key=lambda p: int(p.parent.name.split('-')[1]))
    if not jars:
        parser.error('SDK android.jar not found')
    cache = args.gradle_home / 'caches/modules-2/files-2.1'
    stdlib = sorted((cache / 'org.jetbrains.kotlin/kotlin-stdlib/2.3.0').glob('*/*.jar'))
    coroutines = sorted((cache / 'org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.9.0').glob('*/*.jar'))
    if not stdlib or not coroutines:
        parser.error('Expected Kotlin2.3.0 and coroutine1.9.0 dependency jars in Gradle cache')
    java, javac = shutil.which('java'), shutil.which('javac')
    if not java or not javac:
        parser.error('JDK java and javac must be available')
    source = Path(__file__).resolve().parent
    report = (args.report_dir or project / 'build/fastboot-wire-audit').resolve()
    report.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='classes-', dir=report) as temp:
        # Shims are deliberately first; they exercise control flow rather than Android/ART.
        cp = os.pathsep.join(str(p) for p in [temp, classes, jars[-1], stdlib[0], coroutines[0]])
        sources = sorted(source.rglob('*.java'))
        compile_result = subprocess.run([javac, '-cp', cp, '-d', temp, *map(str, sources)], capture_output=True, text=True)
        (report / 'compile.log').write_text(compile_result.stdout + compile_result.stderr)
        if compile_result.returncode:
            raise SystemExit(compile_result.stdout + compile_result.stderr)
        for name in ['AndroidFastbootWireAudit', 'AndroidFastbootPublicAudit', 'AndroidFastbootCompatibilityAudit']:
            result = subprocess.run([java, '-Xmx128m', '-cp', cp, name, str(report)], capture_output=True, text=True, timeout=90)
            output = result.stdout + result.stderr
            (report / f'{name}.log').write_text(output)
            print(output, end='')
            if result.returncode:
                raise SystemExit(result.returncode)


if __name__ == '__main__':
    main()
