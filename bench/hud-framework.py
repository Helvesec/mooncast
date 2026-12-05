#!/usr/bin/env python3
"""Run HUD regressions against Android 11's framework, without a device or downloads.

First build :app:assembleDebug. Supply a newline-separated classpath of Robolectric 4.17
and its dependencies, plus --sdk-dir containing its Android 11 instrumented SDK jar.
These are test tools only; they never enter an APK. JAVA_HOME selects javac/java.
Example: python3 bench/hud-framework.py --classpath /path/to/jars.txt --sdk-dir /path/to/sdk
"""
import argparse
import os
from pathlib import Path
import subprocess


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--classpath', type=Path, required=True)
    parser.add_argument('--sdk-dir', type=Path, required=True)
    parser.add_argument('--android-stubs', type=Path, required=True)
    parser.add_argument('--test', default='tv.mooncast.receiver.HudChoiceFocusTest')
    args = parser.parse_args()
    root = Path(__file__).resolve().parent.parent
    inter = root / 'app/build/intermediates'
    app = inter / 'javac/debug/compileDebugJavaWithJavac/classes'
    core = root / 'core/build/classes/java/main'
    rjar = next(inter.glob('**/debug/**/R.jar'))
    resource = next(p for p in inter.glob('**/*.ap_') if '/debug/' in str(p))
    manifest = next(inter.glob('merged_manifests/debug/**/AndroidManifest.xml'))
    sdk = args.sdk_dir.resolve()
    android = sdk / 'android-all-instrumented-11-robolectric-6757853-i7.jar'
    jars = [Path(x).resolve() for x in args.classpath.read_text().splitlines() if x]
    for jar in [android, args.android_stubs, *jars]:
        if not jar.is_file():
            parser.error('Missing test dependency: ' + str(jar))
    out = root / 'app/build/hud-framework'
    classes = out / 'classes'
    config = out / 'config'
    classes.mkdir(parents=True, exist_ok=True)
    target = config / 'com/android/tools/test_config.properties'
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(f'android_merged_manifest={manifest}\nandroid_resource_apk={resource}\n'
                      'android_custom_package=tv.mooncast.receiver\n')
    jhome = Path(os.environ['JAVA_HOME']) / 'bin'
    cp = os.pathsep.join(str(p) for p in [app, rjar, core, *jars, android])
    runtime = os.pathsep.join(str(p) for p in [app, rjar, core, *jars, args.android_stubs])
    sources = sorted((root / 'bench/framework-tests').rglob('*.java'))
    subprocess.run([str(jhome / 'javac'), '-nowarn', '-d', str(classes), '-cp', cp,
                    *(str(p) for p in sources)], check=True)
    subprocess.run([str(jhome / 'java'), '-Drobolectric.offline=true',
                    '-Drobolectric.dependency.dir=' + str(sdk),
                    '-cp', os.pathsep.join([str(config), str(classes), runtime]),
                    'org.junit.runner.JUnitCore', args.test], check=True, cwd=root)


if __name__ == '__main__':
    main()
