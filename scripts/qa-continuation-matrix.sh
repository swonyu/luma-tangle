#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
run="${1:?Supply a unique run name}"
python3 scripts/ios-lock-runner.py --check-held
for stage in compact medium large; do
    log="Evidence/Continuation-2026-11-15/${stage}-${run}.log"
    if [[ -e "$log" ]]; then
        echo "Refusing to overwrite $log" >&2
        exit 73
    fi
    echo "Starting $stage verification ($run)"
    /bin/bash scripts/qa-continuation.sh "$stage" "$run"
    echo "$stage verification passed ($run)"
done
