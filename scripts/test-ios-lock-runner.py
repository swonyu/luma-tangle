#!/usr/bin/env python3
"""Process/ownership regressions in temporary directories; no shared lock or Xcode."""
import contextlib
import importlib.util
import io
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import time
import unittest
from unittest.mock import patch

SOURCE = Path(__file__).with_name('ios-lock-runner.py')
spec = importlib.util.spec_from_file_location('ios_lock_runner', SOURCE)
runner = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runner)


class LockRunnerTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix='luma-lock-contract-')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.lock = self.root / 'isolated.lock'

    def invoke(self, source, **options):
        with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            return runner.run_locked([sys.executable, '-c', source], lock=self.lock, **options)

    def test_occupied_lock_does_not_start_or_change_owner(self):
        self.lock.mkdir()
        (self.lock / 'owner').write_text('publisher-test-owner\n')
        marker = self.root / 'must-not-exist'
        code = self.invoke(f'from pathlib import Path; Path({str(marker)!r}).touch()')
        self.assertEqual(code, 75)
        self.assertFalse(marker.exists())
        self.assertEqual((self.lock / 'owner').read_text(), 'publisher-test-owner\n')
        self.assertEqual([p.name for p in self.lock.iterdir()], ['owner'])

    def test_child_exit_status_preserved_and_cleanup_precedes_release(self):
        observed = []
        def cleanup(lock, deadline):
            observed.append((lock / 'owner').read_text().strip())
            return True
        self.assertEqual(self.invoke('raise SystemExit(7)', simulator_cleanup=cleanup), 7)
        self.assertEqual(observed, [runner.OWNER])
        self.assertFalse(self.lock.exists())

    def test_timeout_stops_descendants_before_cleanup_and_release(self):
        marker = self.root / 'descendant.pid'
        source = ('import subprocess,sys,time; from pathlib import Path; '
                  'p=subprocess.Popen([sys.executable,"-c","import time; time.sleep(120)"]); '
                  f'Path({str(marker)!r}).write_text(str(p.pid)); time.sleep(120)')
        stopped_at_cleanup = []
        def cleanup(lock, deadline):
            pid = int(marker.read_text())
            result = subprocess.run(['ps', '-p', str(pid), '-o', 'stat='], capture_output=True, text=True)
            stopped_at_cleanup.append(not result.stdout.strip() or result.stdout.strip().startswith('Z'))
            return stopped_at_cleanup[-1]
        self.assertEqual(self.invoke(source, max_seconds=2, cleanup_seconds=1, simulator_cleanup=cleanup), 124)
        self.assertEqual(stopped_at_cleanup, [True])
        self.assertFalse(self.lock.exists())

    def test_signal_cancels_child_before_releasing_lock(self):
        marker = self.root / 'child.pid'
        child = f'import os,time; from pathlib import Path; Path({str(marker)!r}).write_text(str(os.getpid())); time.sleep(120)'
        bridge = f'''import importlib.util
from pathlib import Path
spec=importlib.util.spec_from_file_location('runner', {str(SOURCE)!r})
module=importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)
raise SystemExit(module.run_locked([{sys.executable!r}, '-c', {child!r}], lock=Path({str(self.lock)!r}), max_seconds=30, cleanup_seconds=5))
'''
        process = subprocess.Popen([sys.executable, '-c', bridge], stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
        self.addCleanup(lambda: process.poll() is None and process.kill())
        deadline = time.monotonic() + 5
        while not marker.exists() and time.monotonic() < deadline:
            time.sleep(0.02)
        self.assertTrue(marker.exists())
        process.send_signal(signal.SIGTERM)
        output, error = process.communicate(timeout=8)
        self.assertEqual(process.returncode, 143, output + error)
        self.assertFalse(self.lock.exists())
        result = subprocess.run(['ps', '-p', marker.read_text(), '-o', 'stat='], capture_output=True, text=True)
        self.assertFalse(result.stdout.strip())

    def test_failed_cleanup_retains_owned_lock(self):
        self.assertEqual(self.invoke('pass', simulator_cleanup=lambda lock, deadline: False), 70)
        self.assertEqual((self.lock / 'owner').read_text().strip(), runner.OWNER)
        self.assertTrue((self.lock / 'luma-cleanup-required.json').exists())

    def test_permission_error_requires_verified_inactive_group(self):
        cases = [
            ('1 Ss\n', False),
            ('1 Ss\n4242 Z\n', False),
            ('1 Ss\n4242 S\n', True),
            ('1 Ss\nmalformed row extra\n', True),
            ('', True),
            (subprocess.TimeoutExpired('ps', 3), True),
        ]
        for snapshot, must_raise in cases:
            with self.subTest(snapshot=str(snapshot)):
                response = {'side_effect': snapshot} if isinstance(snapshot, BaseException) else {'return_value': snapshot}
                with patch.object(runner.subprocess, 'check_output', **response), patch.object(runner.os, 'killpg', side_effect=PermissionError(1, 'Operation not permitted')):
                    expectation = self.assertRaises(PermissionError) if must_raise else contextlib.nullcontext()
                    with expectation:
                        runner.signal_group(4242, signal.SIGTERM)

    def test_changed_owner_is_never_removed(self):
        owner = self.lock / 'owner'
        self.assertEqual(self.invoke(f'from pathlib import Path; Path({str(owner)!r}).write_text("different-owner")'), 70)
        self.assertEqual(owner.read_text(), 'different-owner')
        self.assertFalse((self.lock / 'luma-cleanup-required.json').exists())

    def test_stage_guard_requires_inherited_token(self):
        self.lock.mkdir()
        (self.lock / 'owner').write_text(runner.OWNER)
        (self.lock / 'luma-run.json').write_text(json.dumps({'token': 'expected-token'}))
        with patch.dict(os.environ, {runner.TOKEN_ENV: ''}):
            self.assertFalse(runner.held(self.lock))
        with patch.dict(os.environ, {runner.TOKEN_ENV: 'other-token'}):
            self.assertFalse(runner.held(self.lock))
        with patch.dict(os.environ, {runner.TOKEN_ENV: 'expected-token'}):
            self.assertTrue(runner.held(self.lock))

    def test_simulator_cleanup_refuses_mismatched_identity(self):
        self.lock.mkdir()
        record = {'udid': '11111111-1111-1111-1111-111111111111', 'name': 'Luma Tangle QA compact',
                  'type': 'owned-type', 'runtime': 'owned-runtime'}
        (self.lock / 'luma-simulators.jsonl').write_text(json.dumps(record) + '\n')
        response = {'devices': {'owned-runtime': [dict(record, name='Another project QA', deviceTypeIdentifier='owned-type', state='Booted')]}}
        with patch.object(runner.subprocess, 'check_output', return_value=json.dumps(response)) as call:
            self.assertFalse(runner.cleanup_simulators(self.lock, time.monotonic() + 10))
        self.assertEqual(len(call.call_args_list), 1)
        self.assertNotIn('shutdown', call.call_args.args[0])

    def test_simulator_cleanup_only_stops_registered_matching_device(self):
        self.lock.mkdir()
        record = {'udid': '11111111-1111-1111-1111-111111111111', 'name': 'Luma Tangle QA Compact',
                  'type': 'owned-type', 'runtime': 'owned-runtime'}
        (self.lock / 'luma-simulators.jsonl').write_text(json.dumps(record) + '\n')
        owned = dict(record, deviceTypeIdentifier='owned-type', state='Booted')
        other = dict(owned, udid='22222222-2222-2222-2222-222222222222', name='Publisher QA')
        before = json.dumps({'devices': {'owned-runtime': [owned, other]}})
        after = json.dumps({'devices': {'owned-runtime': [dict(owned, state='Shutdown'), other]}})
        with patch.object(runner.subprocess, 'check_output', side_effect=[before, '', after]) as call:
            self.assertTrue(runner.cleanup_simulators(self.lock, time.monotonic() + 10))
        self.assertEqual(call.call_args_list[1].args[0], ['xcrun', 'simctl', 'shutdown', record['udid']])


if __name__ == '__main__':
    unittest.main(verbosity=2)
