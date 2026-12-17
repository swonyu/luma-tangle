#!/usr/bin/env python3
"""Run host JVM tests and optionally build an Android package.

No downloads, license acceptance, device changes, or iOS tools. The output
directory must be new. Release mode produces an unsigned APK, never a store
upload. Debug uses a new preview-only key inside the output directory unless a
previous preview key is explicitly supplied to retain the test installation.
"""
from __future__ import annotations
import argparse
import datetime
import hashlib
import json
import os
from pathlib import Path
import shutil
import signal
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sdk', type=Path, help='Android SDK root, required for APK builds.')
    parser.add_argument('--jdk', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    parser.add_argument('--variant', choices=('debug', 'release'), default='debug')
    parser.add_argument('--tests-only', action='store_true',
                        help='Run host JVM tests with the JDK alone and skip APK creation.')
    parser.add_argument('--debug-keystore', type=Path,
                        help='Existing local-preview keystore for compatible debug updates.')
    args = parser.parse_args()
    root = Path(__file__).resolve().parent.parent
    jdk, out = args.jdk.resolve(), args.output.resolve()
    if args.debug_keystore and (args.variant != 'debug' or not args.debug_keystore.is_file()):
        parser.error('--debug-keystore requires debug mode and an existing preview key.')
    sdk = None
    expected = [jdk / 'bin' / x for x in ('java', 'javac')]
    if not args.tests_only:
        if args.sdk is None:
            parser.error('--sdk is required for APK builds.')
        sdk = args.sdk.resolve()
        bt = sdk / 'build-tools' / '36.0.0'
        jar = sdk / 'platforms' / 'android-36' / 'android.jar'
        expected.append(jdk / 'bin' / 'keytool')
        expected += [bt / x for x in ('aapt2', 'd8', 'zipalign', 'apksigner')] + [jar]
    missing = [str(p) for p in expected if not p.is_file()]
    if missing:
        parser.error('Missing installed tools: ' + ', '.join(missing))
    if out.exists():
        parser.error('Output already exists; choose a unique path to preserve evidence.')
    out.mkdir(parents=True)
    logs = out / 'logs'; logs.mkdir()
    env = dict(os.environ)
    env['PATH'] = str(jdk / 'bin') + os.pathsep + env.get('PATH', '')
    env['JAVA_HOME'] = str(jdk)
    env['JAVA_OPTS'] = '-Xmx512m'
    def inventory():
        source_files = sorted((root / 'app' / 'src' / 'main').rglob('*'))
        source_files += sorted((root / 'tests').rglob('*'))
        source_files += [p for p in (root / 'tools').rglob('*') if '__pycache__' not in p.parts]
        source_files += list(root.glob('*.gradle')) + [root / 'app' / 'build.gradle', root / 'gradle.properties']
        return {str(p.relative_to(root)): hashlib.sha256(p.read_bytes()).hexdigest()
                for p in source_files if p.is_file()}
    report = {'started_at_utc': datetime.datetime.now(datetime.timezone.utc).isoformat(),
              'source_root': str(root), 'variant': None if args.tests_only else args.variant,
              'sdk': str(sdk) if sdk else None, 'jdk': str(jdk), 'steps': [],
              'source_before': inventory(), 'status': 'RUNNING',
              'scope': ('Host JVM tests only.' if args.tests_only else
                        'Host JVM tests and Android package build; device acceptance is separate.')}
    report_path = out / 'build-evidence.json'
    def persist():
        report_path.write_text(json.dumps(report, indent=2) + '\n')
    persist()

    def cancelled(signum, frame):
        raise KeyboardInterrupt('Build cancelled by signal ' + str(signum))
    signal.signal(signal.SIGINT, cancelled)
    signal.signal(signal.SIGTERM, cancelled)

    def run(label, argv, timeout=120):
        print(label, flush=True)
        started = datetime.datetime.now(datetime.timezone.utc)
        log = logs / (label + '.log')
        interrupted = False
        with log.open('x') as stream:
            process = subprocess.Popen([str(x) for x in argv], cwd=root, env=env,
                                       stdout=stream, stderr=subprocess.STDOUT, start_new_session=True)
            try:
                code = process.wait(timeout=timeout)
            except (subprocess.TimeoutExpired, KeyboardInterrupt) as error:
                interrupted = isinstance(error, KeyboardInterrupt)
                code = 130 if interrupted else 124
                # Kill only this tool's newly-created process group, including launcher children.
                try:
                    os.killpg(process.pid, signal.SIGTERM)
                except ProcessLookupError:
                    pass
                try:
                    process.wait(timeout=3)
                except subprocess.TimeoutExpired:
                    try:
                        os.killpg(process.pid, signal.SIGKILL)
                    except ProcessLookupError:
                        pass
                    process.wait(timeout=3)
        report['steps'].append({'label': label, 'command': [str(x) for x in argv],
                                'exit_code': code, 'log': str(log.relative_to(out)),
                                'elapsed_seconds': (datetime.datetime.now(datetime.timezone.utc)-started).total_seconds()})
        persist()
        text = log.read_text(errors='replace')
        print(text[-10000:], flush=True)
        if interrupted:
            raise KeyboardInterrupt(label + ' cancelled; owned process group stopped')
        if code:
            raise RuntimeError(label + ' failed, exit ' + str(code))
        return text

    try:
        run('jdk-version', [jdk/'bin'/'java', '-version'])
        core = sorted((root/'app/src/main/java/com/saleh/lumatangle/core').glob('*.java'))
        tests = sorted((root/'tests').glob('*.java'))
        test_classes = out/'test-classes'; test_classes.mkdir()
        run('compile-core-tests', [jdk/'bin'/'javac', '-J-Xmx256m', '--release', '17',
                                  '-encoding', 'UTF-8', '-d', test_classes, *core, *tests])
        for name in ('CoreTests', 'PersistenceTests', 'RewardTests', 'SwiftParityTests'):
            if not (root/'tests'/(name+'.java')).is_file():
                raise RuntimeError('Missing required test: ' + name)
            cmd = [jdk/'bin'/'java', '-Xmx256m', '-ea', '-cp', test_classes, name]
            if name == 'SwiftParityTests':
                cmd += [root/'tests/fixtures/ios-reference.tsv']
            run(name, cmd)
        if not args.tests_only:
            generated = out/'generated'; generated.mkdir()
            classes = out/'classes'; classes.mkdir()
            dex = out/'dex'; dex.mkdir()
            compiled_resources = out/'compiled-resources.zip'
            run('compile-resources', [bt/'aapt2', 'compile', '--dir', root/'app/src/main/res', '-o', compiled_resources])
            android_ns = 'http://schemas.android.com/apk/res/android'
            ET.register_namespace('android', android_ns)
            tree = ET.parse(root/'app/src/main/AndroidManifest.xml')
            tree.getroot().find('application').set('{'+android_ns+'}debuggable', 'true' if args.variant=='debug' else 'false')
            manifest = out/'AndroidManifest.xml'; tree.write(manifest, encoding='utf-8', xml_declaration=True)
            package_id = 'com.saleh.lumatangle.preview' if args.variant=='debug' else 'com.saleh.lumatangle'
            resources = out/'resources.apk'
            run('link-resources', [bt/'aapt2', 'link', '-I', jar, '--manifest', manifest,
                                  '--java', generated, '--custom-package', 'com.saleh.lumatangle',
                                  '--rename-manifest-package', package_id, '--min-sdk-version', '26',
                                  '--target-sdk-version', '36', '--version-code', '1', '--version-name', '0.1.0',
                                  '-o', resources, compiled_resources])
            cfg=generated/'com/saleh/lumatangle/BuildConfig.java'; cfg.parent.mkdir(parents=True, exist_ok=True)
            cfg.write_text('package com.saleh.lumatangle; public final class BuildConfig { public static final boolean DEBUG = '
                           + ('true' if args.variant=='debug' else 'false')
                           + '; public static final String APPLICATION_ID = "'+package_id+'"; private BuildConfig() {} }\n')
            java_sources = sorted((root/'app/src/main/java').rglob('*.java')) + sorted(generated.rglob('*.java'))
            run('compile-android', [jdk/'bin'/'javac', '-J-Xmx256m', '--release', '17', '-encoding', 'UTF-8',
                                    '-classpath', jar, '-d', classes, *java_sources])
            classes_jar = out/'classes.jar'
            with zipfile.ZipFile(classes_jar, 'x', compression=zipfile.ZIP_DEFLATED) as archive:
                for p in sorted(classes.rglob('*.class')):
                    archive.write(p, p.relative_to(classes).as_posix())
            run('dex', [bt/'d8', '--release', '--min-api', '26', '--lib', jar, '--output', dex, classes_jar])
            unsigned = out/'Luma-Tangle-unsigned.apk'; shutil.copy2(resources, unsigned)
            with zipfile.ZipFile(unsigned, 'a', compression=zipfile.ZIP_DEFLATED) as archive:
                for p in sorted(dex.glob('*.dex')):
                    archive.write(p, p.name)
            aligned = out/'Luma-Tangle-aligned.apk'
            run('zipalign', [bt/'zipalign', '-p', '4', unsigned, aligned])
            if args.variant=='debug':
                key = args.debug_keystore.resolve() if args.debug_keystore else out/'preview-only.jks'
                # This new key is for isolated local previews; no account or upload is used.
                if not args.debug_keystore:
                    run('preview-key', [jdk/'bin'/'keytool', '-genkeypair', '-keystore', key,
                                    '-storepass', 'android', '-keypass', 'android', '-alias', 'androiddebugkey',
                                    '-keyalg', 'RSA', '-keysize', '2048', '-validity', '3650',
                                    '-dname', 'CN=Luma Tangle Local Preview,O=Local Test,C=SA', '-noprompt'])
                apk=out/'Luma-Tangle-Android-preview.apk'
                run('sign-preview', [bt/'apksigner', 'sign', '--ks', key, '--ks-key-alias', 'androiddebugkey',
                                      '--ks-pass', 'pass:android', '--key-pass', 'pass:android', '--out', apk, aligned])
                run('verify-preview-signature', [bt/'apksigner', 'verify', '--verbose', apk])
            else:
                apk=out/'Luma-Tangle-Android-release-unsigned.apk'; shutil.copy2(aligned, apk)
            run('verify-alignment', [bt/'zipalign', '-c', '-p', '4', apk])
            permissions = run('verify-permissions', [bt/'aapt2', 'dump', 'permissions', apk])
            if 'uses-permission:' in permissions:
                raise RuntimeError('Offline build unexpectedly requests a permission; review before delivery.')
            run('manifest-badging', [bt/'aapt2', 'dump', 'badging', apk])
            report['apk']={'file':apk.name,'sha256':hashlib.sha256(apk.read_bytes()).hexdigest(),'bytes':apk.stat().st_size,
                           'application_id':package_id,'signed_for_local_preview_only':args.variant=='debug'}
        report['source_after'] = inventory()
        if report['source_before'] != report['source_after']:
            raise RuntimeError('Source changed during the run; evidence is not a stable candidate.')
        report['status'] = 'PASSED'
        report['finished_at_utc'] = datetime.datetime.now(datetime.timezone.utc).isoformat()
        persist(); print('BUILD_EVIDENCE '+str(report_path), flush=True)
        return 0
    except (Exception, KeyboardInterrupt) as error:
        report['status']='CANCELLED' if isinstance(error, KeyboardInterrupt) else 'FAILED'; report['error']=str(error)
        report['source_after']=inventory(); report['finished_at_utc']=datetime.datetime.now(datetime.timezone.utc).isoformat()
        persist(); print('FAILED '+str(error),file=sys.stderr,flush=True)
        return 130 if isinstance(error, KeyboardInterrupt) else 1


if __name__ == '__main__':
    raise SystemExit(main())
