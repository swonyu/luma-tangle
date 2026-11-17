#!/usr/bin/env python3
"""One bounded native command; never waits for or removes another owner's lock."""
import argparse
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import time
import uuid

LOCK = Path('/tmp/dot-ios-build.lock')
OWNER = 'luma-tangle-6af5a26e'
TOKEN_ENV = 'LUMA_IOS_LOCK_TOKEN'


def held(lock=LOCK):
    try:
        record = json.loads((lock / 'luma-run.json').read_text())
        return ((lock / 'owner').read_text().strip() == OWNER
                and bool(os.environ.get(TOKEN_ENV))
                and record['token'] == os.environ[TOKEN_ENV])
    except (OSError, ValueError, KeyError):
        return False


def group_active(pgid):
    # Query membership directly: a signal-probe permission error cannot establish
    # whether a group still has live members.
    # Reaped-by-init zombie descendants cannot execute work and must not hold a slot.
    try:
        rows = subprocess.check_output(['ps', '-axo', 'pgid=,stat='], text=True, timeout=3)
        if not rows.strip():
            return True  # A full process-table query should at least contain ps itself.
        active = False
        for line in rows.splitlines():
            if not line.strip():
                continue
            parts = line.split()
            if len(parts) != 2 or not parts[0].isdigit():
                return True
            if int(parts[0]) == pgid and not parts[1].startswith('Z'):
                active = True
        return active
    except (OSError, ValueError, subprocess.SubprocessError):
        return True  # An uncertain process state must keep the lock.


def signal_group(pgid, sig):
    try:
        os.killpg(pgid, sig)
    except ProcessLookupError:
        pass
    except PermissionError:
        # A group can disappear between our membership read and signal. Ignore
        # EPERM only when a fresh process table proves there is no active member.
        if group_active(pgid):
            raise


def cleanup_simulators(lock, deadline):
    """Only touch registered, name/type/runtime-verified project simulators."""
    records_file = lock / 'luma-simulators.jsonl'
    if not records_file.exists():
        return True

    def call(arguments):
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise TimeoutError('Native cleanup budget expired')
        return subprocess.check_output(['xcrun', 'simctl', *arguments], text=True,
                                       stderr=subprocess.STDOUT, timeout=min(12, remaining))

    try:
        records = [json.loads(line) for line in records_file.read_text().splitlines()]
        for record in records:
            if str(uuid.UUID(record['udid'])).upper() != record['udid'].upper():
                return False
            owned_names = {f'Luma Tangle QA {name}' for stage in ('compact', 'medium', 'large')
                           for name in (stage, stage.capitalize())}
            if record['name'] not in owned_names:
                return False
        devices = json.loads(call(['list', 'devices', '--json']))['devices']
        for record in {r['udid']: r for r in records}.values():
            matches = [d for d in devices.get(record['runtime'], []) if d['udid'] == record['udid']]
            if len(matches) != 1:
                return False
            device = matches[0]
            if device['name'] != record['name'] or device['deviceTypeIdentifier'] != record['type']:
                return False
            if device['state'] != 'Shutdown':
                call(['shutdown', record['udid']])
        verified = json.loads(call(['list', 'devices', '--json']))['devices']
        return all(any(d['udid'] == r['udid'] and d['state'] == 'Shutdown'
                       for d in verified.get(r['runtime'], [])) for r in records)
    except (OSError, ValueError, KeyError, TimeoutError, subprocess.SubprocessError) as error:
        print(f'Owned simulator cleanup could not be verified: {error}', file=sys.stderr)
        return False


