"""Exercise the real build driver with local tools and disposable outputs."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


DRIVER = Path(__file__).resolve().parents[1] / 'tools' / 'build_sdk.py'


@unittest.skipUnless(os.environ.get('JAVA_HOME'), 'Set JAVA_HOME to a JDK supporting Java 17')
class BuildEvidenceTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.out = Path(temp.name) / 'output'

    def invoke(self, *args):
        return subprocess.run(
            [sys.executable, DRIVER, '--jdk', os.environ['JAVA_HOME'], '--output', self.out, *args],
            capture_output=True, text=True)

    def passed_report(self, *args):
        result = self.invoke(*args)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        report = json.loads((self.out / 'build-evidence.json').read_text())
        self.assertEqual(report['status'], 'PASSED')
        self.assertEqual(report['source_before'], report['source_after'])
        return report

    def test_host_only_needs_no_android_sdk_or_apk(self):
        report = self.passed_report('--tests-only')
        self.assertIn('Host JVM tests only', report['scope'])
        self.assertIsNone(report['sdk'])
        self.assertIsNone(report['variant'])
        self.assertNotIn('apk', report)
        self.assertFalse(list(self.out.glob('*.apk')))
        self.assertEqual([step['label'] for step in report['steps']],
                         ['jdk-version', 'compile-core-tests', 'CoreTests',
                          'PersistenceTests', 'RewardTests', 'SwiftParityTests'])

    def test_package_requires_an_sdk_before_creating_outputs(self):
        result = self.invoke()
        self.assertEqual(result.returncode, 2)
        self.assertIn('--sdk', result.stderr)
        self.assertFalse(self.out.exists())

    @unittest.skipUnless(os.environ.get('ANDROID_HOME'), 'Set ANDROID_HOME for the APK check')
    def test_unsigned_release_reports_the_actual_apk(self):
        report = self.passed_report('--sdk', os.environ['ANDROID_HOME'], '--variant', 'release')
        self.assertIn('Android package build', report['scope'])
        self.assertEqual(report['variant'], 'release')
        apk = report['apk']
        self.assertFalse(apk['signed_for_local_preview_only'])
        package = self.out / apk['file']
        self.assertEqual(apk['sha256'], hashlib.sha256(package.read_bytes()).hexdigest())
        self.assertEqual(apk['bytes'], package.stat().st_size)


if __name__ == '__main__':
    unittest.main()
