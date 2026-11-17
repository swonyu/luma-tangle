#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 scripts/ios-lock-runner.py --check-held
stage=${1:?compact, medium, or large}
run=${2:?unique run name}
shift 2
[[ "$run" =~ ^[a-zA-Z0-9_-]+$ ]] || { echo 'Use a simple unique run name.' >&2; exit 64; }
case "$stage" in
  compact) type=com.apple.CoreSimulator.SimDeviceType.iPhone-SE-3rd-generation; runtime=com.apple.CoreSimulator.SimRuntime.iOS-26-5 ;;
  medium) type=com.apple.CoreSimulator.SimDeviceType.iPhone-16-Pro; runtime=com.apple.CoreSimulator.SimRuntime.iOS-27-0 ;;
  large) type=com.apple.CoreSimulator.SimDeviceType.iPhone-18-Pro-Max; runtime=com.apple.CoreSimulator.SimRuntime.iOS-27-0 ;;
  *) exit 64 ;;
esac
out=Evidence/Continuation-2026-11-15
result="$out/$stage-$run.xcresult"
source_record="$out/$stage-$run-source.json"
status_record="$out/$stage-$run-status.json"
log="$out/$stage-$run.log"
for artifact in "$result" "$source_record" "$status_record" "$log"; do
  [ ! -e "$artifact" ] || { echo "Preserving existing artifact: $artifact" >&2; exit 73; }
done
set -C
exec > "$log" 2>&1
set +C
idfile="Evidence/$stage-device.txt"
if [ -f "$idfile" ]; then
  device=$(cat "$idfile")
else
  device=$(xcrun simctl create "Luma Tangle QA $stage" "$type" "$runtime")
  printf '%s\n' "$device" > "$idfile"
fi
python3 - "$stage" "$device" "$type" "$runtime" <<'PY'
from pathlib import Path
import json, subprocess, sys
stage, udid, kind, runtime = sys.argv[1:]
owned_names = {f'Luma Tangle QA {stage}', f'Luma Tangle QA {stage.capitalize()}'}
devices = json.loads(subprocess.check_output(['xcrun', 'simctl', 'list', 'devices', '--json'], text=True, timeout=15))['devices']
matches = [d for d in devices.get(runtime, []) if d['udid'] == udid]
if len(matches) != 1 or matches[0]['name'] not in owned_names or matches[0]['deviceTypeIdentifier'] != kind:
    raise SystemExit('Stored simulator does not match this project stage; no shutdown or test attempted')
record = {'udid': udid, 'name': matches[0]['name'], 'type': kind, 'runtime': runtime}
with (Path('/tmp/dot-ios-build.lock') / 'luma-simulators.jsonl').open('a') as output:
    output.write(json.dumps(record) + '\n')
print(json.dumps(record))
PY
shutdown_own() {
  code=$?
  trap - EXIT HUP INT TERM
  set +e
  xcrun simctl shutdown "$device" >/dev/null 2>&1
  python3 - "$status_record" "$code" <<'PY'
from pathlib import Path
import datetime, json, sys
record = {'xcode_or_stage_exit_code': int(sys.argv[2]),
          'ended_utc': datetime.datetime.now(datetime.timezone.utc).isoformat(),
          'cleanup_note': 'The outer lock supervisor independently verifies owned simulator shutdown before release.'}
with Path(sys.argv[1]).open('x') as output:
    output.write(json.dumps(record, indent=2) + '\n')
PY
  status_code=$?
  if [[ "$code" -eq 0 && "$status_code" -ne 0 ]]; then code=$status_code; fi
  exit "$code"
}
trap shutdown_own EXIT
trap 'exit 129' HUP
trap 'exit 130' INT
trap 'exit 143' TERM
printf 'QA stage=%s run=%s device=%s\n' "$stage" "$run" "$device"
command=(xcodebuild -quiet -project LumenWeave.xcodeproj -scheme LumenWeave
  -destination "platform=iOS Simulator,id=$device" -destination-timeout 90
  -derivedDataPath DerivedData -parallel-testing-enabled NO
  -collect-test-diagnostics never -test-timeouts-enabled YES
  -default-test-execution-time-allowance 120 -maximum-test-execution-time-allowance 180
  -resultBundlePath "$result" CODE_SIGNING_ALLOWED=NO "$@" test)
python3 - "$stage" "$run" "$device" "$type" "$runtime" "${command[@]}" <<'PY'
from pathlib import Path
import datetime, hashlib, json, subprocess, sys
base = Path.cwd()
files = []
for folder in ['App', 'Sources', 'AppTests', 'UITests', 'Tests']:
    files.extend(p for p in (base / folder).rglob('*') if p.is_file())
files.extend([base / p for p in ['project.yml', 'Package.swift', 'LumenWeave.xcodeproj/project.pbxproj',
                              'scripts/qa-continuation.sh', 'scripts/with-ios-lock.sh', 'scripts/ios-lock-runner.py',
                              'scripts/qa-contrast-capture.sh']])
record = {'stage': sys.argv[1], 'run': sys.argv[2], 'device': sys.argv[3],
          'device_type': sys.argv[4], 'runtime': sys.argv[5], 'command': sys.argv[6:],
          'started_utc': datetime.datetime.now(datetime.timezone.utc).isoformat(),
          'xcode': subprocess.check_output(['xcodebuild', '-version'], text=True).strip(),
          'sha256': {str(p.relative_to(base)): hashlib.sha256(p.read_bytes()).hexdigest() for p in files}}
with (base / 'Evidence/Continuation-2026-11-15' / (sys.argv[1] + '-' + sys.argv[2] + '-source.json')).open('x') as output:
    output.write(json.dumps(record, indent=2) + '\n')
PY
"${command[@]}"