def run_locked(command, *, max_seconds=1200, cleanup_seconds=45,
               lock=LOCK, simulator_cleanup=cleanup_simulators):
    started = time.monotonic()
    deadline = started + max_seconds
    try:
        lock.mkdir()
    except FileExistsError:
        print('Shared iOS build resource is occupied. No command started.', file=sys.stderr)
        return 75

    token = str(uuid.uuid4())
    identity = (lock.stat().st_dev, lock.stat().st_ino)
    record = {'owner': OWNER, 'token': token, 'pid': os.getpid(), 'command': command,
              'max_seconds_including_cleanup': max_seconds, 'cleanup_seconds': cleanup_seconds}
    (lock / 'owner').write_text(OWNER + '\n')
    (lock / 'luma-run.json').write_text(json.dumps(record, indent=2) + '\n')
    requested_signal = []
    previous_handlers = {}
    for sig in (signal.SIGHUP, signal.SIGINT, signal.SIGTERM):
        previous_handlers[sig] = signal.signal(sig, lambda number, frame: requested_signal.append(number))
    process = None
    code = 70
    reason = 'launch-failed'
    clean_processes = False
    clean_simulators = False

    def still_owned():
        try:
            return (identity == (lock.stat().st_dev, lock.stat().st_ino)
                    and (lock / 'owner').read_text().strip() == OWNER
                    and json.loads((lock / 'luma-run.json').read_text())['token'] == token)
        except (OSError, ValueError, KeyError):
            return False

    try:
        process = subprocess.Popen(command, start_new_session=True,
                                   env=dict(os.environ, **{TOKEN_ENV: token}))
        while process.poll() is None:
            if requested_signal:
                code, reason = 128 + requested_signal[0], 'cancelled'
                break
            if time.monotonic() >= deadline - cleanup_seconds:
                code, reason = 124, 'budget-expired'
                break
            time.sleep(0.1)
        else:
            code, reason = process.returncode, 'command-finished'

        if group_active(process.pid):
            if reason == 'command-finished':
                code, reason = 70, 'command-left-running-descendants'
            signal_group(process.pid, signal.SIGTERM)
            grace = min(time.monotonic() + 10, deadline - 20)
            while time.monotonic() < grace:
                process.poll()
                if not group_active(process.pid):
                    break
                time.sleep(0.1)
            if group_active(process.pid):
                signal_group(process.pid, signal.SIGKILL)
            try:
                process.wait(timeout=max(0.1, min(5, deadline - time.monotonic())))
            except subprocess.TimeoutExpired:
                pass
        clean_processes = not group_active(process.pid)
    except (OSError, subprocess.SubprocessError) as error:
        print(f'Native invocation failed: {error}', file=sys.stderr)
        clean_processes = process is None
    finally:
        if clean_processes and still_owned():
            clean_simulators = simulator_cleanup(lock, deadline)
        summary = {'exit_code': code, 'reason': reason,
                   'elapsed_seconds': round(time.monotonic() - started, 3),
                   'owned_processes_stopped': clean_processes,
                   'owned_simulators_shutdown': clean_simulators, 'lock_released': False}
        try:
            same_lock = identity == (lock.stat().st_dev, lock.stat().st_ino)
            same_owner = (lock / 'owner').read_text().strip() == OWNER
            same_token = json.loads((lock / 'luma-run.json').read_text())['token'] == token
            allowed = {'owner', 'luma-run.json', 'luma-simulators.jsonl'}
            only_owned_files = {p.name for p in lock.iterdir()} <= allowed
            if clean_processes and clean_simulators and same_lock and same_owner and same_token and only_owned_files:
                for path in lock.iterdir():
                    path.unlink()
                lock.rmdir()
                summary['lock_released'] = True
            elif same_lock and same_owner and same_token:
                (lock / 'luma-cleanup-required.json').write_text(json.dumps(summary, indent=2) + '\n')
        except (OSError, ValueError, KeyError) as error:
            print(f'Lock release not confirmed: {error}', file=sys.stderr)
        for sig, handler in previous_handlers.items():
            signal.signal(sig, handler)
        if not summary['lock_released']:
            print('Lock retained: verify this invocation and its owned cleanup before release.', file=sys.stderr)
            code = 70
        summary['exit_code'] = code
        print(json.dumps(summary), flush=True)
    return code


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--max-seconds', type=int, default=1200,
                        help='Total budget including 45 seconds reserved for cleanup (default 1200)')
    parser.add_argument('--check-held', action='store_true')
    parser.add_argument('command', nargs=argparse.REMAINDER)
    args = parser.parse_args()
    if args.check_held:
        if held():
            return 0
        print('Invoke native QA through scripts/with-ios-lock.sh in the Mac/Xcode context.', file=sys.stderr)
        return 75
    if not 60 <= args.max_seconds <= 3600 or not args.command:
        parser.error('Supply a command and a total budget between 60 and 3600 seconds')
    command = args.command[1:] if args.command[0] == '--' else args.command
    if not command:
        parser.error('Supply a command')
    return run_locked(command, max_seconds=args.max_seconds)


if __name__ == '__main__':
    raise SystemExit(main())
